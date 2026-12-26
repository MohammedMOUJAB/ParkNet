# ParkNet

Surveillance et réservation de places de parking. Chaque parking est un **agent** Java qui simule ses capteurs. Un **serveur central** reçoit leur état et gère les réservations. On l'utilise par un **site web** (REST) ou par un **client Java** (RMI).

## Installation et lancement

**Prérequis** : JDK 17 ou plus (`java -version` et `javac -version` doivent répondre). Rien d'autre à installer : le site est fourni construit dans `frontend/dist`.

Depuis la racine du projet, sous Windows (mêmes noms en `.sh` sous Linux ou macOS) :

| Étape | Commande | Effet |
|---|---|---|
| 1 | `1-compiler.bat` | compile le backend dans `out/` |
| 2 | `2-serveur.bat` | démarre le serveur central |
| 3 | `3-agents.bat` | démarre les 4 agents, une fenêtre par agent (en `.sh` : arrière-plan, journaux dans `logs/`) |
| 4 | `4-client-rmi.bat` | démarre le client RMI ; l'option 8 lance le test de concurrence |

Ouvrir ensuite `http://localhost:8080`. S'il n'existe aucun compte, le serveur crée `admin` (rôle `ADMIN`) et `user` (rôle `USER`) ; leurs mots de passe par défaut sont dans `AuthService`.

**Console d'un agent** : `status`, `panne [secondes]`, `anomalie`, `remplir`, `vider`, `auto`, `quitter`. Le serveur s'arrête en fermant sa fenêtre.

**Modifier le site** : Node.js, puis `npm install` et `npm run build` dans `frontend/`.

**Test de concurrence en ligne de commande** (viser une place libre) : `java -cp out ma.parknet.client.TestConcurrenceReservations 127.0.0.1 1099 PARKING_01 <place> 50`

| Problème | Cause probable |
|---|---|
| `Address already in use` | un serveur tourne déjà, ou un port est pris : le changer dans `config/server.properties` (et dans `config/agents/` pour 9000 et 9001) |
| « Un agent avec l'identifiant … est déjà connecté » | l'agent est lancé deux fois |
| Parking `INACTIF` | l'agent est arrêté ou en panne simulée |

## Le cours dans ParkNet

Le projet applique les trois parties du cours : **threads et synchronisation**, **sockets**, **RMI**. Pour chaque notion, les tableaux disent à quoi elle sert ici et où la lire dans le code.

### Un exemple complet : une réservation

1. Un utilisateur demande la place 12. Un thread du serveur s'occupe de sa demande.
2. Ce thread **prend le verrou**, vérifie que la place est libre et que la voiture n'a pas déjà une réservation, inscrit la réservation, puis **rend le verrou**.
3. Il envoie l'ordre `SET_PLACE` à l'agent **par TCP**, puis s'endort avec `wait()`, 3 s au plus.
4. Chez l'agent, le thread `tcp-reader` reçoit l'ordre. Dans une méthode `synchronized`, il vérifie que la place est vraiment libre et la marque réservée. Il répond `ACK`.
5. Au serveur, le thread qui écoute cet agent reçoit la réponse et réveille le premier thread avec `notifyAll()`.
6. Si l'agent accepte, la réservation devient active. S'il refuse ou ne répond pas, la place est rendue et l'utilisateur reçoit une erreur.

**À retenir** : on prend le verrou pour vérifier et inscrire, on le rend, puis on attend l'agent. Garder le verrou pendant l'attente bloquerait toutes les réservations jusqu'à 3 s.

### Threads

| Notion | À quoi elle sert ici | Où |
|---|---|---|
| `Runnable` et `start()` | Un thread par tâche. Lire le réseau bloque : le thread qui attend un message ne peut rien faire d'autre. | [`ParkingAgent.spawn()`](backend/src/ma/parknet/agent/ParkingAgent.java) : 4 threads par agent |
| Un thread par client | Après `accept()`, chaque agent connecté a son propre thread. Un agent lent ne gêne pas les autres. | [`TcpServer.run()`](backend/src/ma/parknet/server/network/TcpServer.java) |
| `volatile` | Quand un thread met `running` à `false`, les autres le voient tout de suite et sortent de leur boucle. | [`AgentState`](backend/src/ma/parknet/agent/AgentState.java) |
| `interrupt()` et `join()` | Arrêt propre de l'agent : `interrupt()` réveille les threads endormis, `join()` attend qu'ils aient fini. | [`ParkingAgent.stop()`](backend/src/ma/parknet/agent/ParkingAgent.java) |
| `setDaemon(true)` | Ces threads n'empêchent pas le programme de se terminer. À appeler avant `start()`. | [`ParkingAgent.spawn()`](backend/src/ma/parknet/agent/ParkingAgent.java) |
| `ThreadGroup` et `setPriority()` | Les 4 threads de l'agent sont interrompus en un seul appel. La simulation a une priorité plus basse que le réseau. | [`ParkingAgent`](backend/src/ma/parknet/agent/ParkingAgent.java) |

