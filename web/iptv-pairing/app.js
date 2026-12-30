"use strict";
// Only the public personal Supabase key belongs here. Playlist payloads are sent
// directly to the personal Supabase RPC `submit_iptv_pairing` and cleared after pickup.
const API = "https://athgklmjipltuskdfvov.supabase.co";
const KEY = "sb_publishable_hgibv-HY_9aguZ-xB6KpGg_tzTjWdeR";
const CODE_RE = /^[A-Z0-9]{6}$/;
const $ = (id) => document.getElementById(id);

const rawCode = (new URLSearchParams(location.hash.slice(1)).get("code") ||
  new URLSearchParams(location.search).get("code") || "").trim().toUpperCase();
history.replaceState(null, "", location.pathname);

let busy = false;

function setStatus(message, kind = "") {
  const el = $("status");
  el.textContent = message;
  el.classList.toggle("error", kind === "error");
  el.classList.toggle("success", kind === "success");
}

function updateSourceFields() {
  const kind = $("sourceType").value;
  for (const [type, group] of [["xtream","fields-xtream"],["m3u_url","fields-m3u"],["stalker","fields-stalker"]]) {
    for (const input of $(group).querySelectorAll("input")) input.disabled = kind !== type;
  }
  $("fields-xtream").hidden = kind !== "xtream";
  $("fields-m3u").hidden = kind !== "m3u_url";
  $("fields-stalker").hidden = kind !== "stalker";
}

function val(id) {
  return ($(id).value || "").trim();
}

function normalizeUrl(raw) {
  const trimmed = raw.trim();
  if (!trimmed) return "";
  return /^https?:\/\//i.test(trimmed) ? trimmed : "http://" + trimmed;
}

function buildPayload() {
  const sourceType = $("sourceType").value;
  const payload = { source_type: sourceType };
  const name = val("name");
  if (name) payload.name = name;
  const epgUrl = normalizeUrl(val("epgUrl"));
  if (epgUrl) payload.epg_url = epgUrl;

  if (sourceType === "xtream") {
    const baseUrl = normalizeUrl(val("xtreamBaseUrl"));
    const username = val("xtreamUsername");
    const password = $("xtreamPassword").value;
    if (!baseUrl || !username || !password) {
      throw new Error("Renseignez l’adresse du serveur, le nom d’utilisateur et le mot de passe.");
    }
    payload.base_url = baseUrl;
    payload.username = username;
    payload.password = password;
    const ua = val("xtreamUserAgent");
    if (ua) payload.user_agent = ua;
  } else if (sourceType === "m3u_url") {
    const url = normalizeUrl(val("m3uUrl"));
    if (!url) {
      throw new Error("Renseignez l’URL complète de la playlist M3U.");
    }
    payload.url = url;
    const ua = val("m3uUserAgent");
    if (ua) payload.user_agent = ua;
  } else if (sourceType === "stalker") {
    const portalUrl = normalizeUrl(val("stalkerPortalUrl"));
    const mac = val("stalkerMac").toUpperCase();
    if (!portalUrl || !mac) {
      throw new Error("Renseignez l’URL du portail et l’adresse MAC.");
    }
    payload.portal_url = portalUrl;
    payload.mac_address = mac;
    const optional = [
      ["stalker_username", val("stalkerUsername")],
      ["stalker_password", $("stalkerPassword").value],
      ["serial_number", val("stalkerSerial")],
      ["device_id", val("stalkerDeviceId")],
      ["device_id2", val("stalkerDeviceId2")],
      ["signature", val("stalkerSignature")],
      ["stb_model", val("stalkerStbModel")],
      ["hw_version", val("stalkerHwVersion")],
    ];
    for (const [k, v] of optional) {
      if (v) payload[k] = v;
    }
  }
  return payload;
}

function friendly(error) {
  const msg = (error && error.message) ? error.message : "";
  if (/Renseignez/i.test(msg)) return msg;
  if (/expired|not_found|invalid.*code|already/i.test(msg)) {
    return "Ce code a expiré ou n’est plus valide. Générez un nouveau code sur la TV.";
  }
  if (/rate|429|too many/i.test(msg)) return "Trop de tentatives. Patientez quelques instants.";
  if (/could not find the function|404/i.test(msg)) {
    return "La fonction Supabase submit_iptv_pairing n’est pas encore installée sur votre projet.";
  }
  if (/fetch|network|timeout|abort/i.test(msg)) {
    return "Connexion interrompue. Vérifiez Internet et réessayez.";
  }
  return "Impossible d’envoyer la playlist. Vérifiez le code affiché sur la TV et réessayez.";
}

async function submitPairing(code, payload) {
  const response = await fetch(API + "/rest/v1/rpc/submit_iptv_pairing", {
    method: "POST",
    headers: {
      apikey: KEY,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({ p_code: code, p_payload: payload }),
    cache: "no-store",
    redirect: "error",
    credentials: "omit",
    signal: AbortSignal.timeout(15000),
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    throw new Error(data.msg || data.message || data.error_description || data.error || String(response.status));
  }
  if (data?.ok !== true) throw new Error("Unconfirmed submission");
  return data;
}

$("sourceType").addEventListener("change", updateSourceFields);
$("code").addEventListener("input", () => {
  $("code").value = $("code").value.toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, 6);
});

$("pairing-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  if (busy) return;
  const code = val("code").toUpperCase();
  if (!CODE_RE.test(code)) {
    setStatus("Le code doit contenir exactement 6 lettres ou chiffres.", "error");
    return;
  }
  busy = true;
  $("submit").disabled = true;
  setStatus("Envoi de la playlist vers votre TV…");
  try {
    const payload = buildPayload();
    await submitPairing(code, payload);
    // Clear sensitive inputs immediately after handoff.
    $("pairing-form").reset();
    $("pairing-form").hidden = true;
    setStatus("Playlist envoyée ! Elle va apparaître sur votre TV dans quelques secondes. Vous pouvez fermer cette page.", "success");
  } catch (error) {
    setStatus(friendly(error), "error");
  } finally {
    busy = false;
    $("submit").disabled = false;
  }
});

if (CODE_RE.test(rawCode)) {
  $("code").value = rawCode;
  setStatus("Code détecté (" + rawCode + "). Remplissez les informations de votre playlist ci-dessous.");
} else {
  setStatus("Scannez le QR code affiché sur votre TV ou saisissez le code à 6 caractères.");
}
updateSourceFields();
$("pairing-form").hidden = false;
