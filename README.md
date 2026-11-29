# DeviceHub

**Hub local, privé et modulaire pour gérer les appareils de votre réseau.**

DeviceHub découvre les machines et consoles de votre réseau local, vous laisse décider de ce que
vous appairez, puis fournit télécommande, transfert de fichiers, diagnostic et automatisations —
sans cloud, sans compte, sans télémétrie.

> DeviceHub ne simule rien. Chaque fonction affichée correspond à du code réellement exécuté sur
> l'appareil cible, et tout ce qui n'est pas implémenté est annoncé dans l'interface et dans
> [`docs/LIMITATIONS.md`](docs/LIMITATIONS.md).

---

## Aperçu fonctionnel

| Écran | Ce qui fonctionne réellement |
| --- | --- |
| **Accueil** | Nombre d'appareils, appareils en ligne, favoris, activité récente, raccourcis réseau/réglages. |
| **Appareils** | Découverte mDNS (`_devicehub._tcp`, `_androidtvremote2._tcp`), balises UDP, scan PlayStation, ajout manuel, recherche, filtres par plateforme, favoris, renommage, catégories, appairage PIN. |
| **Détail appareil** | Identité, plateforme, capacités accordées par l'appareil, latence, journal d'événements local, appairage/désappairage, envoi de fichiers (Storage Access Framework), accès à la télécommande. |
| **Télécommande** | Pavé directionnel, OK, retour, accueil, menu, volume, lecture/pause, power — uniquement vers les agents **DeviceHub Link** appairés. |
| **Réseau** | Interfaces locales, adresse IP, sous-réseau, test de port, scan de sous-réseau avec progression, disponibilité des appareils connus. |
| **Règles** | Automatisations réelles : déclencheur (appareil en ligne/hors ligne, santé dégradée, nouvel appareil) et action (notification, webhook HTTP, marquer favori), historique d'exécution. |
| **Réglages** | Thème, découverte, rétention d'historique, nom de l'appareil, serveur compagnon (port, démarrage/arrêt, appairages en attente), plugins déclaratifs, stockage reçu, permissions. |

## Architecture en un coup d'œil

```
app ──────────────► features/* ──► domain ◄── data ◄── core
 │                                    ▲          │
 └──► companion-server ───────────────┘          ├── integrations/api (DeviceHub Link)
                                                 ├── integrations/desktop
                                                 ├── integrations/androidtv
                                                 └── integrations/playstation
```

- **domain** : modèles, contrats de dépôts, SPI connecteurs, cas d'usage, moteur d'automatisation,
  jetons d'appairage. Kotlin/JVM pur, sans Android.
- **core** : design system Compose (thème sombre/clair, bleu électrique + cyan, police Inter,
  icônes Lucide), Room, DataStore, Keystore, découverte NSD/UDP, sondes réseau.
- **data** : implémentations des dépôts, registre de connecteurs, notifications.
- **integrations** : protocole **DeviceHub Link v1** et connecteurs Android TV / PlayStation.
- **companion-server** : l'appareil Android devient lui-même un agent DeviceHub Link
  (service de premier plan), avec routeur HTTP testable indépendamment d'Android.
- **features** : un module par écran (ViewModel + Compose, Hilt).

Détails : [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## Construire

Prérequis : JDK 17+ (testé avec 21), Android SDK avec **platform 36** et build-tools 36.

```bash
export ANDROID_HOME=/chemin/vers/android-sdk   # ou renseignez local.properties (sdk.dir=...)
./gradlew :app:assembleDebug
```

L'APK est produit dans `app/build/outputs/apk/debug/app-debug.apk`.

Tests JVM (rapides, sans émulateur) :

```bash
./gradlew :domain:test :integrations:api:test :integrations:playstation:test :companion-server:test
```

Tests instrumentés de fumée (nécessitent un appareil ou un émulateur API 36, non exécutés dans la
CI) :

```bash
./gradlew :app:assembleDebugAndroidTest
# puis, sur un appareil/émulateur connecté :
./gradlew :app:connectedDebugAndroidTest
```

> **Broches de version assumées** : AGP 8.13.2 / Gradle 8.14.3 / Kotlin 2.2.21 / Hilt 2.57.2.
> Les versions AndroidX publiées après octobre 2025 (core 1.19, lifecycle 2.11, navigation 2.10,
> hilt-navigation-compose 1.4) exigent AGP 9.1 et `compileSdk 37` ; elles sont donc volontairement
> maintenues à core 1.17 / lifecycle 2.9.4 / navigation 2.9.8 / hilt-navigation 1.2.0.
> Hilt 2.59+ exige également AGP 9 : d'où Hilt 2.57.2.

## Agent compagnon (Windows / Linux / macOS)

Le dossier [`companion-agent/`](companion-agent/) contient un agent de référence Node.js
(≥ 18, zéro dépendance) qui rend une machine découvrable et appairable :

```bash
node companion-agent/agent.mjs --name "Studio PC"
# → code PIN affiché dans le terminal, fichiers reçus dans ~/DeviceHub
```

Test de bout en bout du protocole (info, PIN, jeton, upload, refus) :

```bash
./companion-agent/smoke-test.sh
```

## Sécurité et vie privée

- Aucune connexion sortante : tout reste sur le réseau local.
- Un appareil découvert n'est **jamais** considéré comme autorisé : l'appairage exige un PIN
  affiché sur l'appareil cible, puis un jeton porteur de 256 bits.
- L'émetteur chiffre les jetons avec Android Keystore (AES-GCM) ; le récepteur ne stocke qu'un
  digest SHA-256. Les jetons expirent au bout de 30 jours et sont révocables localement.
- HTTP en clair sur le LAN en v1 : à traiter comme une limite de sécurité assumée, détaillée dans
  [`docs/SECURITY.md`](docs/SECURITY.md) et [`docs/LIMITATIONS.md`](docs/LIMITATIONS.md).

## Documentation

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — modules, flux, décisions.
- [`docs/PROTOCOL.md`](docs/PROTOCOL.md) — spécification DeviceHub Link v1.
- [`docs/SECURITY.md`](docs/SECURITY.md) — modèle de menace et garanties.
- [`docs/LIMITATIONS.md`](docs/LIMITATIONS.md) — ce qui n'est **pas** implémenté, sans détour.
- [`CONTRIBUTING.md`](CONTRIBUTING.md) — construire, tester, proposer une évolution.

## Licence

Apache License 2.0 — voir [`LICENSE`](LICENSE).
