#!/usr/bin/env bash
# End-to-end smoke test of the reference companion agent against the DeviceHub Link v1 contract.
set -euo pipefail
cd "$(dirname "$0")/.."

TMP=$(mktemp -d)
export HOME="$TMP/home"
mkdir -p "$HOME"
PORT=18787
LOG="$TMP/agent.log"

node companion-agent/agent.mjs --port "$PORT" --no-beacon --files-dir "$TMP/files" --name "Test Agent" >"$LOG" 2>&1 &
AGENT_PID=$!
cleanup() {
  kill "$AGENT_PID" 2>/dev/null || true
  wait "$AGENT_PID" 2>/dev/null || true
  rm -rf "$TMP"
}
trap cleanup EXIT

for _ in $(seq 1 50); do
  if curl -fsS "http://127.0.0.1:$PORT/dh/v1/info" >/dev/null 2>&1; then break; fi
  sleep 0.2
done

json() { node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{const o=JSON.parse(s);console.log(o[process.argv[1]] ?? "")})' "$1"; }

INFO=$(curl -fsS "http://127.0.0.1:$PORT/dh/v1/info")
echo "info: $INFO"
[ "$(printf '%s' "$INFO" | json protocol)" = "1" ]
[ "$(printf '%s' "$INFO" | json name)" = "Test Agent" ]

CHALLENGE=$(curl -fsS -X POST -H 'Content-Type: application/json' \
  -d '{"clientId":"cli-test","clientName":"Smoke Test"}' \
  "http://127.0.0.1:$PORT/dh/v1/pair/request")
PAIRING_ID=$(printf '%s' "$CHALLENGE" | json pairingId)
PIN=$(grep -o 'Code PIN : [0-9]\{6\}' "$LOG" | head -1 | grep -o '[0-9]\{6\}')
echo "challenge: $CHALLENGE (pin from log: $PIN)"
[ -n "$PAIRING_ID" ] && [ -n "$PIN" ]

STATUS=$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
  -d "{\"pairingId\":\"$PAIRING_ID\",\"pin\":\"000000\",\"clientId\":\"cli-test\",\"clientName\":\"Smoke Test\"}" \
  "http://127.0.0.1:$PORT/dh/v1/pair/confirm")
echo "confirm with wrong pin -> HTTP $STATUS"
[ "$STATUS" = "401" ]

RESULT=$(curl -fsS -X POST -H 'Content-Type: application/json' \
  -d "{\"pairingId\":\"$PAIRING_ID\",\"pin\":\"$PIN\",\"clientId\":\"cli-test\",\"clientName\":\"Smoke Test\"}" \
  "http://127.0.0.1:$PORT/dh/v1/pair/confirm")
TOKEN=$(printf '%s' "$RESULT" | json token)
echo "paired: deviceId=$(printf '%s' "$RESULT" | json deviceId) token=${TOKEN:0:6}…"
[ -n "$TOKEN" ]

echo "health: $(curl -fsS "http://127.0.0.1:$PORT/dh/v1/health")"

STATUS=$(curl -s -o /dev/null -w '%{http_code}' -X POST -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"key":"home"}' "http://127.0.0.1:$PORT/dh/v1/remote")
echo "remote -> HTTP $STATUS (attendu 501)"
[ "$STATUS" = "501" ]

STATUS=$(curl -s -o /dev/null -w '%{http_code}' -X PUT --data-binary 'x' \
  "http://127.0.0.1:$PORT/dh/v1/files?name=nope.txt")
echo "upload without token -> HTTP $STATUS (attendu 401)"
[ "$STATUS" = "401" ]

echo "contenu de test $(date)" > "$TMP/payload.txt"
ACK=$(curl -fsS -X PUT -H "Authorization: Bearer $TOKEN" \
  --data-binary @"$TMP/payload.txt" "http://127.0.0.1:$PORT/dh/v1/files?name=payload.txt")
echo "upload: $ACK"
[ "$(printf '%s' "$ACK" | json fileName)" = "payload.txt" ]
cmp "$TMP/payload.txt" "$TMP/files/payload.txt"

