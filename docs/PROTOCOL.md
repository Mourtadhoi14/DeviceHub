# DeviceHub Link v1 — protocole

Version : **1**. Port HTTP par défaut : **8787**. Diffusion : mDNS `_devicehub._tcp.` et balise
UDP **47894**. Tout est local au réseau, en HTTP clair (voir `SECURITY.md`).

Le contrat de référence est
[`integrations/api/src/main/kotlin/dev/devicehub/link/LinkProtocol.kt`](../integrations/api/src/main/kotlin/dev/devicehub/link/LinkProtocol.kt) ;
l'agent Node de référence est
[`companion-agent/agent.mjs`](../companion-agent/agent.mjs).

## 1. Découverte

### 1.1 mDNS

Les agents publient `_devicehub._tcp.` avec, si disponibles, les attributs `id`, `platform` et
`capabilities`. Les Android TV sont détectés via `_androidtvremote2._tcp.`, en lecture seule.

### 1.2 Balise UDP

Un agent diffuse toutes les 3 secondes un datagramme JSON sur le port 47894 (broadcast et
adresses de diffusion des interfaces) :

```json
{
  "magic": "DEVICEHUB1",
  "id": "2d51e222-4ede-479c-be82-1aba16068753",
  "name": "Studio PC",
  "platform": "linux",
  "port": 8787,
  "capabilities": ["files", "health"]
}
```

Le champ `magic` doit valoir exactement `DEVICEHUB1`, sinon le datagramme est ignoré. L'adresse
source du paquet devient l'hôte du futur appairage ; une balise ne donne **aucun** droit.

## 2. Authentification

Toutes les routes sauf `info`, `health`, `pair/request` et `pair/confirm` exigent :

```
Authorization: Bearer <token>
```

Le jeton est une valeur opaque de 256 bits remise une seule fois. Le récepteur ne conserve qu'un
digest SHA-256 du jeton et compare en temps constant. Un jeton invalide ou absent donne `401`.

**Durée de vie et révocation (politique locale, sans changement de protocole).** Le protocole v1
ne transporte aucune métadonnée de jeton ; la politique est appliquée aux deux bouts :

- un jeton expire **30 jours** après l'appairage ; un jeton expiré donne `401 token_expired` ;
- appairer de nouveau le même `clientId` révoque le jeton précédent avant d'en délivrer un
  nouveau (rotation) : un client n'a qu'un jeton utilisable à la fois ;
- le récepteur propose une révocation locale globale (Android : Réglages du serveur compagnon ;
  agent Node : `--revoke-all` ou suppression de l'état) ;
- l'application arrête de présenter un jeton une heure avant son expiration, pour ré-appairer
  avant d'être refusée.

Ces règles ne changent ni le format ni les routes : un client v1 ancien continue d'interagir
normalement, il est simplement refusé à l'expiration.

## 3. Routes

| Méthode | Chemin | Auth | Rôle |
| --- | --- | --- | --- |
| GET | `/dh/v1/info` | non | Identité et capacités |
| GET | `/dh/v1/health` | non | Disponibilité et compteurs |
| POST | `/dh/v1/pair/request` | non | Demande d'appairage, crée un PIN |
| POST | `/dh/v1/pair/confirm` | non | Vérifie le PIN, remet le jeton |
| POST | `/dh/v1/remote` | oui | Touche de télécommande |
| PUT | `/dh/v1/files?name=<nom>` | oui | Réception d'un fichier |

### 3.1 GET /dh/v1/info

```json
{
  "id": "2d51e222-...",
  "name": "Studio PC",
  "platform": "linux",
  "protocol": 1,
  "capabilities": ["files", "health"],
  "model": "Linux",
  "firmware": "6.8.0"
}
```

`platform` ∈ `android`, `android_tv`, `windows`, `linux`, `playstation` (insensible à la casse).
`capabilities` ∈ `remote`, `files`, `health`. Une capacité absente signifie « non prise en charge »,
jamais « à déduire ». Si `protocol` ≠ 1, le client refuse l'appareil.

### 3.2 GET /dh/v1/health

```json
{ "status": "ok", "deviceId": "2d51e222-...", "uptimeSeconds": 128, "filesReceived": 3 }
```

### 3.3 POST /dh/v1/pair/request

Requête :

```json
{ "clientId": "a1b2…", "clientName": "Pixel de Camille" }
```

Réponse `200` :

```json
{ "pairingId": "70b28e6f-…", "pinLength": 6, "expiresInSeconds": 120 }
```

`pairingId` est opaque (16 octets hex côté Android, UUID côté agent de référence). Le PIN à 6
chiffres est affiché **sur l'appareil cible** (interface Android ou terminal de l'agent) et n'est
jamais renvoyé par l'API. Durée de vie : 120 s.

