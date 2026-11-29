# Agent compagnon de référence

Agent Node.js sans dépendance qui implémente **DeviceHub Link v1** côté machine (Windows, Linux,
macOS). Il rend la machine découvrable, appairable et capable de recevoir des fichiers depuis
l'application DeviceHub.

## Démarrage rapide

```bash
node agent.mjs --name "Studio PC"
```

Sortie typique :

```
DeviceHub companion agent « Studio PC » (linux)
  id       : 2d51e222-4ede-479c-be82-1aba16068753
  écoute   : http://0.0.0.0:8787
  fichiers : /home/camille/DeviceHub
  capacités: files, health
  état     : /home/camille/.devicehub/agent-state.json
```

L'agent diffuse une balise UDP sur le port 47894 : dans DeviceHub, un scan le fait apparaître.
Vous pouvez aussi l'ajouter par adresse (`http://<ip>:8787`).

## Appairage

1. Dans DeviceHub, ouvrez l'appareil et lancez l'appairage.
2. L'agent affiche un code PIN à 6 chiffres dans son terminal.
3. Saisissez ce code dans l'application.

Le jeton remis à l'application n'est jamais stocké par l'agent : seul son digest SHA-256 est
conservé dans `~/.devicehub/agent-state.json` (permissions `0600`), avec le client qui l'a obtenu
et sa date d'expiration.

**Durée de vie et révocation** (politique locale, sans changement de protocole) :

- un jeton expire **30 jours** après l'appairage ;
- appairer de nouveau le même client **révoque** son jeton précédent (rotation) ;
- `node agent.mjs --list-pairings` affiche les appairages actifs et leur échéance ;
- `node agent.mjs --revoke-all` révoque tous les jetons (agent arrêté, puis redémarré).

## Options

| Option | Effet |
| --- | --- |
| `--name "…"` | Nom affiché (mémorisé dans l'état). |
| `--port 8787` | Port HTTP d'écoute. |
| `--platform linux\|windows` | Plateforme annoncée. |
| `--files-dir <chemin>` | Dossier de réception (défaut `~/DeviceHub`). |
| `--no-files` | Désactive la réception de fichiers (capacité retirée). |
| `--no-beacon` | Désactive la balise UDP (découverte manuelle uniquement). |
| `--list-pairings` | Liste les appairages actifs puis quitte. |
| `--revoke-all` | Révoque tous les jetons puis quitte (agent arrêté). |

Variables d'environnement équivalentes : `DEVICEHUB_PORT`, `DEVICEHUB_PLATFORM`,
`DEVICEHUB_FILES=0`, `DEVICEHUB_BEACON=0`.

## Ce que l'agent fait et ne fait pas

| Fonction | État |
| --- | --- |
| Découverte UDP + `GET /dh/v1/info` | Réel |
| `GET /dh/v1/health` | Réel |
| Appairage PIN + jeton | Réel |
| Réception de fichiers authentifiée | Réel (≤ 512 Mio, noms nettoyés) |
| Télécommande (`POST /dh/v1/remote`) | **Implémentée** si un injecteur système est disponible : `xdotool`/`wtype` sous Linux, `SendInput` (PowerShell) sous Windows, `osascript` sous macOS. Sinon `remote` n'est pas annoncé et la route répond `501 remote_unavailable`. |

L'agent ne simule aucune commande. Pour une télécommande réelle, il faudrait injecter des entrées
système (`uinput`/`xdotool` sous Linux, `SendInput` sous Windows) : ce n'est volontairement pas
inclus, car cela demande des privilèges et une validation par plateforme.

## Sécurité

- Aucune connexion sortante, aucun cloud.
- HTTP en clair : utilisez un réseau de confiance (voir `../docs/SECURITY.md`).
- Pour révoquer tous les appairages : `node agent.mjs --revoke-all` (ou supprimez
  `~/.devicehub/agent-state.json`). Les jetons expirent de toute façon au bout de 30 jours.
- Les fichiers reçus sont écrits dans `--files-dir`, jamais en dehors (les composants de chemin
  sont supprimés).

## Vérification

```bash
./smoke-test.sh
```

Le script démarre l'agent sur un port de test, vérifie `info`, refuse un mauvais PIN, appaire,
refuse un upload sans jeton, envoie un fichier, compare son contenu, et vérifie le `501` de la
télécommande ainsi que le nettoyage des noms de fichiers. Il vérifie aussi la rotation (un
ré-appairage invalide l'ancien jeton) et la révocation en ligne de commande.