### Synchronisation

| Notion | À quoi elle sert ici | Où |
|---|---|---|
| `ReentrantLock` | Deux personnes ne peuvent pas réserver la même place. `unlock()` est dans un `finally` : le verrou est rendu même en cas d'erreur. | [`ReservationService.reserve()`](backend/src/ma/parknet/server/service/ReservationService.java) |
| `synchronized` | Chez l'agent, une voiture simulée et une réservation ne peuvent pas prendre la même place. | [`ParkingLot.apply()`](backend/src/ma/parknet/agent/ParkingLot.java) |
| `wait()` et `notifyAll()` | Attendre la réponse de l'agent. `wait()` est dans un `while` : au réveil, le thread revérifie que la réponse est bien arrivée. | [`TcpServer`](backend/src/ma/parknet/server/network/TcpServer.java), `AgentHandler.request()` |
| Producteur / consommateur avec `Condition` | La simulation dépose des événements dans une file, `tcp-writer` les envoie. File vide : il dort avec `await()`, et `signalAll()` le réveille. | [`EventOutbox`](backend/src/ma/parknet/agent/EventOutbox.java) |
| Producteur / consommateur avec `wait()` | Les services déposent l'historique dans une file, un seul thread l'écrit sur le disque. Un disque lent ne bloque personne. | [`HistoryService`](backend/src/ma/parknet/server/service/HistoryService.java) |

### Sockets

| Notion | À quoi elle sert ici | Où |
|---|---|---|
| UDP | L'agent envoie l'état de ses places toutes les 2 s. Un paquet perdu n'est pas grave : le suivant le remplace. | [`UdpSenderThread`](backend/src/ma/parknet/agent/UdpSenderThread.java) vers [`UdpServer`](backend/src/ma/parknet/server/network/UdpServer.java) |
| TCP | Les ordres, les réponses et les événements. Aucun ne doit se perdre. | [`TcpReaderThread`](backend/src/ma/parknet/agent/TcpReaderThread.java) et [`TcpServer`](backend/src/ma/parknet/server/network/TcpServer.java) |
| Flux de texte | Une ligne = un message. `readLine()` attend une ligne ; `PrintWriter`, avec `autoFlush`, l'envoie tout de suite. | [`TcpLink`](backend/src/ma/parknet/agent/TcpLink.java) et [`TcpReaderThread`](backend/src/ma/parknet/agent/TcpReaderThread.java) |

### RMI

| Notion | À quoi elle sert ici | Où |
|---|---|---|
| Interface `Remote` | La liste des méthodes que le client peut appeler à distance. Chacune déclare `RemoteException`. | [`ParkNetRemote`](backend/src/ma/parknet/server/rmi/ParkNetRemote.java) |
| `UnicastRemoteObject` | L'objet qui reçoit les appels, côté serveur. | [`ParkNetRemoteImpl`](backend/src/ma/parknet/server/rmi/ParkNetRemoteImpl.java) |
| Registre | L'annuaire. Le serveur y inscrit l'objet sous le nom `ParkNet` (`Naming.rebind`). Le client le demande (`Naming.lookup`) et reçoit un stub. Ensuite, ses appels vont directement à l'objet, sans passer par le registre. | [`CentralServer`](backend/src/ma/parknet/server/CentralServer.java) et [`RmiTestClient`](backend/src/ma/parknet/client/RmiTestClient.java) |
| `Serializable` | Les objets renvoyés au client sont copiés à travers le réseau. | [`Reservation`](backend/src/ma/parknet/server/model/Reservation.java), [`ParkingInfo`](backend/src/ma/parknet/server/model/ParkingInfo.java), [`HistoryEntry`](backend/src/ma/parknet/server/model/HistoryEntry.java) |

### Vérifier que ça marche

Option 8 du client RMI : 50 threads demandent la même place au même moment. Résultat attendu : **1 réservation acceptée, 49 refusées**.

### Ce qui n'est pas dans le cours