### 3.4 POST /dh/v1/pair/confirm

```json
{ "pairingId": "70b28e6f-…", "pin": "418203", "clientId": "a1b2…", "clientName": "Pixel de Camille" }
```

Réponse `200` :

```json
{ "deviceId": "2d51e222-...", "token": "hex-ou-base64url", "capabilities": ["files", "health"] }
```

Erreurs : `400 bad_request`, `401 bad_pin` (5 tentatives maximum), `409 pairing_expired`,
`409 too_many_attempts`. Après 5 échecs la demande est détruite ; il faut en créer une nouvelle.

### 3.5 POST /dh/v1/remote

```json
{ "key": "up" }
```

`key` ∈ `up`, `down`, `left`, `right`, `select`, `back`, `home`, `menu`, `play_pause`,
`volume_up`, `volume_down`, `mute`, `power`, `next`, `previous`.

Succès : `200` avec un corps `LinkAck`. Un agent qui n'implémente pas l'injection d'entrées doit
répondre **`501 remote_unavailable`** — jamais simuler la commande.

### 3.6 PUT /dh/v1/files?name=<nom>

Corps : octets bruts du fichier. En-têtes recommandés : `Content-Type` du fichier et
`Content-Length`. Réponse `201` :

```json
{ "ok": true, "fileName": "photo.jpg", "bytes": 248310 }
```

Règles imposées au récepteur :

- jeton obligatoire (`401`) ;
- taille ≤ **512 Mio** (`413`) ;
- nom nettoyé : composants de chemin supprimés, caractères de contrôle refusés, `.`/`..` refusés,
  120 caractères maximum (`400 bad_name`) ;
- corps plus court que `Content-Length` → `400 truncated`, fichier partiel supprimé.

## 4. Erreurs

```json
{ "error": "bad_pin", "message": "Code PIN incorrect." }
```

Codes utilisés : `bad_request`, `unauthorized`, `token_expired`, `bad_pin`, `pairing_expired`,
`too_many_attempts`, `not_found`, `method_not_allowed`, `bad_name`, `too_large`, `truncated`,
`files_unavailable`, `remote_unavailable`, `upload_failed`.

## 5. Cycle typique

```
App                                   Agent
 │ GET /info                            │
 │─────────────────────────────────────►│
 │◄──────────────── id, capabilities ───│
 │ POST /pair/request                   │
 │─────────────────────────────────────►│   affiche le PIN
 │◄──────── pairingId, pinLength ───────│
 │ [l'utilisateur lit le PIN à l'écran] │
 │ POST /pair/confirm                   │
 │─────────────────────────────────────►│   vérifie, stocke SHA-256(jeton)
 │◄──────────────── token ──────────────│
 │ PUT /files?name=…  (Bearer)          │
 │─────────────────────────────────────►│   écrit dans son dossier de réception
 │◄──────────────── 201 LinkAck ───────│
```

## 6. Compatibilité

Toute évolution incompatible doit incrémenter `protocol` et publier un nouveau préfixe de chemin
(`/dh/v2/…`). Les clients ignorent les champs JSON inconnus ; les agents doivent de même ignorer
les champs inconnus des requêtes.
