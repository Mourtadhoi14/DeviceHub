#!/usr/bin/env node
/**
 * DeviceHub Link v1 — reference companion agent.
 *
 * Makes a Windows / Linux / macOS machine discoverable and pairable from the DeviceHub
 * Android app. Zero dependencies, Node.js >= 18.
 *
 * Implemented for real: discovery beacon (UDP 47894), info, health, PIN pairing,
 * authenticated file reception, and system input injection (remote control) when a
 * supported injector is available (xdotool/wtype on Linux, SendInput on Windows,
 * osascript on macOS). Otherwise `remote` is not advertised and the route 501s.
 *
 * Token policy (local, no wire change): tokens expire after 30 days, pairing the same
 * client again rotates (revokes) its previous token, and `--revoke-all` clears every
 * pairing. `--list-pairings` shows who currently holds a token.
 *
 * Usage:
 *   node agent.mjs [--name "Studio PC"] [--port 8787] [--platform linux]
 *                  [--files-dir ~/DeviceHub] [--no-files] [--no-beacon]
 *   node agent.mjs --list-pairings
 *   node agent.mjs --revoke-all
 */
import http from "node:http";
import dgram from "node:dgram";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { execFileSync, execSync } from "node:child_process";

const PROTOCOL_VERSION = 1;
const DEFAULT_PORT = 8787;
const BEACON_PORT = 47894;
const BEACON_MAGIC = "DEVICEHUB1";
const MAX_UPLOAD_BYTES = 512 * 1024 * 1024;
const PAIRING_TTL_MS = 120_000;
const MAX_PIN_ATTEMPTS = 5;
const TOKEN_TTL_MS = 30 * 24 * 3600 * 1000;
// State files written before token metadata existed only hold bare digests.
const LEGACY_TOKEN_GRACE_MS = 24 * 3600 * 1000;

// ---------------------------------------------------------------------------
// Configuration
// ---------------------------------------------------------------------------
const argv = process.argv.slice(2);
const flag = (name) => argv.includes(name);
const option = (name, fallback) => {
  const index = argv.indexOf(name);
  return index >= 0 && argv[index + 1] ? argv[index + 1] : fallback;
};

const home = os.homedir();
const stateDir = path.join(home, ".devicehub");
const statePath = path.join(stateDir, "agent-state.json");
const filesDir = path.resolve(option("--files-dir", path.join(home, "DeviceHub")));
const port = Number.parseInt(option("--port", process.env.DEVICEHUB_PORT ?? DEFAULT_PORT), 10);
const platform = option("--platform", process.env.DEVICEHUB_PLATFORM ?? defaultPlatform());
const filesEnabled = !flag("--no-files") && process.env.DEVICEHUB_FILES !== "0";
const beaconEnabled = !flag("--no-beacon") && process.env.DEVICEHUB_BEACON !== "0";

function defaultPlatform() {
  switch (process.platform) {
    case "win32":
      return "windows";
    case "darwin":
      return "linux"; // macOS speaks the same Unix agent protocol.
    default:
      return "linux";
  }
}

// ---------------------------------------------------------------------------
// Persistent identity + trusted token digests
// ---------------------------------------------------------------------------
function normaliseToken(entry, now) {
  if (!entry || typeof entry !== "object") return null;
  if (typeof entry.hash !== "string" || !/^[0-9a-f]{64}$/.test(entry.hash)) return null;
  const issuedAt = Number.isFinite(entry.issuedAt) ? entry.issuedAt : now;
  return {
    hash: entry.hash,
    clientId: typeof entry.clientId === "string" ? entry.clientId : "unknown",
    clientName: typeof entry.clientName === "string" ? entry.clientName : "appareil inconnu",
    issuedAt,
    expiresAt: Number.isFinite(entry.expiresAt) ? entry.expiresAt : issuedAt + TOKEN_TTL_MS,
    lastUsedAt: Number.isFinite(entry.lastUsedAt) ? entry.lastUsedAt : null,
  };
}

