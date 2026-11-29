#!/usr/bin/env node
/**
 * DeviceHub Link v1 — reference companion agent.
 *
 * Makes a Windows / Linux / macOS machine discoverable and pairable from the DeviceHub
 * Android app. Zero dependencies, Node.js >= 18.
 *
 * Implemented for real: discovery beacon (UDP 47894), info, health, PIN pairing,
 * authenticated file reception. System input injection is NOT implemented and is
 * reported as unavailable (HTTP 501) instead of being faked.
 *
 * Usage:
 *   node agent.mjs [--name "Studio PC"] [--port 8787] [--platform linux]
 *                  [--files-dir ~/DeviceHub] [--no-files] [--no-beacon]
 */
import http from "node:http";
import dgram from "node:dgram";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const PROTOCOL_VERSION = 1;
const DEFAULT_PORT = 8787;
const BEACON_PORT = 47894;
const BEACON_MAGIC = "DEVICEHUB1";
const MAX_UPLOAD_BYTES = 512 * 1024 * 1024;
const PAIRING_TTL_MS = 120_000;
const MAX_PIN_ATTEMPTS = 5;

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
function loadState() {
  try {
    const raw = JSON.parse(fs.readFileSync(statePath, "utf8"));
    return {
      id: typeof raw.id === "string" && raw.id.length >= 8 ? raw.id : crypto.randomUUID(),
      name:
        typeof raw.name === "string" && raw.name.trim()
          ? raw.name.trim()
          : option("--name", os.hostname()),
      tokenHashes: Array.isArray(raw.tokenHashes)
        ? raw.tokenHashes.filter((hash) => typeof hash === "string")
        : [],
    };
  } catch {
    return { id: crypto.randomUUID(), name: option("--name", os.hostname()), tokenHashes: [] };
  }
}

fs.mkdirSync(stateDir, { recursive: true, mode: 0o700 });
const state = loadState();
if (option("--name")) state.name = option("--name").slice(0, 60);
persistState();

function persistState() {
  const temp = `${statePath}.tmp`;
  fs.writeFileSync(temp, `${JSON.stringify(state, null, 2)}\n`, { mode: 0o600 });
  fs.renameSync(temp, statePath);
}

const capabilities = filesEnabled ? ["files", "health"] : ["health"];
const startedAt = Date.now();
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
  return state.tokenHashes.some((hash) => safeEqualHex(hash, digest));
}

setInterval(() => {
  const now = Date.now();
  for (const [id, entry] of pending) {
    if (entry.expiresAt <= now) pending.delete(id);
  }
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
      state.tokenHashes.push(sha256(token));
      persistState();
      console.log(`[pair] « ${entry.clientName} » appairé.`);
      return sendJson(response, 200, { deviceId: state.id, token, capabilities });
    }

    case "POST /dh/v1/remote":
      if (!isAuthorized(request)) {
        return fail(response, 401, "unauthorized", "Jeton d'appairage requis.");
      }
      return fail(
        response,
        501,
        "remote_unavailable",
        "Cet agent n'implémente pas l'injection d'entrées système. Aucune commande simulée.",
      );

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
  server.close();
  beaconSocket?.close();
  setTimeout(() => process.exit(0), 200).unref();
}
process.on("SIGINT", () => shutdown("SIGINT"));
process.on("SIGTERM", () => shutdown("SIGTERM"));

// Exported for tests: importing the module must not start the agent twice.
export const __testing = { sanitizeFileName, targetPath, safeEqualHex };
export const agentPath = fileURLToPath(import.meta.url);
