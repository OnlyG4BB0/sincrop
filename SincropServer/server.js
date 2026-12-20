// Server Sincrop: mette in contatto due telefoni e inoltra l'audio Opus compresso.
// Messaggi di testo (JSON) = segnalazione, messaggi binari = pacchetti audio.
import { createServer } from "node:http";
import { randomUUID, createSign } from "node:crypto";
import { readFileSync, writeFileSync, existsSync } from "node:fs";
import { WebSocketServer } from "ws";

const PORT = Number(process.env.PORT || 3090);
const APP_KEY = process.env.SINCROP_KEY || "sincrop-dev-key";
const INVITE_TTL_MS = 45_000;
const TOKENS_FILE = process.env.TOKENS_FILE || "./tokens.json";
const FIREBASE_SA = process.env.FIREBASE_SA || "";

/** chiave numero -> socket */
const online = new Map();
/** callId -> { id, from, to, fromWs, toWs, state, timer } */
const calls = new Map();
/** chiave numero destinatario -> callId in attesa che si colleghi */
const pending = new Map();

const log = (...a) => console.log(new Date().toISOString(), ...a);

/** Confronta i numeri sulle ultime 10 cifre: "+39 348..." e "348..." coincidono. */
function keyOf(number) {
  const d = String(number || "").replace(/\D/g, "");
  return d.length > 10 ? d.slice(-10) : d;
}

// ---------- notifiche push (Firebase Cloud Messaging) ----------
// Svegliano l'app quando arriva una chiamata Sincrop e il telefono non è collegato.

/** chiave numero -> token push del telefono */
let pushTokens = {};
try { if (existsSync(TOKENS_FILE)) pushTokens = JSON.parse(readFileSync(TOKENS_FILE, "utf8")); } catch { pushTokens = {}; }
const saveTokens = () => { try { writeFileSync(TOKENS_FILE, JSON.stringify(pushTokens)); } catch (e) { log("tokens", e.message); } };

let serviceAccount = null;
try { if (FIREBASE_SA && existsSync(FIREBASE_SA)) serviceAccount = JSON.parse(readFileSync(FIREBASE_SA, "utf8")); } catch { serviceAccount = null; }
let access = { token: null, exp: 0 };

async function googleAccessToken() {
  if (access.token && Date.now() < access.exp - 60_000) return access.token;
  const now = Math.floor(Date.now() / 1000);
  const b64 = (o) => Buffer.from(JSON.stringify(o)).toString("base64url");
  const unsigned = b64({ alg: "RS256", typ: "JWT" }) + "." + b64({
    iss: serviceAccount.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now, exp: now + 3600,
  });
  const sig = createSign("RSA-SHA256").update(unsigned).sign(serviceAccount.private_key, "base64url");
  const r = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion: `${unsigned}.${sig}` }),
  });
  const j = await r.json();
  if (!j.access_token) throw new Error("accesso Google non riuscito");
  access = { token: j.access_token, exp: Date.now() + j.expires_in * 1000 };
  return access.token;
}

async function pushWake(key, from) {
  const token = pushTokens[key];
  if (!serviceAccount || !token) return false;
  try {
    const r = await fetch(`https://fcm.googleapis.com/v1/projects/${serviceAccount.project_id}/messages:send`, {
      method: "POST",
      headers: { authorization: `Bearer ${await googleAccessToken()}`, "content-type": "application/json" },
      body: JSON.stringify({ message: { token, data: { t: "invite", caller: String(from || "") }, android: { priority: "HIGH", ttl: "40s" } } }),
    });
    if (!r.ok) {
      const body = await r.text();
      if (body.includes("UNREGISTERED")) { delete pushTokens[key]; saveTokens(); }
      log("push non riuscita", r.status);
      return false;
    }
    log("push inviata");
    return true;
  } catch (e) {
    log("push errore", e.message);
    return false;
  }
}

function send(ws, obj) {
  if (ws && ws.readyState === 1) ws.send(JSON.stringify(obj));
}

function endCall(call, reason, by) {
  if (!calls.has(call.id)) return;
  calls.delete(call.id);
  clearTimeout(call.timer);
  if (pending.get(keyOf(call.to)) === call.id) pending.delete(keyOf(call.to));
  for (const ws of [call.fromWs, call.toWs]) {
    if (ws && ws !== by) send(ws, { t: "ended", callId: call.id, reason });
    if (ws && ws.callId === call.id) ws.callId = null;
  }
  log("call end", call.id, reason);
}

function deliverInvite(call) {
  const target = online.get(keyOf(call.to));
  if (!target) return false;
  call.toWs = target;
  send(target, { t: "incoming", callId: call.id, from: call.from });
  send(call.fromWs, { t: "ringing", callId: call.id });
  pending.delete(keyOf(call.to));
  return true;
}