function loadState() {
  const now = Date.now();
  try {
    const raw = JSON.parse(fs.readFileSync(statePath, "utf8"));
    const tokens = (Array.isArray(raw.tokens) ? raw.tokens : [])
      .map((entry) => normaliseToken(entry, now))
      .filter((token) => token && token.expiresAt > now);
    for (const hash of Array.isArray(raw.tokenHashes) ? raw.tokenHashes : []) {
      const migrated = normaliseToken(
        {
          hash,
          clientId: "legacy-v1",
          clientName: "appairage v1 (sans métadonnées)",
          issuedAt: now,
          expiresAt: now + LEGACY_TOKEN_GRACE_MS,
        },
        now,
      );
      if (migrated && !tokens.some((token) => token.hash === migrated.hash)) tokens.push(migrated);
    }
    return {
      id: typeof raw.id === "string" && raw.id.length >= 8 ? raw.id : crypto.randomUUID(),
      name:
        typeof raw.name === "string" && raw.name.trim()
          ? raw.name.trim()
          : option("--name", os.hostname()),
      tokens,
    };
  } catch {
    return { id: crypto.randomUUID(), name: option("--name", os.hostname()), tokens: [] };
  }
}

fs.mkdirSync(stateDir, { recursive: true, mode: 0o700 });
const state = loadState();
if (option("--name")) state.name = option("--name").slice(0, 60);
persistState();

// Local pairing administration. Stop a running agent first: state is read at startup.
if (flag("--list-pairings") || flag("--revoke-all")) {
  const active = state.tokens.filter((token) => token.expiresAt > Date.now());
  if (flag("--revoke-all")) {
    state.tokens = [];
    persistState();
    console.log(`${active.length} appairage(s) révoqué(s). Les appareils devront resaisir un PIN.`);
  } else {
    console.log(`${active.length} appairage(s) actif(s) :`);
    for (const token of active) {
      const expires = new Date(token.expiresAt).toISOString().slice(0, 10);
      console.log(`  ${token.clientName} (${token.clientId}) — expire le ${expires}`);
    }
    if (active.length === 0) console.log("  aucun");
  }
  process.exit(0);
}

function persistState() {
  const temp = `${statePath}.tmp`;
  fs.writeFileSync(temp, `${JSON.stringify(state, null, 2)}\n`, { mode: 0o600 });
  fs.renameSync(temp, statePath);
}

const startedAt = Date.now();

// ---------------------------------------------------------------------------
// Remote control injection (chantier 2)
// ---------------------------------------------------------------------------
// Maps a RemoteKey wire name to a system-level input. Nothing is faked: if no
// injector is available, `remote` is simply not advertised and the route 501s.
const REMOTE_KEY_MAP = {
  up: { xdotool: "Up", wtype: "Up", vk: 0x26 },
  down: { xdotool: "Down", wtype: "Down", vk: 0x28 },
  left: { xdotool: "Left", wtype: "Left", vk: 0x25 },
  right: { xdotool: "Right", wtype: "Right", vk: 0x27 },
  select: { xdotool: "Return", wtype: "Return", vk: 0x0d },
  back: { xdotool: "Escape", wtype: "Escape", vk: 0x1b },
  home: { xdotool: "Super_L", wtype: "Super_L", vk: 0x5b },
  menu: { xdotool: "Menu", wtype: "Menu", vk: 0x5d },
  play_pause: { xdotool: "XF86AudioPlay", wtype: "XF86AudioPlay", vk: 0xb3 },
  volume_up: { xdotool: "XF86AudioRaiseVolume", wtype: "XF86AudioRaiseVolume", vk: 0xaf },
  volume_down: { xdotool: "XF86AudioLowerVolume", wtype: "XF86AudioLowerVolume", vk: 0xae },
  mute: { xdotool: "XF86AudioMute", wtype: "XF86AudioMute", vk: 0xad },
  power: { xdotool: "XF86PowerOff", wtype: "XF86PowerOff", vk: 0x5f },
  next: { xdotool: "XF86AudioNext", wtype: "XF86AudioNext", vk: 0xb0 },
  previous: { xdotool: "XF86AudioPrev", wtype: "XF86AudioPrev", vk: 0xb1 },
};

