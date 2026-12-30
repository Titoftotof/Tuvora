// Disposable Postgres (PGlite) only. No Supabase credentials or network access.
import { PGlite } from "../build/qr-validation/node_modules/@electric-sql/pglite/dist/index.js";
import { readFileSync } from "node:fs";
import assert from "node:assert/strict";

const db = new PGlite();
const sql = name => readFileSync(new URL("../supabase/" + name + ".sql", import.meta.url), "utf8");
const migration = sql("iptv_pairing");
try {
  await db.exec("create role anon; create role authenticated;");
  await assert.rejects(db.exec(migration), /schema "cron" does not exist/);
  await db.exec("rollback");
  const check = await db.query("select to_regclass('public.iptv_pairings') as installed");
  assert.equal(check.rows[0].installed, null);
  // Capture the scheduled SQL. The scheduler itself only exists on the deployment target.
  await db.exec(`
    create schema cron;
    create table cron.job (name text primary key, schedule text, command text);
    create function cron.schedule(text,text,text) returns bigint language sql as $$
      insert into cron.job values ($1,$2,$3) on conflict (name)
      do update set schedule = $2, command = $3;
      select 1::bigint;
    $$;
  `);
  await db.exec(migration);
  await db.exec(migration);
  await db.exec(sql("iptv_pairing_test"));
  const { rows } = await db.query("select * from cron.job");
  assert.equal(rows.length, 1);
  assert.equal(rows[0].schedule, "* * * * *");
  await db.exec(`
    select * from public.create_iptv_pairing('TEST42',repeat('a',64));
    select public.submit_iptv_pairing('TEST42','{"source_type":"m3u_url","url":"https://test.invalid/list"}');
    update public.iptv_pairings set expires_at=now()-interval '1 minute';
  `);
  await db.exec(rows[0].command);
  const remaining = await db.query("select code from public.iptv_pairings");
  assert.equal(remaining.rows.length, 0);
  console.log("PASS: missing Cron rollback, repeated migration, RPC tests and scheduled purge SQL.");
} finally {
  await db.close();
}