# A path-ish name is reduced to its base name, never written outside the receive directory.
curl -fsS -X PUT -H "Authorization: Bearer $TOKEN" \
  --data-binary 'x' "http://127.0.0.1:$PORT/dh/v1/files?name=..%2Fescape.txt" >/dev/null
[ -f "$TMP/files/escape.txt" ]
[ ! -f "$TMP/escape.txt" ]
STATUS=$(curl -s -o /dev/null -w '%{http_code}' -X PUT -H "Authorization: Bearer $TOKEN" \
  --data-binary 'x' "http://127.0.0.1:$PORT/dh/v1/files?name=..")
echo "upload with reserved name -> HTTP $STATUS (attendu 400)"
[ "$STATUS" = "400" ]

echo "health after upload: $(curl -fsS "http://127.0.0.1:$PORT/dh/v1/health")"

# Rotation: pairing the same client again must revoke the previous token.
CHALLENGE2=$(curl -fsS -X POST -H 'Content-Type: application/json' \
  -d '{"clientId":"cli-test","clientName":"Smoke Test"}' \
  "http://127.0.0.1:$PORT/dh/v1/pair/request")
PAIRING_ID2=$(printf '%s' "$CHALLENGE2" | json pairingId)
PIN2=$(grep -o 'Code PIN : [0-9]\{6\}' "$LOG" | tail -1 | grep -o '[0-9]\{6\}')
RESULT2=$(curl -fsS -X POST -H 'Content-Type: application/json' \
  -d "{\"pairingId\":\"$PAIRING_ID2\",\"pin\":\"$PIN2\",\"clientId\":\"cli-test\",\"clientName\":\"Smoke Test\"}" \
  "http://127.0.0.1:$PORT/dh/v1/pair/confirm")
TOKEN2=$(printf '%s' "$RESULT2" | json token)
[ -n "$TOKEN2" ] && [ "$TOKEN2" != "$TOKEN" ]
STATUS=$(curl -s -o /dev/null -w '%{http_code}' -X PUT -H "Authorization: Bearer $TOKEN" \
  --data-binary 'x' "http://127.0.0.1:$PORT/dh/v1/files?name=old.txt")
echo "re-pairing revokes the previous token -> HTTP $STATUS (attendu 401)"
[ "$STATUS" = "401" ]
STATUS=$(curl -s -o /dev/null -w '%{http_code}' -X PUT -H "Authorization: Bearer $TOKEN2" \
  --data-binary 'x' "http://127.0.0.1:$PORT/dh/v1/files?name=new.txt")
echo "rotated token still works -> HTTP $STATUS (attendu 201)"
[ "$STATUS" = "201" ]

# Revocation from the command line, on a stopped agent (state is read at startup).
kill "$AGENT_PID" 2>/dev/null || true
wait "$AGENT_PID" 2>/dev/null || true
REVOKED=$(node companion-agent/agent.mjs --revoke-all)
echo "revoke-all: $REVOKED"
node companion-agent/agent.mjs --port "$PORT" --no-beacon --files-dir "$TMP/files" --name "Test Agent" >"$LOG" 2>&1 &
AGENT_PID=$!
for _ in $(seq 1 50); do
  if curl -fsS "http://127.0.0.1:$PORT/dh/v1/info" >/dev/null 2>&1; then break; fi
  sleep 0.2
done
STATUS=$(curl -s -o /dev/null -w '%{http_code}' -X PUT -H "Authorization: Bearer $TOKEN2" \
  --data-binary 'x' "http://127.0.0.1:$PORT/dh/v1/files?name=after-revoke.txt")
echo "revoked token -> HTTP $STATUS (attendu 401)"
[ "$STATUS" = "401" ]

PAIRINGS=$(node companion-agent/agent.mjs --list-pairings)
echo "list-pairings: $PAIRINGS"

echo "OK — agent de référence conforme au protocole, jetons à durée de vie et révocables."
