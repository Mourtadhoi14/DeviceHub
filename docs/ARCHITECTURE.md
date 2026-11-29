# Architecture

## 1. Principes

1. **Un appareil découvert n'est pas un appareil de confiance.** La découverte produit des
   *candidats* ; seuls l'appairage explicite avec PIN et le jeton remis par l'appareil créent une
   relation utilisable.
2. **Les capacités viennent de l'appareil**, jamais d'une déduction locale. Un Android TV détecté
   n'expose pas `remote` si le connecteur ne l'implémente pas.
3. **Le domaine est pur JVM.** Aucune dépendance Android dans `domain` : le moteur
   d'automatisation, la validation des plugins et les jetons sont testables sans émulateur.
4. **Les erreurs réseau sont typées** (`ConnectorError.Unreachable`, `Unauthorized`, `Rejected`,
   `Protocol`) et remontent jusqu'à l'UI sous forme de messages compréhensibles.

## 2. Modules Gradle

| Module | Contenu | Dépend de |
| --- | --- | --- |
| `:domain` | Modèles (`Device`, `Pairing`, `Automation`, `Plugin`), contrats de dépôts, SPI connecteurs, cas d'usage, `AutomationEngine`, `PairingTokens`, `LanDiscoverySource` | — (Kotlin/JVM) |
| `:core` | Thème Compose, composants, `DevIcons`, Room (5 entités + DAO), DataStore, `TokenVault`, `DeviceIdentity`, découverte NSD/UDP, `AndroidNetworkProbe`, DI | `:domain`, `:integrations:api` |
| `:data` | 9 implémentations de dépôts, registre de connecteurs, mappings Room, notifications, DI | `:core`, `:domain`, intégrations |
| `:integrations:api` | `LinkContract`, modèles JSON, `LinkHttpClient` (OkHttp), mapping capacités | `:domain` |
| `:integrations:desktop` | Connecteur DeviceHub Link complet (appairage, télécommande, fichiers, santé) | `:integrations:api` |
| `:integrations:androidtv` | Sonde TCP 6467 + santé, limitation explicite | `:domain` |
| `:integrations:playstation` | Découverte UDP 987, statut HTTP 997, lecture seule | `:domain` |
| `:features:*` | 6 modules d'écran : `dashboard`, `devices`, `remote`, `diagnostics`, `automations`, `settings` | `:core`, `:domain` |
| `:companion-server` | Agent Android : parseur HTTP, `AgentRouter` pur, serveur sockets, stockage, service de premier plan | `:core`, `:domain`, `:integrations:api` |
| `:app` | `Application`, `MainActivity`, `MainViewModel`, `DeviceHubApp` (NavHost + barre d'onglets), manifeste | tous les modules de feature + `:companion-server` |

Règle de dépendance : `app → features → domain`, `data → domain`, `core → domain`, et aucun
module de feature n'importe un autre module de feature.

## 3. Flux de découverte

```
NsdDiscoverySource ─┐
UdpBeaconSource ────┼─► DiscoveryRepositoryImpl ─► ConnectorRegistry ─► probe() ─► Device
PlayStationDiscovery┘         (fusion par id/hôte)      (par plateforme)     (Room)
```

1. Les sources émettent des `DiscoveredEndpoint` (nom, hôte, port, plateforme, `connectorId`).
2. `DiscoveryRepositoryImpl` fusionne les doublons (même identifiant d'appareil ou même hôte) et
   interroge le connecteur compétent.
3. Un `ConnectorProbe` réussi fournit l'identité réelle et les capacités ; l'appareil est persisté
   en `UNPAIRED`.
4. Un probe raté n'invente rien : l'appareil n'apparaît pas, ou reste avec sa dernière
   disponibilité connue.

La découverte est passive : aucun paquet n'est envoyé à un appareil tant que l'utilisateur n'a pas
lancé un scan ou un ajout manuel (exception : la sonde UDP PlayStation, déclenchée par un scan).

## 4. Appairage et jetons

- `PairingRepositoryImpl` demande un challenge au connecteur, attend la saisie du PIN côté UI,
  confirme, puis remet le jeton à `TokenVault` (AES-GCM, clé dans Android Keystore).
- En base, l'appareil passe `PAIRING → PAIRED` avec les capacités **retournées par l'appareil**.
- Côté récepteur (`AgentRouter`, `companion-agent`), seul `SHA-256(jeton)` est conservé, comparé en
  temps constant.
- Le désappairage supprime le jeton local et, côté agent Android, son digest.
- Les jetons sont à durée de vie limitée (30 jours) ; un ré-appairage du même client révoque le
  jeton précédent (rotation). La révocation locale (Android : Réglages du serveur compagnon ;
  agent Node : `--revoke-all`) efface tous les jetons. Aucun champ de protocole n'a changé.
- La télécommande (`POST /dh/v1/remote`) est implémentée par l'agent Node quand un injecteur
  système est disponible ; le serveur compagnon Android ne l'implémente pas et ne déclare pas
  `remote`.

## 5. Couche de présentation

Chaque feature suit MVVM : un `@HiltViewModel` expose un `StateFlow<UiState>` immuable construit
par `combine` de flux de dépôts ; l'écran Compose ne fait aucune I/O. Les actions sont des
méthodes du ViewModel qui appellent des cas d'usage. L'état transitoire (dialogues, saisie, URL à
ouvrir) vit dans le ViewModel, pas dans les objets de domaine.

`MainViewModel` (module `app`) pilote le cycle de vie global : démarrage de la découverte,
battement de disponibilité toutes les 120 s, purge de l'historique selon la rétention.

## 6. Automatisations

`AutomationEngine` est une fonction pure : `(règles, événement) → exécutions`. Les types sont
fermés (`DEVICE_ONLINE`, `DEVICE_OFFLINE`, `HEALTH_DEGRADED`, `NEW_DEVICE_DISCOVERED` →
`NOTIFY`, `WEBHOOK`, `MARK_FAVORITE`). L'exécution réelle (notification système, requête HTTP,
écriture Room) est faite par `AutomationRepositoryImpl` ; l'échec d'une règle n'interrompt pas les
autres et est journalisé.

## 7. Plugins

Un plugin est un **manifeste JSON déclaratif** (`id`, `name`, `version`, `author`, `actions`,
`device_match`). Actions supportées : `webhook` (POST JSON) et `open_url` (ouverture navigateur).
Aucun code n'est chargé ni exécuté : le risque d'exécution arbitraire est structurellement absent.
La validation vérifie l'identifiant, la version, les types d'action et les URL après substitution
des variables `{deviceId}`, `{host}`, `{platform}`, `{pluginId}`.

## 8. Serveur compagnon Android

`CompanionService` (foreground service, notification permanente) démarre un `AgentHttpServer` sur
un socket local. Le traitement des requêtes est délégué à `AgentRouter`, qui ne dépend pas
d'Android et est couvert par des tests JVM avec de vrais sockets. Le service expose l'état
(`STOPPED`, `STARTING`, `RUNNING`, `ERROR`) et relaie les demandes d'appairage à l'UI via
`CompanionServerState`.

## 9. Persistance

Room, base `devicehub.db`, 5 entités : appareils, événements, automatisations, exécutions,
plugins. Les flux `Flow<List<…>>` des DAO alimentent directement les ViewModels. DataStore
Preferences conserve les réglages (`AppSettings`). Aucun secret n'est écrit dans Room ni dans
DataStore.

## 10. Threading

Toutes les I/O passent par des dispatchers injectés (`@IoDispatcher`, `@DefaultDispatcher`,
`@ApplicationScope`). Les appels réseau sont `suspend` ou exposés en `Flow` ; le client OkHttp a
des timeouts courts (connexion 3 s) pour que la découverte reste réactive. Les gros transferts sont
streamés (`ProgressRequestBody` → `Flow<TransferState>`), jamais chargés en mémoire.

## 11. Tests

| Module | Type | Ce qui est vérifié |
| --- | --- | --- |
| `:domain` | JVM | Moteur d'automatisation (priorités, filtres, états), validation de modèles et de plugins, PIN/jetons (longueur, unicité, comparaison temps constant) |
| `:integrations:api` | JVM + MockWebServer | Info, santé, appairage complet, envoi de touche, upload avec progression, erreurs HTTP |
| `:integrations:playstation` | JVM | Parsing du statut XML de la console |
| `:companion-server` | JVM + sockets réels | Routage, PIN, jetons, refus 401, upload, noms dangereux, limites |

Les tests JVM s'exécutent en quelques secondes et ne nécessitent ni émulateur ni appareil. Quatre
smoke tests instrumentés (`app/src/androidTest`) couvrent la base Room sur appareil, le stockage
de jetons avec expiration/rotation/révocation, le démarrage du service compagnon avec sonde HTTP
et la navigation entre onglets ; ils nécessitent un appareil ou un émulateur API 36 et ne sont
pas exécutés dans la CI (voir `LIMITATIONS.md`).
