// Run from the repository root with node --test tests/qr-pages.test.mjs.
// Only a simulated DOM and a recording fetch are exposed to the page scripts.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { runInNewContext } from "node:vm";

const api = "https://athgklmjipltuskdfvov.supabase.co";

function page(name, code, legacy = false, ok = true) {
  const html = readFileSync(`web/${name}/index.html`, "utf8");
  assert.ok(html.includes(`connect-src ${api};`));
  const fields = {}, calls = [];
  for (const [, id] of html.matchAll(/\bid="([^"]+)"/g)) {
    fields[id] = {
      value: "", classList: { toggle() {} },
      querySelectorAll: () => [],
      addEventListener(event, handler) { this[event] = handler; },
      reset() { for (const field of Object.values(fields)) field.value = ""; }
    };
  }
  const location = new URL(`https://titoftotof.github.io/Tuvora/${name}/${legacy ? "?" : "#"}code=${code}`);
  runInNewContext(readFileSync(`web/${name}/app.js`, "utf8"), {
    URLSearchParams, AbortSignal, location,
    history: { replaceState(_state, _title, url) { location.href = new URL(url, location); } },
    document: { getElementById: id => fields[id] },
    fetch: async (url, options) => {
      calls.push({ url, ...options, payload: JSON.parse(options.body) });
      return { ok, json: async () => ({ ok, message: "expired" }) };
    }
  });
  assert.equal(location.search + location.hash, "");
  assert.equal(calls.length, 0);
  return { fields, calls };
}

const event = { preventDefault() {} };
for (const [type, values] of Object.entries({
  xtream: { xtreamBaseUrl: "https://test.invalid", xtreamUsername: "test", xtreamPassword: "fake" },
  m3u_url: { m3uUrl: "https://test.invalid/list?password=fake" },
  stalker: { stalkerPortalUrl: "https://test.invalid/c/", stalkerMac: "00:01:02:03:04:05" }
})) {
  test(type + " sends only to the project RPC and clears all fields", async () => {
    const { fields, calls } = page("iptv-pairing", "abc123", type === "stalker");
    fields.sourceType.value = type;
    for (const [key, value] of Object.entries(values)) fields[key].value = value;
    await fields["pairing-form"].submit(event);
    assert.equal(calls.length, 1);
    const call = calls[0];
    assert.equal(call.url, api + "/rest/v1/rpc/submit_iptv_pairing");
    assert.equal(call.method, "POST");
    assert.equal(call.redirect, "error");
    assert.equal(call.credentials, "omit");
    assert.match(call.headers.apikey, /^sb_publishable_/);
    assert.equal(call.headers.Authorization, undefined);
    assert.equal(call.payload.p_code, "ABC123");
    assert.equal(call.payload.p_payload.source_type, type);
    for (const key of Object.keys(values)) assert.equal(fields[key].value, "");
    assert.equal(fields["pairing-form"].hidden, true);
  });
}

test("no transmission for an invalid code", async () => {
  const { fields, calls } = page("iptv-pairing", "bad");
  await fields["pairing-form"].submit(event);
  assert.equal(calls.length, 0);
});

for (const legacy of [false, true]) {
  test("TV login with " + (legacy ? "legacy query" : "fragment"), async () => {
    const { fields, calls } = page("tv-login", "a".repeat(48), legacy, false);
    assert.equal(fields.login.hidden, false);
    await fields.login.submit(event);
    assert.equal(calls.length, 1);
    assert.equal(calls[0].url, api + "/auth/v1/token?grant_type=password");
    assert.equal(calls[0].redirect, "error");
  });
}