const http = createServer((req, res) => {
  if (req.url === "/sincrop/register" && req.method === "POST") {
    // L'app registra il suo token push: { number, token }
    if (req.headers["x-sincrop-key"] !== APP_KEY) { res.writeHead(401).end(); return; }
    let body = "";
    req.on("data", (c) => { body += c; if (body.length > 4096) req.destroy(); });
    req.on("end", () => {
      try {
        const { number, token } = JSON.parse(body);
        const k = keyOf(number);
        if (!k || typeof token !== "string" || token.length < 20 || token.length > 4096) throw new Error();
        pushTokens[k] = token;
        saveTokens();
        log("register", k.slice(0, 3) + "…");
        res.writeHead(204).end();
      } catch {
        res.writeHead(400).end();
      }
    });
    return;
  }
  if (req.url === "/sincrop/health") {
    res.writeHead(200, { "content-type": "application/json" });
    res.end(JSON.stringify({ ok: true, online: online.size, calls: calls.size, push: !!serviceAccount }));
  } else {
    res.writeHead(404).end();
  }
});

const wss = new WebSocketServer({ server: http, path: "/sincrop/ws", maxPayload: 1024 * 1024 });

wss.on("connection", (ws, req) => {
  if (req.headers["x-sincrop-key"] !== APP_KEY) { ws.close(4001, "chiave non valida"); return; }
  ws.isAlive = true;
  ws.on("pong", () => { ws.isAlive = true; });

  ws.on("message", (data, isBinary) => {
    // Audio: inoltro diretto all'altro capo della chiamata attiva.
    if (isBinary) {
      const call = ws.callId && calls.get(ws.callId);
      if (call && call.state === "active") {
        const other = ws === call.fromWs ? call.toWs : call.fromWs;
        if (other && other.readyState === 1 && other.bufferedAmount < 262_144) other.send(data, { binary: true });
      }
      return;
    }
    let m;
    try { m = JSON.parse(data.toString()); } catch { return; }

    switch (m.t) {
      case "hello": {
        const k = keyOf(m.number);
        if (!k) return;
        const prev = online.get(k);
        if (prev && prev !== ws) prev.close(4000, "sostituito");
        ws.number = m.number;
        ws.key = k;
        online.set(k, ws);
        send(ws, { t: "welcome" });
        log("hello", k.slice(0, 3) + "…");
        const waiting = pending.get(k);
        if (waiting && calls.has(waiting)) deliverInvite(calls.get(waiting));
        break;
      }
      case "invite": {
        if (!ws.key || !m.to) return;
        const call = {
          id: randomUUID(), from: ws.number, to: String(m.to),
          fromWs: ws, toWs: null, state: "inviting", timer: null,
        };
        calls.set(call.id, call);
        ws.callId = call.id;
        send(ws, { t: "invited", callId: call.id });
        if (!deliverInvite(call)) {
          pending.set(keyOf(call.to), call.id);
          pushWake(keyOf(call.to), call.from);
        }
        call.timer = setTimeout(() => {
          endCall(call, call.toWs ? "nessuna risposta" : "non raggiungibile su Sincrop");
        }, INVITE_TTL_MS);
        log("invite", call.id);
        break;
      }
      case "accept": {
        const call = calls.get(m.callId);
        if (!call || call.toWs !== ws || call.state !== "inviting") return;
        clearTimeout(call.timer);
        call.state = "active";
        ws.callId = call.id;
        send(call.fromWs, { t: "connected", callId: call.id });
        send(ws, { t: "connected", callId: call.id });
        log("accept", call.id);
        break;
      }
      case "decline":
      case "hangup": {
        const call = calls.get(m.callId);
        if (call && (call.fromWs === ws || call.toWs === ws)) {
          endCall(call, m.t === "decline" ? "rifiutata" : "chiusa", ws);
        }
        break;
      }
      case "relay": {
        // Lavagna, sticker, stato schermo: inoltrati così come sono all'altro capo.
        const call = ws.callId && calls.get(ws.callId);
        if (call && call.state === "active" && m.d) {
          send(ws === call.fromWs ? call.toWs : call.fromWs, { t: "relay", d: m.d });
        }
        break;
      }
      case "ping":
        send(ws, { t: "pong" });
        break;
    }
  });

  ws.on("close", () => {
    if (ws.key && online.get(ws.key) === ws) online.delete(ws.key);
    for (const call of [...calls.values()]) {
      if (call.fromWs === ws || call.toWs === ws) {
        // Un invito già consegnato resta valido se il destinatario si ricollega.
        if (call.state === "inviting" && call.toWs === ws) { call.toWs = null; pending.set(keyOf(call.to), call.id); continue; }
        endCall(call, "connessione persa", ws);
      }
    }
  });
});

setInterval(() => {
  for (const ws of wss.clients) {
    if (!ws.isAlive) { ws.terminate(); continue; }
    ws.isAlive = false;
    ws.ping();
  }
}, 25_000);

http.listen(PORT, "127.0.0.1", () => log(`Sincrop server su 127.0.0.1:${PORT}`));