function whichBinary(name) {
  try {
    const cmd = process.platform === "win32" ? "where" : "command -v";
    execSync(`${cmd} ${name}`, { stdio: "ignore" });
    return true;
  } catch {
    return false;
  }
}

function detectRemoteInjector() {
  if (process.platform === "win32") return { type: "sendinput" };
  if (process.platform === "darwin") return { type: "osascript" };
  if (whichBinary("xdotool")) return { type: "xdotool" };
  if (whichBinary("wtype")) return { type: "wtype" };
  return null;
}

const remoteInjector = detectRemoteInjector();
const remoteEnabled = remoteInjector !== null;
const capabilities = ["health"];
if (filesEnabled) capabilities.push("files");
if (remoteEnabled) capabilities.push("remote");
let filesReceived = 0;

// ---------------------------------------------------------------------------
// Pairing
// ---------------------------------------------------------------------------
/** @type {Map<string, {pin: string, clientId: string, clientName: string, expiresAt: number, attempts: number}>} */
const pending = new Map();

function sha256(value) {
  return crypto.createHash("sha256").update(value, "utf8").digest("hex");
}

function safeEqualHex(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  try {
    return crypto.timingSafeEqual(Buffer.from(a, "hex"), Buffer.from(b, "hex"));
  } catch {
    return false;
  }
}

function isAuthorized(request) {
  const header = request.headers.authorization ?? "";
  const match = /^Bearer\s+(.+)$/i.exec(header);
  if (!match) return false;
  const digest = sha256(match[1].trim());
  const now = Date.now();
  const index = state.tokens.findIndex((token) => safeEqualHex(token.hash, digest));
  if (index < 0) return false;
  const record = state.tokens[index];
  if (record.expiresAt <= now) {
    state.tokens.splice(index, 1);
    persistState();
    return false;
  }
  record.lastUsedAt = now;
  return true;
}

function pruneExpiredTokens() {
  const now = Date.now();
  const before = state.tokens.length;
  state.tokens = state.tokens.filter((token) => token.expiresAt > now);
  if (state.tokens.length !== before) persistState();
}

setInterval(() => {
  const now = Date.now();
  for (const [id, entry] of pending) {
    if (entry.expiresAt <= now) pending.delete(id);
  }
  pruneExpiredTokens();
}, 15_000).unref();

// ---------------------------------------------------------------------------
// HTTP helpers
// ---------------------------------------------------------------------------
function sendJson(response, status, payload) {
  const body = JSON.stringify(payload);
  response.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Content-Length": Buffer.byteLength(body),
    "Cache-Control": "no-store",
  });
  response.end(body);
}

function fail(response, status, code, message) {
  sendJson(response, status, { error: code, message });
}

function readJsonBody(request, limit = 64 * 1024) {
  return new Promise((resolve) => {
    const chunks = [];
    let size = 0;
    request.on("data", (chunk) => {
      size += chunk.length;
      if (size > limit) {
        request.destroy();
        resolve(null);
        return;
      }
      chunks.push(chunk);
    });
    request.on("end", () => {
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString("utf8")));
      } catch {
        resolve(null);
      }
    });
    request.on("error", () => resolve(null));
  });
}

function sanitizeFileName(raw) {
  if (typeof raw !== "string") return null;
  const name = raw.trim().split("/").pop().split("\\").pop();
  if (!name || name.length > 120) return null;
  if (/[\u0000-\u001f\u007f]/.test(name)) return null;
  if (name === "." || name === "..") return null;
  return name;
}

function targetPath(name) {
  const resolved = path.resolve(filesDir, name);
  if (!resolved.startsWith(`${path.resolve(filesDir)}${path.sep}`)) return null;
  return resolved;
}

