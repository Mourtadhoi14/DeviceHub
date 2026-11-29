# Sécurité et confidentialité

## 1. Ce que DeviceHub garantit

- **Aucun cloud, aucun compte.** L'application n'ouvre aucune connexion vers Internet : tout se
  passe sur le réseau local. Aucune télémétrie, aucun identifiant publicitaire.
- **Confiance explicite.** Un appareil découvert reste `UNPAIRED` tant qu'une personne n'a pas
  saisi le PIN affiché sur l'appareil cible. Aucune acception automatique.
- **Capacités fournies par l'appareil.** L'app ne peut pas s'auto-attribuer une télécommande sur un
  appareil qui ne la propose pas.
- **Jetons protégés.** Le jeton d'appairage est stocké chiffré (AES-GCM, clé non exportable dans
  Android Keystore, via `TokenVault`). Côté récepteur, seul `SHA-256(jeton)` est conservé, comparé
  en temps constant.
- **Entrées validées.** Noms de fichiers nettoyés (pas de traversée de chemin, pas de caractères de
  contrôle), JSON limité à 64 Kio, uploads limités à 512 Mio, corps tronqué rejeté.
- **Plugins non exécutables.** Les plugins sont des manifestes JSON : ils déclarent des webhooks et
  des URL, ils ne peuvent pas embarquer de code.

## 2. Modèle de menace (LAN)

Hypothèse : le réseau local est *hostile* (Wi-Fi partagé, colocataires, appareils compromis).

| Menace | Réponse |
| --- | --- |
| Balise/mDNS usurpé pour faire apparaître un faux appareil | Sans appairage, l'appareil reste inutilisable. Le PIN doit être lu sur l'appareil réel, ce qui révèle l'usurpation (aucun PIN n'apparaît côté légitime). |
| Attaque par force brute du PIN | 6 chiffres, 5 tentatives, expiration à 120 s, demande détruite après échec. |
| Vol du jeton en mémoire ou dans un fichier | Chiffré dans Android Keystore ; côté agent, digest uniquement. |
| Rejeu d'un jeton volé | Accepté par conception (jeton porteur) : le vol du jeton équivaut à une compromission de l'appareil. Le jeton expire au bout de 30 jours et est révoqué par le ré-appairage du même client ; désappairer côté récepteur révoque l'accès immédiatement. |
| Traversée de chemin lors d'un upload | Nom réduit à son composant final, `.`/`..` refusés, écriture confinée au dossier de réception. |
| Épuisement de ressources (upload massif) | Limite de 512 Mio, streaming, fermeture du flux au-delà, pas de chargement complet en mémoire. |
| Écoute passive du trafic | **Non protégé en v1** (HTTP clair) — voir §4. |

## 3. Permissions Android

| Permission | Raison |
| --- | --- |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` | Sockets locaux, état du réseau. |
| `ACCESS_FINE_LOCATION` | Exigée par Android pour la découverte NSD/Wi-Fi sur les versions concernées. Aucune localisation n'est enregistrée. |
| `NEARBY_WIFI_DEVICES` (API 33+) | Découverte des appareils proches sans accès à la position. |
| `POST_NOTIFICATIONS` (API 33+) | Notifications d'automatisation et service compagnon. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Maintien du serveur compagnon. |
| `WAKE_LOCK` | Battement de disponibilité fiable. |

Aucune permission de stockage globale : les fichiers sont choisis via le Storage Access Framework
et les fichiers reçus restent dans le dossier privé de l'application.

## 4. Limite assumée : HTTP en clair

DeviceHub Link v1 circule en HTTP/1.1 sur le LAN. Conséquences :

- un observateur du réseau peut lire les métadonnées, les noms de fichiers et le contenu des
  transferts ;
- un attaquant actif peut intercepter un jeton au moment de l'appairage.

Atténuations actuelles : réseau local de confiance, PIN éphémère, jetons à durée de vie limitée
(30 jours) et révocables, aucune donnée sensible stockée en clair. Une v2 devra introduire TLS avec
épinglage de certificat ou une paire de clés par appareil ; ce n'est **pas** implémenté (voir
`LIMITATIONS.md`).

## 5. Serveur compagnon embarqué

- Désactivé par défaut ; démarrage manuel depuis les Réglages, notification permanente visible.
- Écoute sur toutes les interfaces, port configurable (8787 par défaut).
- N'accepte que les routes `/dh/v1/*` documentées ; toute autre route renvoie `404` JSON.
- `remote` répond `501` : l'app ne prétend pas injecter des entrées système.
- Les fichiers reçus vont dans le stockage privé de l'app ; les jetons sont des digests.

## 6. Signalement

Pour une vulnérabilité, n'ouvrez pas d'issue publique : décrivez le problème, la version et les
étapes de reproduction par un canal privé au mainteneur du dépôt. Un correctif et une note de
version seront publiés avant toute divulgation détaillée.
