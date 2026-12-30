-- Self-hosted IPTV QR pairing RPCs for Tuvora TV (`IptvPairingManager` + `web/iptv-pairing/`).
-- Run as the project owner in Supabase SQL Editor. Enable Supabase Cron first.
-- If scheduling fails, the transaction rolls back instead of leaving credentials without a purge.
begin;

create table if not exists public.iptv_pairings (
    code text primary key check (code ~ '^[A-Z0-9]{6}$'),
    code_hash text not null,
    status text not null default 'pending' check (status in ('pending', 'submitted', 'consumed', 'expired')),
    payload jsonb,
    expires_at timestamptz not null,
    created_at timestamptz not null default now(),
    consumed_at timestamptz
);

alter table public.iptv_pairings enable row level security;

-- Lock down direct table access: all interaction goes through SECURITY DEFINER RPCs below.
revoke all on table public.iptv_pairings from public, anon, authenticated;

create index if not exists iptv_pairings_expiry_idx on public.iptv_pairings(expires_at);

-- Consumed records retain no payload and reserve the code until expiry.
create or replace function public.cleanup_iptv_pairings()
returns integer
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_deleted integer := 0;
begin
    delete from public.iptv_pairings
     where expires_at <= statement_timestamp();
    get diagnostics v_deleted = row_count;
    return v_deleted;
end;
$$;

revoke all on function public.cleanup_iptv_pairings() from public, anon, authenticated;

create or replace function public.create_iptv_pairing(
    p_code text,
    p_code_hash text
)
returns table (
    code text,
    expires_at text,
    poll_interval_seconds integer
)
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_code text := upper(trim(coalesce(p_code, '')));
    v_hash text;
    v_expires_at timestamptz := now() + interval '5 minutes';
begin
    if v_code !~ '^[A-Z0-9]{6}$' then
        raise exception 'invalid_code';
    end if;
    if coalesce(p_code_hash, '') !~ '^[a-f0-9]{64}$' then
        raise exception 'invalid_secret';
    end if;

    perform public.cleanup_iptv_pairings();

    v_hash := encode(sha256(convert_to(p_code_hash, 'UTF8')), 'hex');

    insert into public.iptv_pairings (code, code_hash, status, payload, expires_at)
    values (v_code, v_hash, 'pending', null, v_expires_at)
    on conflict do nothing;

    if not found then
        raise exception 'code already in use';
    end if;

    return query
    select v_code,
           to_char(v_expires_at at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"'),
           3;
end;
$$;

create or replace function public.submit_iptv_pairing(
    p_code text,
    p_payload jsonb
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_code text := upper(trim(coalesce(p_code, '')));
    v_source text := trim(coalesce(p_payload->>'source_type', ''));
begin
    if v_code !~ '^[A-Z0-9]{6}$' then
        raise exception 'invalid_code';
    end if;
    if p_payload is null or jsonb_typeof(p_payload) <> 'object'
       or octet_length(p_payload::text) > 32768
       or v_source not in ('xtream', 'm3u_url', 'stalker')
       or (v_source = 'xtream' and (
            coalesce(p_payload->>'base_url','') !~* '^https?://[^/[:space:]]'
            or coalesce(p_payload->>'username','') = ''
            or coalesce(p_payload->>'password','') = ''))
       or (v_source = 'm3u_url' and coalesce(p_payload->>'url','') !~* '^https?://[^/[:space:]]')
       or (v_source = 'stalker' and (
            coalesce(p_payload->>'portal_url','') !~* '^https?://[^/[:space:]]'
            or coalesce(p_payload->>'mac_address','') !~* '^([0-9a-f]{2}:){5}[0-9a-f]{2}$'))
    then
        raise exception 'invalid_payload';
    end if;

    update public.iptv_pairings
       set payload = p_payload,
           status = 'submitted'
     where public.iptv_pairings.code = v_code
       and public.iptv_pairings.status = 'pending'
       and public.iptv_pairings.expires_at > clock_timestamp();

    if not found then
        raise exception 'pairing code expired or already used';
    end if;

    return jsonb_build_object('ok', true);
end;
$$;

create or replace function public.poll_iptv_pairing(
    p_code text,
    p_code_hash text
)
returns table (
    status text,
    payload jsonb,
    expires_at text,
    poll_interval_seconds integer
)
language plpgsql
security definer
set search_path = ''
as $$
declare
    v_code text := upper(trim(coalesce(p_code, '')));
    v_expected_hash text;
    v_row public.iptv_pairings%rowtype;
begin
    if v_code !~ '^[A-Z0-9]{6}$' then
        raise exception 'invalid_code';
    end if;

    select * into v_row
      from public.iptv_pairings
     where public.iptv_pairings.code = v_code
     for update;

    if not found then
        return query select 'expired'::text, null::jsonb, null::text, 3;
        return;
    end if;

    v_expected_hash := encode(sha256(convert_to(coalesce(p_code_hash, ''), 'UTF8')), 'hex');
    if v_row.code_hash <> v_expected_hash then
        raise exception 'invalid_secret';
    end if;

    if v_row.expires_at <= clock_timestamp() then
        delete from public.iptv_pairings
         where public.iptv_pairings.code = v_code;
        return query
        select 'expired'::text,
               null::jsonb,
               to_char(v_row.expires_at at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"'),
               3;
        return;
    end if;

    if v_row.status = 'submitted' then
        -- Single-use delivery: wipe temporary credentials immediately in the same transaction.
        update public.iptv_pairings
           set status = 'consumed',
               payload = null,
               consumed_at = now()
         where public.iptv_pairings.code = v_code;
        return query
        select 'consumed'::text,
               v_row.payload,
               to_char(v_row.expires_at at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"'),
               3;
        return;
    end if;

    return query
    select v_row.status,
           null::jsonb,
           to_char(v_row.expires_at at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"'),
           3;
end;
$$;

revoke all on function public.create_iptv_pairing(text, text) from public;
revoke all on function public.submit_iptv_pairing(text, jsonb) from public;
revoke all on function public.poll_iptv_pairing(text, text) from public;

grant execute on function public.create_iptv_pairing(text, text) to anon, authenticated;
grant execute on function public.submit_iptv_pairing(text, jsonb) to anon, authenticated;
grant execute on function public.poll_iptv_pairing(text, text) to anon, authenticated;

-- Named schedules are updated in place when this script is reapplied.
select cron.schedule('cleanup-iptv-pairings', '* * * * *', 'select public.cleanup_iptv_pairings();');
commit;
