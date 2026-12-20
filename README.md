# ParkNet – README provisoire (conventions d'équipe)

> Fichier temporaire. Il sera remplacé par le vrai guide d'installation (livrable 9) à la fin du projet.
> Tout le code doit respecter ce fichier. Pour changer une règle, ouvrez une issue et obtenez l'accord des 3 lots.
> Détails et justifications : `DOCUMENT_CADRAGE_PROVISOIRE.md`.

---

## 1. Arborescence du dépôt

```
parknet/
├─ README.md
├─ .gitignore
├─ docs/
│   ├─ DOCUMENT_CADRAGE.md        Architecture et contrats
│   ├─ decisions.md               Journal des décisions
│   └─ rapport/                   Rapport UML et captures des tests
├─ config/
│   ├─ server.properties
│   └─ agents/parking01..04.properties
├─ data/                          Fichiers générés à l'exécution (users, historique, CSV)
├─ backend/src/ma/parknet/
│   ├─ common/                    Config, Json, Log, Protocol (constantes)     [PARTAGÉ]
│   ├─ agent/                     ParkingAgent, ParkingLot                     [LOT A]
│   ├─ server/
│   │   ├─ CentralServer.java     Point d'entrée du serveur
│   │   ├─ model/                 Parking, ParkingInfo, Reservation,
│   │   │                         HistoryEntry, Alert, User, enums (Serializable) [PARTAGÉ]
│   │   ├─ network/               UdpServer, TcpServer, AgentHandler           [LOT B]
│   │   ├─ service/               ParkingService, ReservationService, AuthService,
│   │   │                         HistoryService, NotificationService, Watchdog [LOT B]
│   │   ├─ rmi/                   ParkNetRemote, ParkNetRemoteImpl             [LOT B]
│   │   └─ api/                   RestController                               [LOT C]
│   └─ client/                    RmiTestClient, TestConcurrenceReservations   [LOT B]
├─ frontend/                      Interface web                                [LOT C]
└─ scripts/                       1-compiler, 2-serveur, 3-agents, 4-client-rmi (.bat et .sh)
```

**Propriétaire exclusif** : seul le responsable du lot modifie son dossier. Pour demander un changement chez un autre, ouvrez une issue ou commentez sa PR.
**`[PARTAGÉ]`** : toute modification passe par une PR validée par les 3 lots.

---

## 2. Workflow Git

### Règles
1. **Interdit de pousser directement sur `main`.** `main` doit toujours compiler.
2. Chacun travaille sur **sa branche**, créée depuis `main` à jour.
3. Quand une étape est terminée, on ouvre une **Pull Request** vers `main`.
4. Une PR est **relue et lancée par une autre personne** avant le merge. Le relecteur est d'un autre lot.
5. Petites PR, fréquentes (au moins une par jour de travail). Une branche vieille de plus de 2 jours pose des problèmes d'intégration.
6. Jamais de `git push --force` sur `main`.

### Commandes
```bash
git checkout main
git pull origin main
git checkout -b lot-a/udp-sender          # nouvelle branche

# ... on code, on teste ...
git add <fichiers>
git commit -m "feat(agent): envoi UDP périodique"

git pull --rebase origin main             # récupère le travail des autres avant de pousser
git push -u origin lot-a/udp-sender
# puis ouvrir la Pull Request sur GitHub
```

### Nom des branches
`lot-a/<sujet>`, `lot-b/<sujet>`, `lot-c/<sujet>`, `fix/<sujet>`, `docs/<sujet>`
Le sujet est en minuscules, mots séparés par des tirets : `lot-b/watchdog`, `lot-c/page-login`.

### Messages de commit
Format : `type(portée): message court à l'impératif`

| Type | Usage |
|---|---|
| `feat` | nouvelle fonctionnalité |
| `fix` | correction de bug |
| `refactor` | réécriture sans changement de comportement |
| `docs` | documentation, README, rapport |
| `test` | tests |
| `chore` | scripts, config, nettoyage |