async function receiveFile(request, response, rawName) {
  const name = sanitizeFileName(rawName);
  if (!name) return fail(response, 400, "bad_name", "Nom de fichier invalide.");
  const destination = targetPath(name);
  if (!destination) return fail(response, 400, "bad_name", "Nom de fichier invalide.");

  const declared = Number.parseInt(request.headers["content-length"] ?? "", 10);
  if (Number.isFinite(declared) && declared > MAX_UPLOAD_BYTES) {
    return fail(response, 413, "too_large", "Fichier trop volumineux.");
  }

  fs.mkdirSync(filesDir, { recursive: true });
  const partial = `${destination}.part`;
  const target = fs.createWriteStream(partial);
  let received = 0;

  try {
    for await (const chunk of request) {
      received += chunk.length;
      if (received > MAX_UPLOAD_BYTES) {
        target.destroy();
        fs.rm(partial, { force: true }, () => {});
        return fail(response, 413, "too_large", "Fichier trop volumineux.");
      }
      if (!target.write(chunk)) {
        await new Promise((resolve, reject) => {
          target.once("drain", resolve);
          target.once("error", reject);
        });
      }
    }
    await new Promise((resolve, reject) => {
      target.end(() => resolve());
      target.once("error", reject);
    });
  } catch (error) {
    target.destroy();
    fs.rm(partial, { force: true }, () => {});
    return fail(response, 400, "upload_failed", `Réception interrompue : ${error.message}`);
  }

  if (Number.isFinite(declared) && declared !== received) {
    fs.rm(partial, { force: true }, () => {});
    return fail(response, 400, "truncated", "Corps de requête incomplet.");
  }

  fs.renameSync(partial, destination);
  filesReceived += 1;
  console.log(`[files] reçu ${name} (${received} octets) → ${destination}`);
  sendJson(response, 201, { ok: true, fileName: name, bytes: received });
}

// ---------------------------------------------------------------------------
// Remote key injection
// ---------------------------------------------------------------------------
function injectRemoteKey(key) {
  const mapping = REMOTE_KEY_MAP[key];
  if (!mapping) throw new Error("touche inconnue");
  const { type } = remoteInjector;
  if (type === "xdotool") {
    execFileSync("xdotool", ["key", "--clearmodifiers", mapping.xdotool], { stdio: "ignore" });
    return;
  }
  if (type === "wtype") {
    execFileSync("wtype", ["-k", mapping.wtype], { stdio: "ignore" });
    return;
  }
  if (type === "sendinput") {
    const script = `
$code = @'
using System;
using System.Runtime.InteropServices;
public class DhInput {
  [StructLayout(LayoutKind.Sequential)]
  public struct INPUT { public uint type; public KEYBDINPUT ki; }
  [StructLayout(LayoutKind.Sequential)]
  public struct KEYBDINPUT { public ushort wVk; public ushort wScan; public uint dwFlags; public uint time; public IntPtr dwExtraInfo; }
  [DllImport("user32.dll", SetLastError=true)]
  public static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);
}
'@
Add-Type -TypeDefinition $code
$inp = New-Object DhInput+INPUT
$inp.type = 1
$inp.ki.wVk = ${mapping.vk}
$inp.ki.dwFlags = 0
[DhInput]::SendInput(1, @($inp), [Runtime.InteropServices.Marshal]::SizeOf($inp)) | Out-Null
$inp.ki.dwFlags = 2
[DhInput]::SendInput(1, @($inp), [Runtime.InteropServices.Marshal]::SizeOf($inp)) | Out-Null
`;
    execFileSync("powershell.exe", ["-NoProfile", "-NonInteractive", "-Command", script], {
      stdio: "ignore",
      windowsHide: true,
    });
    return;
  }
  if (type === "osascript") {
    // Best-effort: map a few keys via System Events key code.
    const osaMap = {
      up: 126, down: 125, left: 123, right: 124, select: 36, back: 53,
      home: 115, menu: 110, volume_up: 10, volume_down: 11, mute: 10,
    };
    const code = osaMap[key];
    if (code === undefined) throw new Error("touche non supportée sur macOS");
    execFileSync("osascript", ["-e", `tell application "System Events" to key code ${code}`], {
      stdio: "ignore",
    });
    return;
  }
  throw new Error("injecteur inconnu");
}

