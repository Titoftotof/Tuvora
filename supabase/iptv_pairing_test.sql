-- Run only against a disposable test database after iptv_pairing.sql.
begin;
set local role anon;
do $$
declare
    secret text := repeat('a',64);
    sample jsonb := '{"source_type":"xtream","base_url":"https://test.invalid","username":"fake","password":"fake"}';
    result record;
begin
    if has_table_privilege('anon','public.iptv_pairings','SELECT')
        or has_function_privilege('anon','public.cleanup_iptv_pairings()','EXECUTE')
        or has_function_privilege('authenticated','public.cleanup_iptv_pairings()','EXECUTE')
    then raise exception 'excessive access'; end if;

    select * into strict result from public.create_iptv_pairing('ABC123',secret);
    assert result.code = 'ABC123' and result.poll_interval_seconds = 3;
    assert result.expires_at::timestamptz between now()+interval '299 seconds' and now()+interval '300 seconds';
    select * into strict result from public.poll_iptv_pairing('ABC123',secret);
    assert result.status = 'pending' and result.payload is null;
    begin
        perform public.create_iptv_pairing('ABC123',repeat('b',64));
        raise exception 'collision accepted';
    exception when raise_exception then
        if sqlerrm <> 'code already in use' then raise; end if;
    end;
    begin
        perform public.submit_iptv_pairing('ABC123','{"source_type":"xtream"}');
        raise exception 'bad payload accepted';
    exception when raise_exception then
        if sqlerrm <> 'invalid_payload' then raise; end if;
    end;
    perform public.submit_iptv_pairing('abc123',sample);
    begin
        perform public.poll_iptv_pairing('ABC123',repeat('b',64));
        raise exception 'bad secret accepted';
    exception when raise_exception then
        if sqlerrm <> 'invalid_secret' then raise; end if;
    end;
    select * into strict result from public.poll_iptv_pairing('ABC123',secret);
    assert result.status = 'consumed' and result.payload = sample;
    select * into strict result from public.poll_iptv_pairing('ABC123',secret);
    assert result.status = 'consumed' and result.payload is null;
    perform public.create_iptv_pairing('ABC456',secret);
    perform public.submit_iptv_pairing('ABC456','{"source_type":"m3u_url","url":"https://test.invalid/list"}');
    perform public.create_iptv_pairing('ABC789',secret);
    perform public.submit_iptv_pairing('ABC789','{"source_type":"stalker","portal_url":"https://test.invalid","mac_address":"00:01:02:03:04:05"}');
end;
$$;
reset role;
update public.iptv_pairings set expires_at = now() - interval '1 minute' where code in ('ABC456','ABC789');
do $$
begin
    assert (select payload is null from public.iptv_pairings where code='ABC123');
    assert (select status='expired' and payload is null from public.poll_iptv_pairing('ABC456',repeat('a',64)));
    perform public.cleanup_iptv_pairings();
    assert not exists (select from public.iptv_pairings where code in ('ABC456','ABC789'));
end;
$$;
rollback;
