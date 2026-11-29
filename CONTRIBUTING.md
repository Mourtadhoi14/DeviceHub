# Contribuer à DeviceHub

Merci de vouloir améliorer DeviceHub. Ce projet privilégie les fonctionnalités **réellement
opérationnelles** et la clarté sur l'effet d'annonce.

## Avant de coder

1. Vérifiez que la fonctionnalité n'est pas déjà listée comme limitation assumée dans
   [`docs/LIMITATIONS.md`](docs/LIMITATIONS.md). Si vous implémentez quelque chose qui y figure,
   mettez la documentation à jour dans la même contribution.
2. Pour une évolution du protocole, lisez [`docs/PROTOCOL.md`](docs/PROTOCOL.md) : toute rupture de
   compatibilité exige une nouvelle version (`/dh/v2/…`, `protocol: 2`).
3. Pour une nouvelle plateforme, implémentez le SPI `DeviceConnector` dans un module
   `integrations/<plateforme>` et déclarez uniquement les capacités réellement disponibles.

## Environnement

- JDK 17 minimum (CI et développement testés avec 21).
- Android SDK : platform 36, build-tools 36.
- Node.js ≥ 18 pour l'agent de référence.

```bash
./gradlew :app:assembleDebug
./gradlew :domain:test :integrations:api:test :integrations:playstation:test :companion-server:test
./companion-agent/smoke-test.sh
```

## Règles de code

- Kotlin, 4 espaces, pas de wildcard imports, pas d'API expérimentale sans justification.
- `domain` ne dépend d'aucun module Android. Toute logique testable y va.
- Les ViewModels exposent un `StateFlow` immuable ; aucune I/O dans les composables.
- Les erreurs réseau sont typées (`ConnectorError`) et transformées en messages utilisateur ; pas
  d'exception silencieuse, pas de `catch` vide.
- Toute capacité affichée doit être prouvée par un test ou par un protocole documenté. Une
  fonctionnalité non implémentée renvoie une erreur explicite (`501`, message UI), jamais une
  simulation.
- Les secrets (jetons, PIN) ne sont jamais journalisés.

## Tests

- Ajoutez des tests JVM pour toute logique de domaine, de protocole ou de parsing.
- Les tests doivent être déterministes et rapides : pas de dépendance à un appareil, un réseau
  externe ou une horloge réelle non contrôlée.
- Pour le protocole, `mockwebserver` et les sockets locales sont privilégiés.

## Commits et pull requests

- Un commit = un changement cohérent, avec un message à l'impératif.
- Décrivez dans la PR : le problème, la solution, ce qui a été testé, et ce qui ne l'a pas été.
- Si un test échoue ou n'a pas pu être exécuté, dites-le explicitement.
- Pas de dépendance nouvelle sans nécessité démontrable ; préférez la bibliothèque standard ou une
  dépendance déjà présente.

## Licence

En contribuant, vous acceptez que votre contribution soit publiée sous Apache License 2.0.