// ---------------------------------------------------------------------------
// Router
// ---------------------------------------------------------------------------
const server = http.createServer(async (request, response) => {
  const url = new URL(request.url ?? "/", `http://${request.headers.host ?? "localhost"}`);
  const route = `${request.method} ${url.pathname}`;
  console.log(`[http] ${route}${request.headers.authorization ? " (auth)" : ""}`);

  switch (route) {
    case "GET /dh/v1/info":
      return sendJson(response, 200, {
        id: state.id,
        name: state.name,
        platform,
        protocol: PROTOCOL_VERSION,
        capabilities,
        model: os.type(),
        firmware: os.release(),
      });

    case "GET /dh/v1/health":
      return sendJson(response, 200, {
        status: "ok",
        deviceId: state.id,
        uptimeSeconds: Math.floor((Date.now() - startedAt) / 1000),
        filesReceived,
      });

    case "POST /dh/v1/pair/request": {
      const payload = await readJsonBody(request);
      if (!payload || typeof payload.clientId !== "string" || typeof payload.clientName !== "string") {
        return fail(response, 400, "bad_request", "clientId et clientName sont obligatoires.");
      }
      if (!payload.clientId.trim() || !payload.clientName.trim()) {
        return fail(response, 400, "bad_request", "clientId et clientName sont obligatoires.");
      }
      const pairingId = crypto.randomUUID();
      const pin = String(crypto.randomInt(0, 1_000_000)).padStart(6, "0");
      pending.set(pairingId, {
        pin,
        clientId: payload.clientId,
        clientName: payload.clientName.slice(0, 80),
        expiresAt: Date.now() + PAIRING_TTL_MS,
        attempts: 0,
      });
      console.log(
        `\n  Appairage demandé par « ${payload.clientName} ».\n` +
          `  Code PIN : ${pin}   (valable ${PAIRING_TTL_MS / 1000} s)\n`,
      );
      return sendJson(response, 200, {
        pairingId,
        pinLength: pin.length,
        expiresInSeconds: PAIRING_TTL_MS / 1000,
      });
    }

    case "POST /dh/v1/pair/confirm": {
      const payload = await readJsonBody(request);
      if (!payload || typeof payload.pairingId !== "string") {
        return fail(response, 400, "bad_request", "Corps JSON invalide.");
      }
      const entry = pending.get(payload.pairingId);
      if (!entry) return fail(response, 409, "pairing_expired", "Aucune demande d'appairage en attente.");
      if (entry.expiresAt < Date.now()) {
        pending.delete(payload.pairingId);
        return fail(response, 409, "pairing_expired", "Code expiré : relancez l'appairage.");
      }
      if (entry.attempts >= MAX_PIN_ATTEMPTS) {
        pending.delete(payload.pairingId);
        return fail(response, 409, "too_many_attempts", "Trop de tentatives : demande invalidée.");
      }
      if (payload.pin !== entry.pin || payload.clientId !== entry.clientId) {
        entry.attempts += 1;
        return fail(response, 401, "bad_pin", "Code PIN incorrect.");
      }

      pending.delete(payload.pairingId);
      const token = crypto.randomBytes(32).toString("base64url");
      const issuedAt = Date.now();
      // Rotation: a new pairing replaces the tokens previously issued to this client.
      state.tokens = state.tokens.filter(
        (record) => record.clientId !== entry.clientId && record.expiresAt > issuedAt,
      );
      state.tokens.push({
        hash: sha256(token),
        clientId: entry.clientId,
        clientName: entry.clientName,
        issuedAt,
        expiresAt: issuedAt + TOKEN_TTL_MS,
        lastUsedAt: null,
      });
      persistState();
      console.log(
        `[pair] « ${entry.clientName} » appairé (jeton valable ${TOKEN_TTL_MS / 86_400_000} jours).`,
      );
      return sendJson(response, 200, { deviceId: state.id, token, capabilities });
    }

    case "POST /dh/v1/remote": {
      if (!isAuthorized(request)) {
        return fail(response, 401, "unauthorized", "Jeton d'appairage requis.");
      }
      if (!remoteEnabled) {
        return fail(
          response,
          501,
          "remote_unavailable",
          "Cet agent n'implémente pas l'injection d'entrées système. Aucune commande simulée.",
        );
      }
      const payload = await readJsonBody(request);
      const key = typeof payload?.key === "string" ? payload.key.trim().toLowerCase() : "";
      if (!REMOTE_KEY_MAP[key]) {
        return fail(response, 400, "bad_request", `Touche inconnue : ${key || "(vide)"}.`);
      }
      try {
        await injectRemoteKey(key);
        return sendJson(response, 200, { ok: true, key });
      } catch (error) {
        console.warn(`[remote] échec d'injection (${key}) : ${error?.message ?? error}`);
        return fail(response, 500, "remote_failed", `Injection impossible : ${error?.message ?? "erreur inconnue"}.`);
      }
    }

    case "PUT /dh/v1/files":
      if (!isAuthorized(request)) {
        return fail(response, 401, "unauthorized", "Jeton d'appairage requis.");
      }
      if (!filesEnabled) {
        return fail(response, 501, "files_unavailable", "Ce compagnon n'accepte pas de fichiers.");
      }
      return receiveFile(request, response, url.searchParams.get("name"));

    default: {
      const known = [
        "/dh/v1/info",
        "/dh/v1/health",
        "/dh/v1/pair/request",
        "/dh/v1/pair/confirm",
        "/dh/v1/remote",
        "/dh/v1/files",
      ];
      if (known.includes(url.pathname)) {
        return fail(response, 405, "method_not_allowed", `${request.method} non supporté sur cette route.`);
      }
      return fail(response, 404, "not_found", "Route inconnue. Protocole DeviceHub Link v1.");
    }
  }
});