Portées : `agent`, `server`, `rmi`, `api`, `web`, `common`, `config`. Exemple : `fix(server): ACK perdu après reconnexion`.

### Contenu d'une Pull Request
- **Titre** : comme un message de commit.
- **Description** : ce qui change, comment le tester (commande à lancer), ce qui reste à faire.
- **Avant de demander la relecture** : le projet compile, j'ai lancé le code, aucun fichier inutile (`.class`, `out/`, `.idea/`).
- **Le relecteur** lance le code, lit le diff, commente. On merge quand il approuve.

### Modifier un contrat (messages réseau, interface RMI, routes REST, modèles)
1. Ouvrir une issue `contrat: <sujet>` qui décrit le changement.
2. Attendre l'accord des lots concernés.
3. Une seule PR modifie le code **et** `docs/DOCUMENT_CADRAGE.md`.

---

## 3. Conventions de nommage

### Général
- **Code (classes, méthodes, variables, commentaires de code court) en anglais.** Logs, messages utilisateur, rapport et commentaires explicatifs en **français**.
- Pas d'abréviations obscures (`reservation`, pas `rsv`). Pas d'accents dans les identifiants.
- Un fichier = une classe publique, du même nom que le fichier.

### Java
| Élément | Convention | Exemple |
|---|---|---|
| Package | minuscules, sans underscore | `ma.parknet.server.service` |
| Classe, interface, enum | `PascalCase` | `ReservationService`, `ParkNetRemote` |
| Méthode | `camelCase`, commence par un **verbe** | `reservePlace`, `findParkingById` |
| Variable, paramètre, champ | `camelCase`, nom explicite | `availablePlaces`, `lastSeen` |
| Constante | `UPPER_SNAKE_CASE` | `MAX_RETRY`, `STATE_FREE` |
| Booléen | préfixe `is`, `has`, `can` | `isOnline`, `hasFreePlace` |
| Thread | nom court en minuscules, passé au constructeur | `new Thread(r, "udp-sender")` |
| Classe Runnable | suffixe `Thread` ou `Handler` selon le rôle | `AgentHandler`, `WatchdogThread` |
| Exception métier | suffixe `Exception` | `ServiceException` |
| Test | préfixe `Test` | `TestConcurrenceReservations` |

### Verbes de méthodes (même sens partout)
| Verbe | Sens |
|---|---|
| `get…` | lire une valeur déjà en mémoire, sans effet de bord |
| `find…` | chercher, peut renvoyer `null` ou `Optional` |
| `list…` | renvoyer une liste |
| `create…`, `add…` | ajouter |
| `update…`, `set…` | modifier |
| `remove…`, `delete…` | supprimer |
| `reserve…`, `cancel…`, `release…`, `checkIn…` | opérations de réservation (mêmes noms en service, RMI et REST) |
| `send…`, `receive…` | opérations réseau |
| `handle…` | traiter un message reçu |
| `is…`, `has…` | renvoie un booléen |

### Messages réseau, JSON et configuration
| Élément | Convention | Exemple |
|---|---|---|
| Clé JSON | `camelCase` | `parkingId`, `availablePlaces` |
| Valeur de `type` (TCP) | `UPPER_SNAKE_CASE` | `REGISTER`, `SET_PLACE` |
| Date | ISO-8601 texte | `2026-05-12T14:03:22` |
| Clé `.properties` | minuscules, séparées par des points | `udp.interval.ms` |
| Identifiant de parking | `PARKING_` + 2 chiffres | `PARKING_01` |
| Fichier de config agent | `parkingNN.properties` | `parking01.properties` |
| Route REST | minuscules, pluriel, préfixe `/api` | `/api/parkings`, `/api/reservations/{id}/cancel` |
| Fichier CSV | minuscules et tirets | `history.csv`, `stats-occupation.csv` |

