# Limitations techniques

Ce document existe pour une raison simple : DeviceHub ne prétend pas faire ce qu'il ne fait pas.
Chaque point ci-dessous est **absent** de l'application, et l'interface l'indique lorsqu'il est
pertinent.

## 1. Télécommande

- **Aucun agent livré n'injecte d'entrées système.** Le protocole `POST /dh/v1/remote` et l'écran
  de télécommande sont complets côté client, et le connecteur DeviceHub Link ne déclare `remote`
  que si l'appareil l'annonce. L'agent Node de référence et le serveur compagnon Android répondent
  tous deux `501 remote_unavailable`, car simuler une touche serait mensonger. Une télécommande
  réellement fonctionnelle nécessite un agent qui implémente l'injection (xdotool/uinput côté
  Linux, SendInput côté Windows) : ce n'est pas fourni.
- **Android TV** : la télécommande n'est pas implémentée. Le protocole Google TV exige un
  appairage TLS avec certificats et des messages protobuf (Remote v2) ; DeviceHub se limite à la
  détection mDNS et à une sonde TCP réelle du port 6467. Le connecteur déclare uniquement
  `health`.
- **PlayStation 4** : aucune télécommande. Elle demande une authentification PSN, des identifiants
  utilisateur chiffrés et des trames DDP AES ; hors périmètre. DeviceHub fournit la découverte UDP
  réelle (port 987) et l'état HTTP (port 997), en lecture seule.
- **PlayStation 5** : non prise en charge spécifiquement. Le mapping de plateforme accepte `ps5`,
  mais la sonde de découverte est celle de la PS4 et aucune fonction PS5 n'est revendiquée.

## 2. Réseau et transport

- **HTTP en clair** : pas de TLS, pas de certificat, pas d'épinglage. Les jetons et les fichiers
  circulent en clair sur le LAN (voir `SECURITY.md`).
- **Pas de rotation de jeton** : un jeton reste valide jusqu'au désappairage. Aucune expiration
  automatique n'est appliquée.
- **Pas de découverte inter-sous-réseaux** : mDNS et diffusion UDP restent locaux. Un appareil sur
  un VLAN différent doit être ajouté manuellement par adresse.
- **Pas de mDNS sortant depuis Android** : l'app *écoute* mDNS mais n'enregistre pas son propre
  service. La découverte de l'agent Android par les autres instances passe par la balise UDP
  émise lorsque le serveur compagnon tourne, ou par ajout manuel.
- **Android TV / Google TV** : dépend de la visibilité mDNS de l'appareil ; certains televiseurs
  filtrent le multicast.
- **Scan de sous-réseau** : limité aux adresses IPv4 locales, avec un timeout court ; il ne
  remplace pas un scanner de ports complet et n'essaie qu'une liste restreinte de ports.

## 3. Transferts de fichiers

- **Sens unique** : l'app envoie vers un agent (`PUT /dh/v1/files`). Il n'existe pas de
  téléchargement depuis un agent vers l'app.
- **Pas de reprise** : une coupure recommence le fichier à zéro. Pas de checksum, pas de
  vérification d'intégrité au-delà de la taille.
- **Pas de dossiers ni de lots** : un fichier par requête, sélection via le Storage Access
  Framework ; les répertoires ne sont pas parcourus récursivement.
- **Côté récepteur Android**, les fichiers sont stockés dans le stockage privé de l'app et listés
  dans l'écran d'accueil ; aucun accès direct au système de fichiers partagé.
- **Limite de 512 Mio par fichier** ; le corps complet n'est jamais mis en mémoire côté client,
  mais l'agent Node écrit d'abord un fichier `.part`.

## 4. Appairage et identité

- **Pas de révocation à distance** : le désappairage est local. Si un jeton a fuité, il faut
  désappairer côté récepteur (Android : Réglages du serveur compagnon ; agent Node : supprimer
  `~/.devicehub/agent-state.json`).
- **Pas de comptes, pas de synchronisation** : chaque installation a sa propre identité ; aucune
  sauvegarde cloud, aucun partage d'appairage entre appareils.
- **PIN à 6 chiffres** : suffisant avec 5 tentatives et 120 s, mais ce n'est pas une
  authentification forte ; il protège contre l'opportunisme, pas contre un attaquant déterminé
  capable d'observer le réseau.

## 5. Automatisations

- Déclencheurs limités à quatre types : appareil en ligne, appareil hors ligne, santé dégradée,
  nouvel appareil découvert. Pas de déclencheur horaire, géographique, Wi-Fi ou manuel.
- Actions limitées à trois types : notification, webhook HTTP, marquer favori. Pas d'exécution de
  commande, pas de lancement d'application, pas de scénario multi-étapes.
- **Pas de moteur en arrière-plan garanti** : les événements sont évalués quand l'application
  tourne (au premier plan ou via son battement périodique). Aucun `WorkManager` n'est branché pour
  réveiller l'app ; un appareil en veille profonde peut retarder une règle.

## 6. Plugins

- **Déclaratifs uniquement** : webhook et ouverture d'URL. Pas de code, pas de script, pas de
  marketplace, pas de mise à jour automatique.
- Aucun bac à sable nécessaire par construction, mais aucune possibilité d'étendre réellement le
  protocole au-delà des actions fournies.
- Les plugins sont importés par collage de JSON ou depuis un fichier ; aucune signature, aucune
  vérification d'auteur.

## 7. Plateformes et qualité

- **Android uniquement** pour l'application ; pas d'iOS, pas de client web, pas de client desktop.
- **Aucun test instrumenté ni test UI** : les tests fournis sont JVM (domaine, protocole, routeur,
  parsing PlayStation). Les écrans Compose, la base Room sur appareil et le service de premier plan
  n'ont pas été exécutés sur un appareil physique dans cet environnement.
- **Non testé sur matériel réel** : Android TV, PS4 et les agents Windows/Linux n'ont pas été
  validés sur du matériel dans cet environnement ; seuls les protocoles et les parseurs sont
  testés.
- **Localisation** : interface en français uniquement, chaînes non externalisées dans toutes les
  features.
- **Accessibilité** : contrastes et tailles tactiles soignés, mais aucun audit TalkBack ni test
  d'accessibilité complet.
- **Versions figées** : AndroidX est volontairement maintenu à des versions compatibles avec AGP
  8.13.2 / `compileSdk 36` ; les versions plus récentes exigent AGP 9.1 et `compileSdk 37`.

## 8. Ce qui n'existe pas du tout

- Cloud, compte utilisateur, sauvegarde distante.
- Assistant vocal, widgets, Wear OS, Android Auto.
- Contrôle d'appareils hors DeviceHub Link (pas de SSH, pas d'ADB, pas d'API propriétaire).
- Chiffrement de bout en bout, VPN, relais hors LAN.