server.requestTimeout = 0; // Large uploads.
server.headersTimeout = 30_000;
server.listen(port, "0.0.0.0", () => {
  console.log(`DeviceHub companion agent « ${state.name} » (${platform})`);
  console.log(`  id       : ${state.id}`);
  console.log(`  écoute   : http://0.0.0.0:${port}`);
  console.log(`  fichiers : ${filesEnabled ? filesDir : "désactivés"}`);
  console.log(`  capacités: ${capabilities.join(", ")}`);
  console.log(`  état     : ${statePath}`);
  if (!filesEnabled) console.log("  ⚠ réception de fichiers désactivée (--no-files).");
});

// ---------------------------------------------------------------------------
// UDP discovery beacon
// ---------------------------------------------------------------------------
let beaconSocket = null;
if (beaconEnabled) {
  beaconSocket = dgram.createSocket({ type: "udp4", reuseAddr: true });
  beaconSocket.on("error", (error) => console.warn(`[beacon] ${error.message}`));
  beaconSocket.bind(() => {
    try {
      beaconSocket.setBroadcast(true);
    } catch (error) {
      console.warn(`[beacon] diffusion indisponible : ${error.message}`);
    }
  });

  const payload = Buffer.from(
    JSON.stringify({
      magic: BEACON_MAGIC,
      id: state.id,
      name: state.name,
      platform,
      port,
      capabilities,
    }),
  );

  const broadcast = () => {
    for (const target of ["255.255.255.255", ...interfaceBroadcasts()]) {
      beaconSocket.send(payload, BEACON_PORT, target, () => {});
    }
  };
  broadcast();
  setInterval(broadcast, 3_000);
}

function interfaceBroadcasts() {
  const addresses = [];
  for (const entries of Object.values(os.networkInterfaces())) {
    for (const entry of entries ?? []) {
      if (entry.family === "IPv4" && !entry.internal && entry.netmask) {
        const ip = entry.address.split(".").map(Number);
        const mask = entry.netmask.split(".").map(Number);
        addresses.push(ip.map((octet, index) => (octet & mask[index]) | (~mask[index] & 255)).join("."));
      }
    }
  }
  return addresses;
}

// ---------------------------------------------------------------------------
// Shutdown
// ---------------------------------------------------------------------------
function shutdown(signal) {
  console.log(`\n[agent] arrêt (${signal}).`);
  persistState();
  server.close();
  beaconSocket?.close();
  setTimeout(() => process.exit(0), 200).unref();
}
process.on("SIGINT", () => shutdown("SIGINT"));
process.on("SIGTERM", () => shutdown("SIGTERM"));

// Exported for tests: importing the module must not start the agent twice.
export const __testing = { sanitizeFileName, targetPath, safeEqualHex };
export const agentPath = fileURLToPath(import.meta.url);