### États, statuts et types (à écrire **exactement** ainsi, partout)
- **État d'une place** (1 caractère) : `F` libre, `O` occupée, `R` réservée, `U` utilisée.
- **Statut d'un parking** : `EN_LIGNE`, `COMPLET`, `ALERTE_SEUIL`, `INACTIF`. Priorité d'affichage : `INACTIF` > `COMPLET` > `ALERTE_SEUIL` > `EN_LIGNE`.
- **Statut d'une réservation** : `ACTIVE`, `ANNULEE`, `LIBEREE`.
- **Rôle** : `ADMIN`, `USER`.
- **Type d'historique** : `ENTREE`, `SORTIE`, `RESERVATION`, `ANNULATION`, `LIBERATION`, `ALERTE_SEUIL`, `COMPLET`, `ANOMALIE`, `AGENT_INACTIF`, `AGENT_RECONNECTE`, `CONNEXION`.
- **Événement agent** (`event`) : `ENTRY`, `EXIT`, `FULL`, `SPACE_AVAILABLE`, `ANOMALY`.
- **Action `SET_PLACE`** : `RESERVE`, `CHECK_IN`, `FREE`.

---

## 4. Contrats de communication (résumé)

| Canal | Port | Format |
|---|---|---|
| UDP agent → serveur | `9000` | 1 datagramme JSON : `parkingId, totalPlaces, occupiedPlaces, availablePlaces, reservedPlaces, timestamp, session, seq, places` |
| TCP agent ↔ serveur | `9001` | 1 ligne JSON par message : `REGISTER`, `REGISTERED`, `REJECTED`, `EVENT`, `SET_PLACE`, `ACK`, `CONTROL` |
| REST (web) | `8080` | JSON, en-tête `Authorization: Bearer <token>`, erreurs `{ "error": "..." }` |
| RMI | `1099` (objet `1100`) | Interface `ParkNetRemote`, modèles `Serializable` |

Aucun port, délai ou seuil n'est écrit dans le code : tout vient des fichiers `.properties` via `Config`.
Spécification complète (champs, routes, interface RMI) : `DOCUMENT_CADRAGE_PROVISOIRE.md`, §4.

---

## 5. Composants partagés (noms figés)

> Liste des classes et interfaces qu'un autre lot appelle. **Le nom, le package et la signature ne changent pas** sans la procédure « Modifier un contrat » (§2).
> Le propriétaire publie d'abord, dans sa première PR, un **squelette qui compile** (classes et méthodes vides) pour que les autres codent contre lui sans attendre.
> Les signatures ci-dessous sont des propositions à valider. Une fois mergées, **le code (Javadoc) fait foi** et on corrige cette section.

### 5.1 Qui utilise quoi

| Lot | Fournit aux autres | Utilise des autres |
|---|---|---|
| A (agent) | Le protocole UDP/TCP (§4), les commandes `CONTROL` acceptées, ses fichiers `.properties` | `common/` uniquement. Aucune classe de `server/` |
| B (serveur) | Les services de `server/service`, `ParkNetRemote`, `CentralServer` | `common/`, `model/`, le protocole du Lot A |
| C (web) | `RestController` et le front | Les services du Lot B (jamais les sockets), `model/`, `common/` |

Les Lots A et B ne partagent aucune classe métier : ils communiquent seulement par UDP/TCP. Ils avancent donc en parallèle.

### 5.2 `common/` (partagé)

| Classe | Contenu public |
|---|---|
| `Config` | `Config(String path)`, `str(key, def)`, `integer(key, def)`, `decimal(key, def)` |
| `Log` | `Log.info(String message)` |
| `Json` | **[À VOTER]** si on garde le JSON maison : `Json.obj(Object... clésValeurs)`, `Json.stringify(Map)`, `Json.parseObject(String)`. Sinon remplacé par Gson |
| `Protocol` | Constantes, à créer dans la première PR. États : `STATE_FREE`, `STATE_OCCUPIED`, `STATE_RESERVED`, `STATE_IN_USE`. Types TCP : `TYPE_REGISTER`, `TYPE_REGISTERED`, `TYPE_REJECTED`, `TYPE_EVENT`, `TYPE_SET_PLACE`, `TYPE_ACK`, `TYPE_CONTROL`. Actions : `ACTION_RESERVE`, `ACTION_CHECK_IN`, `ACTION_FREE`. Événements : `EVENT_ENTRY`, `EVENT_EXIT`, `EVENT_FULL`, `EVENT_SPACE_AVAILABLE`, `EVENT_ANOMALY` |