Le site web (React), l'API REST et le format JSON. Le site passe par les mêmes services que le client RMI : les règles de réservation ne sont écrites qu'une fois.

---

> **La suite est la convention de l'équipe.** Tout le code doit la respecter. Pour changer une règle, ouvrir une issue et obtenir l'accord des 3 lots.
> Architecture et contrats détaillés : `docs/DOCUMENT_CADRAGE.md`.

---

## 1. Arborescence du dépôt

```
parknet/
├─ README.md
├─ .gitignore
├─ docs/
│   ├─ DOCUMENT_CADRAGE.md        Architecture et contrats
│   ├─ CHARTE_INTERFACE_B_C.md    Vocabulaire et formes entre serveur et web
│   └─ rapport/                   Rapport, guide, scénarios de tests, présentation, captures, diagrammes
├─ config/
│   ├─ server.properties
│   └─ agents/parking01..04.properties
├─ data/                          Fichiers générés à l'exécution (users, historique, CSV)
├─ backend/src/ma/parknet/
│   ├─ common/                    Config, Json, Log, Protocol (constantes)     [PARTAGÉ]
│   ├─ agent/                     ParkingAgent, ParkingLot, threads            [LOT A]
│   ├─ server/
│   │   ├─ CentralServer.java     Point d'entrée du serveur
│   │   ├─ model/                 Parking, ParkingInfo, Reservation,
│   │   │                         HistoryEntry, Alert, User, enums             [PARTAGÉ]
│   │   ├─ network/               UdpServer, TcpServer                         [LOT B]
│   │   ├─ service/               ParkingService, ReservationService, AuthService,
│   │   │                         HistoryService, NotificationService,
│   │   │                         SettingsService, AgentGateway                [LOT B]
│   │   ├─ rmi/                   ParkNetRemote, ParkNetRemoteImpl             [LOT B]
│   │   └─ api/                   RestController                               [LOT C]
│   └─ client/                    RmiTestClient, TestConcurrenceReservations   [LOT B]
├─ frontend/                      Interface web                                [LOT C]
└─ 1-compiler, 2-serveur, 3-agents, 4-client-rmi   Scripts de lancement, à la racine (.bat et .sh)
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
| `find…` | chercher ; dans un service, lève une `ServiceException` 404 si rien n'est trouvé |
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
| Date | ISO-8601 texte (UDP, fichiers) | `2026-05-12T14:03:22` |
| Date dans l'API REST et RMI | millisecondes depuis 1970 (`long`) | `1766246362000` |
| Clé `.properties` | minuscules, séparées par des points | `udp.interval.ms` |
| Identifiant de parking | `PARKING_` + 2 chiffres | `PARKING_01` |
| Fichier de config agent | `parkingNN.properties` | `parking01.properties` |
| Route REST | minuscules, pluriel, préfixe `/api` | `/api/parkings`, `/api/reservations/{id}/cancel` |
| Fichier CSV | minuscules et tirets | `history.csv`, `stats-occupation.csv` |

### États, statuts et types (à écrire **exactement** ainsi, partout)
- **État d'une place** (1 caractère) : `F` libre, `O` occupée, `R` réservée, `U` utilisée.
- **Statut d'un parking** : `EN_LIGNE`, `COMPLET`, `ALERTE_SEUIL`, `INACTIF`. Priorité d'affichage : `INACTIF` > `COMPLET` > `ALERTE_SEUIL` > `EN_LIGNE`.
- **Statut d'une réservation** : `ACTIVE` (créée, place `R`), `UTILISEE` (arrivée enregistrée par `checkIn`, place `U`), `LIBEREE` (place rendue), `ANNULEE`, `EXPIREE`. `EN_ATTENTE` n'existe que dans le serveur, pendant l'attente de l'ACK de l'agent : un client ne le reçoit jamais.
- **Rôle** : `ADMIN`, `USER`.
- **Type d'historique** (un type d'alerte en est un sous-ensemble) : `ENTREE`, `SORTIE`, `RESERVATION`, `ARRIVEE`, `ANNULATION`, `LIBERATION`, `EXPIRATION`, `ALERTE_SEUIL`, `ALERTE_SEUIL_LEVEE`, `SEUIL_MODIFIE`, `COMPLET`, `PLACES_DISPONIBLES`, `ANOMALIE`, `AGENT_INACTIF`, `AGENT_RECONNECTE`, `CONNEXION`.
  Correspondance avec les événements de l'agent : `ENTRY` → `ENTREE`, `EXIT` → `SORTIE`, `FULL` → `COMPLET`, `SPACE_AVAILABLE` → `PLACES_DISPONIBLES`, `ANOMALY` → `ANOMALIE`.
- **Alerte active** (champ `active` de `Alert`) : `COMPLET` jusqu'à `PLACES_DISPONIBLES`, `ALERTE_SEUIL` jusqu'à `ALERTE_SEUIL_LEVEE`, `AGENT_INACTIF` jusqu'à `AGENT_RECONNECTE`. `ANOMALIE` est ponctuelle : `active = false`.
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

Les ports, délais et seuils se règlent dans les fichiers `.properties` (lus par `Config` et `SettingsService`). Le code ne contient que leurs valeurs par défaut et quelques constantes internes nommées.
Spécification complète (champs, routes, interface RMI) : `docs/DOCUMENT_CADRAGE.md`, partie 4.

Codes HTTP que `RestController` déduit de `ServiceException.status` : `400` requête invalide (un nombre décimal là où il faut un entier compris), `401` non connecté, `403` rôle insuffisant, `404` introuvable, `405` méthode non autorisée, `409` conflit (place déjà prise, véhicule ayant déjà une réservation en cours), `413` corps trop gros, `503` agent injoignable ou sans réponse.
L'ACK d'un ordre `SET_PLACE` est attendu **3 s** (`agent.ack.timeout.ms`).

---

## 5. Composants partagés (noms figés)

> Liste des classes et interfaces qu'un autre lot appelle. **Le nom, le package et la signature ne changent pas** sans la procédure « Modifier un contrat » (partie 2).
> **Le code (Javadoc) fait foi** : si une signature change, on corrige cette section dans la même PR.
> **À la frontière entre le Lot B et le Lot C, la charte docs/CHARTE_INTERFACE_B_C.md prévaut** : vocabulaire figé, formes des objets, règles de merge. Les deux lots s'y engagent.

### 5.1 Qui utilise quoi

| Lot | Fournit aux autres | Utilise des autres |
|---|---|---|
| A (agent) | Le protocole UDP/TCP (partie 4), les commandes `CONTROL` acceptées, ses fichiers `.properties` | `common/` uniquement. Aucune classe de `server/` |
| B (serveur) | Les services de `server/service`, `ParkNetRemote`, `CentralServer` | `common/`, `model/`, le protocole du Lot A |
| C (web) | `RestController` et le front | Les services du Lot B (jamais les sockets), `model/`, `common/` |

Les Lots A et B ne partagent aucune classe métier : ils communiquent seulement par UDP/TCP. Ils avancent donc en parallèle.

### 5.2 `common/` (partagé)

| Classe | Contenu public |
|---|---|
| `Config` | `Config(String path)`, `str(key, def)`, `integer(key, def)`, `decimal(key, def)` |
| `Log` | `Log.info(String message)` |
| `Json` | JSON écrit par l'équipe, sans bibliothèque : `Json.obj(Object... clésValeurs)`, `Json.stringify(objet)`, `Json.parseObject(String)`, `Json.getString(map, clé)`, `Json.getInt(map, clé, défaut)` |
| `Protocol` | Constantes. États : `STATE_FREE`, `STATE_OCCUPIED`, `STATE_RESERVED`, `STATE_IN_USE`. Types TCP : `TYPE_REGISTER`, `TYPE_REGISTERED`, `TYPE_REJECTED`, `TYPE_EVENT`, `TYPE_SET_PLACE`, `TYPE_ACK`, `TYPE_CONTROL`. Actions : `ACTION_RESERVE`, `ACTION_CHECK_IN`, `ACTION_FREE`. Événements : `EVENT_ENTRY`, `EVENT_EXIT`, `EVENT_FULL`, `EVENT_SPACE_AVAILABLE`, `EVENT_ANOMALY`. Pilotage : `CONTROL_OUTAGE`, `CONTROL_ANOMALY`, `CONTROL_FILL`, `CONTROL_EMPTY`, `CONTROL_AUTO` |

Personne n'écrit une chaîne comme `"SET_PLACE"` ou un caractère comme `'F'` en dur : on utilise `Protocol`.

### 5.3 `server/model/` (partagé)

Ces classes sont `Serializable` : elles peuvent être envoyées par RMI. `Parking` n'est pas dans le tableau : il garde l'état d'un parking à l'intérieur du serveur, n'en sort jamais et n'est pas `Serializable`.

| Classe | Champs |
|---|---|
| `ParkingInfo` | `parkingId`, `name`, `city`, `address`, `totalPlaces`, `occupiedPlaces`, `availablePlaces`, `reservedPlaces`, `occupancyRate` (0 à 100), `status` (`ParkingStatus`), `threshold`, `lastSeen` (ms), `places` (chaîne `F/O/R/U`) |
| `Reservation` | `id`, `parkingId`, `place`, `username`, `plate`, `status` (`ReservationStatus`), `createdAt`, `expiresAt` |
| `HistoryEntry` | `time`, `type` (`HistoryType`), `parkingId`, `username`, `message` |
| `Alert` | `time`, `type` (`HistoryType`), `parkingId`, `message`, `active` (règle de la partie 3) |
| `User` | `username`, `role` (`Role`). Le hash du mot de passe ne sort jamais du serveur |
| Enums | `Role`, `ParkingStatus`, `ReservationStatus`, `HistoryType` : quatre fichiers de premier niveau dans `server/model/`, pas d'enum imbriqué dans `User` ou `Reservation`. Valeurs exactement celles de la partie 3 |
| `ServiceException` | `extends Exception`, `int status` (codes de la partie 4) + message lisible. Située dans `server/service`, propriétaire Lot B |

### 5.4 Lot A : `agent/`

| Classe | Contenu public |
|---|---|
| `ParkingAgent` | `main(String[] args)`, avec `args[0]` = chemin du `.properties`. Threads nommés `simulation`, `udp-sender`, `tcp-reader`, `tcp-writer` |
| `ParkingLot` | Ressource partagée, toutes les méthodes `synchronized` : `snapshot()`, `count(char state)`, `total()`, `occupyRandom()`, `freeRandom()`, `apply(String action, int place)` (renvoie `null` si OK, sinon le message d'erreur), `sync(Map<Integer, Character>)`, `pollFullTransition()`, `ParkingLot.countIn(snapshot, state)` (statique) |

Internes au Lot A, que personne d'autre n'appelle : `AgentState`, `EventOutbox`, `TcpLink`, `AgentCommands`, `AgentConsole`, `SimulationThread`, `UdpSenderThread`, `TcpReaderThread`, `TcpWriterThread`.

Ce que les autres lots peuvent compter dessus :
- **Commandes `CONTROL` acceptées** : `OUTAGE` (avec `seconds`), `ANOMALY`, `FILL`, `EMPTY`, `AUTO`.
- **Console de l'agent** : `status`, `panne [secondes]`, `anomalie`, `remplir`, `vider`, `auto`, `quitter`.
- **Reconnexion** : l'agent se reconnecte seul après une coupure et renvoie `REGISTER`.

### 5.5 Lot B : `server/`

| Classe | Package | Méthodes publiques |
|---|---|---|
| `CentralServer` | `server` | `main(String[] args)`, avec `args[0]` = `server.properties`. Démarre UDP, TCP, watchdog, RMI et `RestController`. Aucun serveur WebSocket : le front fait du polling toutes les 2 s |
| `AuthService` | `service` | `AuthService(Config, SettingsService)`, `login(username, password)` renvoie le token, `logout(token)`, `requireUser(token)` (401), `requireAdmin(token)` (403), `createUser(username, password, role)`, `deleteUser(username)` (coupe ses sessions et annule ses réservations actives), `setUserRole(username, role)`, `listUsers()` |
| `ParkingService` | `service` | `listParkings()`, `searchParkings(query, city, onlyAvailable)`, `getParking(parkingId)`, `getGlobalOccupancyRate()`, `getGlobalThreshold()`, `setGlobalThreshold(value, adminUsername)`, `getParkingThreshold(parkingId)`, `setParkingThreshold(parkingId, valueOrNull, adminUsername)`. Contient le thread `watchdog` |
| `ReservationService` | `service` | `reserve(parkingId, place, username, plate)`, `cancel(reservationId, username, isAdmin)`, `checkIn(...)`, `release(...)`, `listReservations(username, isAdmin)`, `cancelAllOf(username)`. Mêmes noms en REST et en RMI. Une seule réservation en cours par véhicule, tous parkings confondus (`409` sinon). Statuts : `ReservationStatus` (partie 3) |
| `HistoryService` | `service` | `addEntry(HistoryType type, parkingId, username, message)`, `listEntries(HistoryType typeOrNull, parkingIdOrNull, limit)`, `exportCsv()` renvoie le texte CSV |
| `NotificationService` | `service` | `publishAlert(HistoryType type, parkingId, message)`, `listAlerts()` renvoie `List<Alert>` (champ `active` compris) |
| `SettingsService` | `service` | `get(key)`, `listSettings()`, `setSetting(key, value, adminUsername)` : réglages modifiables par l'administrateur, enregistrés dans `data/settings.properties` |
| `AgentGateway` | `service` | Interface implémentée par `TcpServer` : `sendPlaceOrder(parkingId, action, place)` (attend l'ACK, 3 s max), `sendControl(parkingId, action, seconds)` |
| `ParkNetRemote` | `rmi` | Interface RMI. Liste des méthodes : `DOCUMENT_CADRAGE.md` partie 4.7 |
| `RmiTestClient` | `client` | `main(String[] args)` : démo RMI en console |
| `TestConcurrenceReservations` | `client` | `main(String[] args)` : hôte, port RMI, `parkingId`, place, nombre de threads. Affiche les réservations acceptées et refusées |

Internes au Lot B, que personne d'autre n'appelle : `UdpServer`, `TcpServer` (et sa classe interne `AgentHandler`), `WatchdogThread` (classe interne de `ParkingService`), `ParkNetRemoteImpl`.

### 5.6 Lot C : `api/` et `frontend/`

| Composant | Contenu |
|---|---|
| `RestController` | `RestController(Config, AuthService, ParkingService, ReservationService, HistoryService, NotificationService, AgentGateway, SettingsService)`, `start()`, `stop()`. Le 7e paramètre sert à la seule route `POST /api/parkings/{id}/control`. Le Lot B l'appelle dans `CentralServer`. Aucune règle métier dedans : il traduit HTTP vers un appel de service, et `ServiceException.status` vers le code HTTP |
| Pages du front | `login`, `dashboard`, `parking-detail`, `reservations`, `alerts`, `admin` (un fichier par page dans `frontend/src/pages/`, noms en minuscules avec tirets). Deux fichiers qui ne diffèrent que par la casse sont interdits : Windows n'en garde qu'un et `git pull` échoue |
| Fichier d'appels API | `frontend/src/api.ts` : **tous** les appels au serveur y passent. Une fonction par route de la partie 4.8, nommée comme la méthode de service (`listParkings`, `reserve`, `cancel`…) |

---

## 6. Règles de concurrence (obligatoires)

1. Toute donnée partagée entre threads est protégée : méthodes `synchronized`, `ReentrantLock` ou collection concurrente.
2. Un drapeau lu par un autre thread est `volatile`.
3. **Jamais de verrou sur les données pendant une opération réseau** (envoi d'un ordre, attente d'ACK, appel RMI). Sinon, un agent lent bloquerait tout le monde.
   **Une seule exception : `send()`**, dans `TcpServer` et `TcpLink`. Cette méthode garde un verrou le temps d'écrire une ligne TCP. Sans lui, deux threads qui écrivent en même temps sur la même connexion mélangeraient leurs messages. Ce verrou est propre à chaque connexion : il ne bloque pas les autres agents.
4. **Un verrou par parking** pour l'état des places (`Parking`, `ParkingLot`). Exception : `ReservationService` a un seul verrou pour ses listes, car il ne protège que des accès mémoire très courts.
5. `lock()` est toujours suivi de `try { ... } finally { unlock(); }`.
6. `wait()` est toujours dans un `while`.
7. Chaque thread a un nom.

---

## 7. Règles de code

- Encodage **UTF-8** partout (fichiers, sockets, CSV). Fin de ligne **LF**.
- Logs via `Log.info(...)`. Pas de `System.out.println` dispersé.
- Pas de `catch` vide : on journalise l'erreur ou on la relance. Seule exception : la fermeture d'une socket, avec une variable nommée `ignored`.
- Erreurs métier : `ServiceException` avec un message lisible par l'utilisateur.
- Dates : `java.time` uniquement.
- Chaque classe a une Javadoc de 2 à 3 lignes : son rôle et les threads qui l'utilisent. On commente le **pourquoi**, pas le **quoi**.
- Pas de code mort, pas de code commenté, pas de fichier généré dans git (`*.class`, `out/`, `node_modules/`, `.idea/`).

---

## 8. Responsables

| Lot | Responsable | Périmètre |
|---|---|---|
| A | Ibrahim | Agent, simulation, UDP/TCP côté agent, panne, config agents |
| B | Jean-Arthur | Serveur réseau, watchdog, réservations, historique/CSV, RMI, test de concurrence |
| C | Mohammed | Web, REST, authentification côté UI, filtres, alertes, admin |