Personne n'écrit une chaîne comme `"SET_PLACE"` ou un caractère comme `'F'` en dur : on utilise `Protocol`.

### 5.3 `server/model/` (partagé, tout est `Serializable`)

| Classe | Champs |
|---|---|
| `ParkingInfo` (record) | `parkingId`, `name`, `city`, `address`, `totalPlaces`, `occupiedPlaces`, `availablePlaces`, `reservedPlaces`, `occupancyRate` (0 à 100), `status` (`ParkingStatus`), `threshold`, `lastSeen` (ms), `places` (chaîne `F/O/R/U`) |
| `Reservation` | `id`, `parkingId`, `place`, `username`, `plate`, `status` (`ReservationStatus`), `createdAt`, `expiresAt` |
| `HistoryEntry` (record) | `time`, `type` (`HistoryType`), `parkingId`, `username`, `message` |
| `Alert` (record) | `time`, `type`, `parkingId`, `message`, `active` |
| `User` | `username`, `role` (`Role`). Le hash du mot de passe ne sort jamais du serveur |
| Enums | `Role`, `ParkingStatus`, `ReservationStatus`, `HistoryType`. Valeurs exactement celles du §3 |
| `ServiceException` | `extends Exception`, `int status` (400, 401, 403, 404, 409) + message lisible. Située dans `server/service`, propriétaire Lot B |

### 5.4 Lot A : `agent/`

| Classe | Contenu public |
|---|---|
| `ParkingAgent` | `main(String[] args)`, avec `args[0]` = chemin du `.properties`. Threads nommés `simulation`, `udp-sender`, `tcp-reader`, `tcp-writer` |
| `ParkingLot` | Ressource partagée, toutes les méthodes `synchronized` : `snapshot()`, `count(char state)`, `total()`, `occupyRandom()`, `freeRandom()`, `apply(String action, int place)` (renvoie `null` si OK, sinon le message d'erreur), `sync(Map<Integer, Character>)` |

Ce que les autres lots peuvent compter dessus :
- **Commandes `CONTROL` acceptées** : `OUTAGE` (avec `seconds`), `ANOMALY`, `FILL`, `EMPTY`, `AUTO`.
- **Console de l'agent** : `status`, `panne [secondes]`, `anomalie`, `remplir`, `vider`, `auto`, `quitter`.
- **Reconnexion** : l'agent se reconnecte seul après une coupure et renvoie `REGISTER`.

### 5.5 Lot B : `server/`

| Classe | Package | Méthodes publiques |
|---|---|---|
| `CentralServer` | `server` | `main(String[] args)`, avec `args[0]` = `server.properties`. Démarre UDP, TCP, watchdog, RMI et `RestController` |
| `AuthService` | `service` | `login(username, password)` renvoie le token, `logout(token)`, `requireUser(token)` (401), `requireAdmin(token)` (403), `createUser(username, password, role)`, `deleteUser(username)`, `setUserRole(username, role)`, `listUsers()` |
| `ParkingService` | `service` | `listParkings()`, `searchParkings(query, city, onlyAvailable)`, `getParking(parkingId)`, `getGlobalOccupancyRate()`, `getGlobalThreshold()`, `setGlobalThreshold(value, adminUsername)` |
| `ReservationService` | `service` | `reserve(parkingId, place, username, plate)`, `cancel(reservationId, username, isAdmin)`, `checkIn(...)`, `release(...)`, `listReservations(username, isAdmin)`. Mêmes noms en REST et en RMI |
| `HistoryService` | `service` | `addEntry(type, parkingId, username, message)`, `listEntries(typeOrNull, parkingIdOrNull, limit)`, `exportCsv()` renvoie le texte CSV |
| `NotificationService` | `service` | `publishAlert(type, parkingId, message)`, `listAlerts()` |
| `AgentGateway` | `service` | Interface implémentée par `TcpServer` : `sendPlaceOrder(parkingId, action, place)` (attend l'ACK, 5 s max), `sendControl(parkingId, action, seconds)` |
| `ParkNetRemote` | `rmi` | Interface RMI. Liste des méthodes : `DOCUMENT_CADRAGE.md` §4.7 |
| `RmiTestClient` | `client` | `main(String[] args)` : démo RMI en console |
| `TestConcurrenceReservations` | `client` | `main(String[] args)` : nombre de threads, `parkingId`, `place`. Affiche `N succès, M refus` |

Internes au Lot B, que personne d'autre n'appelle : `UdpServer`, `TcpServer`, `AgentHandler`, `Watchdog`, `ParkNetRemoteImpl`.

### 5.6 Lot C : `api/` et `frontend/`

| Composant | Contenu |
|---|---|
| `RestController` | `RestController(Config, AuthService, ParkingService, ReservationService, HistoryService, NotificationService)`, `start()`, `stop()`. Le Lot B l'appelle dans `CentralServer`. Aucune règle métier dedans : il traduit HTTP vers un appel de service, et `ServiceException.status` vers le code HTTP |
| Pages du front | `login`, `dashboard`, `parking-detail`, `reservations`, `alerts`, `admin` (un fichier par page, noms en minuscules avec tirets) |
| Fichier d'appels API | `frontend/api.js` (ou `.ts`) : **tous** les appels au serveur y passent. Une fonction par route du §4.8, nommée comme la méthode de service (`listParkings`, `reserve`, `cancel`…) |

---
## 6. Règles de concurrence (obligatoires)

1. Toute donnée partagée entre threads est protégée : méthodes `synchronized`, `ReentrantLock` ou collection concurrente.
2. Un drapeau lu par un autre thread est `volatile`.
3. **Jamais de verrou tenu pendant une opération réseau** (envoi TCP, attente d'ACK, appel RMI).
4. **Un verrou par parking**, pas de verrou global.
5. `lock()` est toujours suivi de `try { ... } finally { unlock(); }`.
6. `wait()` est toujours dans un `while`.
7. Chaque thread a un nom.

---

## 7. Règles de code

- Encodage **UTF-8** partout (fichiers, sockets, CSV). Fin de ligne **LF**.
- Logs via `Log.info(...)`. Pas de `System.out.println` dispersé.
- Pas de `catch` vide : on journalise l'erreur ou on la relance.
- Erreurs métier : `ServiceException` avec un message lisible par l'utilisateur.
- Dates : `java.time` uniquement.
- Chaque classe a une Javadoc de 2 à 3 lignes : son rôle et les threads qui l'utilisent. On commente le **pourquoi**, pas le **quoi**.
- Pas de code mort, pas de code commenté, pas de fichier généré dans git (`*.class`, `out/`, `node_modules/`, `.idea/`).

---

## 8. Lancement (provisoire)

```bash
scripts/1-compiler      # compile le backend dans out/
scripts/2-serveur       # démarre le serveur central
scripts/3-agents        # démarre les agents (parking01..04)
scripts/4-client-rmi    # démarre le client RMI de test
```
Ouvrir ensuite `http://localhost:8080`.
Commandes de la console d'un agent : `status`, `panne [secondes]`, `anomalie`, `remplir`, `vider`, `auto`, `quitter`.

---

## 9. Responsables

| Lot | Responsable | Périmètre |
|---|---|---|
| A | Ibrahim | Agent, simulation, UDP/TCP côté agent, panne, config agents |
| B | Artur | Serveur réseau, watchdog, réservations, historique/CSV, RMI, test de concurrence |
| C | Mohammed | Web, REST, authentification côté UI, filtres, alertes, admin |
