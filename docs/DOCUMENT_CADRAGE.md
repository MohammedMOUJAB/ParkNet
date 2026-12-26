# ParkNet – Document de cadrage

> **But** : une seule référence commune pour l'architecture, les contrats entre lots et les conventions.
> **Règle d'or** : si le code et ce document divergent, on corrige l'un des deux **le jour même** et on le dit dans le groupe.
> **Statut** : aligné sur le code le 23/12/2026. Les choix retenus sont en partie 11.
> **Échéance** : livraison en moins de 2 semaines (voir partie 10).

---

## 1. Périmètre et choix de base

| Sujet | Choix | Justification |
|---|---|---|
| Option du cahier des charges | **Option 2** : interface Web + API REST + client Java RMI de test | Décision de l'équipe. Le client RMI reste obligatoire pour la démo. |
| Langage serveur et agents | **Java 17** (JDK installé sur les postes) | Même version partout. |
| Dépendances externes | **Aucune** pour le serveur et les agents (JDK seul). Seul le front a un build. | Tout reste explicable à l'oral. Pas de compilation Maven à déboguer. |
| Temps réel côté web | **Polling** `GET /api/...` toutes les 2 s. | Simple et robuste. L'énoncé ne propose WebSocket que comme extension. |
| Format des messages réseau | **JSON, un message par ligne** (TCP) ou par datagramme (UDP) | Conforme à l'énoncé (p. 2). |
| Langue | Code (classes, méthodes, variables) en **anglais**. Commentaires, logs, rapport en **français**. | Évite le mélange. |

---

## 2. Architecture globale

```
 AGENTS (1 JVM par parking)                SERVEUR CENTRAL (1 JVM)                        CLIENTS
┌──────────────────────────┐            ┌──────────────────────────────────┐
│ ParkingAgent             │            │  UdpServer   (thread)            │
│  ├ simulation (thread)   │            │  TcpServer   (thread accept)     │
│  ├ udp-sender (thread)   │──UDP 9000─►│    └ AgentHandler x N (1 thread  │
│  ├ tcp-reader (thread)   │◄─TCP 9001─►│        par agent connecté)       │
│  ├ tcp-writer (thread)   │            │  Watchdog    (thread, toutes 1 s)│
│  └ console (main)        │            │            │                     │
│ ParkingLot (ressource    │            │            ▼                     │
│  partagée, synchronized) │            │  CŒUR MÉTIER (package service)   │        ┌─ Web (navigateur)
└──────────────────────────┘            │   ParkingService  ReservationSvc │◄─HTTP──┤   REST :8080
                                        │   AuthService     HistoryService │  JSON  │
                                        │   NotificationService            │        └─ Client RMI de test
                                        │            ▲          ▲          │◄─RMI───    (Java) :1099
                                        │ RestController  ParkNetRemoteImpl│
                                        └──────────────────────────────────┘
```

**Principe central** : REST et RMI sont deux **façades minces** au-dessus des **mêmes** classes de service.
Elles ne contiennent aucune règle métier (réservation, rôles, seuils). Chaque règle existe une seule fois, dans `server.service`, et se teste une seule fois.

### Flux principaux

1. **Enregistrement d'un agent** : l'agent ouvre une connexion TCP, envoie `REGISTER`, reçoit `REGISTERED` (avec un `session` et ses réservations en cours), puis démarre l'envoi UDP.
2. **Mise à jour périodique** : l'agent envoie un datagramme UDP toutes les `udp.interval.ms`. Le serveur met à jour l'état et `lastSeen`.
3. **Événement critique** : l'agent envoie un `EVENT` par TCP (complet, anomalie, etc.). Le serveur l'enregistre dans l'historique et déclenche l'alerte.
4. **Réservation** : le client appelle REST ou RMI. Le serveur verrouille, vérifie la place, envoie `SET_PLACE` à l'agent par TCP et attend l'`ACK` (voir partie 6).
5. **Agent inactif** : le watchdog compare `now - lastSeen` à `agent.timeout.seconds`. Il passe le parking en `INACTIF` et écrit l'historique et l'alerte.

---

## 3. Structure du dépôt

```
parknet/
├─ README.md                      Installation et lancement (livrable 9)
├─ docs/
│   ├─ DOCUMENT_CADRAGE.md        (ce document)
│   ├─ CHARTE_INTERFACE_B_C.md    vocabulaire et formes entre serveur et web
│   └─ rapport/                   Rapport, guide, scénarios de tests, présentation, captures, diagrammes
├─ config/
│   ├─ server.properties
│   └─ agents/parking01..04.properties
├─ data/                          Fichiers générés (users, historique). Ignorés par git sauf users.tsv
├─ backend/src/ma/parknet/
│   ├─ common/                    Config, Json, Log, constantes de protocole   (partagé, protégé)
│   ├─ agent/                     ParkingAgent, ParkingLot                     (Lot A)
│   ├─ server/
│   │   ├─ CentralServer.java     point d'entrée
│   │   ├─ model/                 Parking, ParkingInfo, Reservation, HistoryEntry, Alert, User (Serializable, sauf Parking)
│   │   ├─ network/               UdpServer, TcpServer                         (Lot B)
│   │   ├─ service/               ParkingService, ReservationService, AuthService,
│   │   │                         HistoryService, NotificationService, SettingsService,
│   │   │                         AgentGateway
│   │   ├─ rmi/                   ParkNetRemote, ParkNetRemoteImpl
│   │   └─ api/                   RestController                               (Lot C)
│   └─ client/                    RmiTestClient + TestConcurrenceReservations
├─ frontend/                      Interface web (Lot C)
├─ 1-compiler, 2-serveur, 3-agents, 4-client-rmi   Scripts de lancement, à la racine (.bat et .sh)
└─ .gitignore                     out/, node_modules/, data/*.csv, .idea/, *.class, *.log
```

---

## 4. Contrats entre les lots

### 4.1 Ports et fichiers de configuration

| Rôle | Port | Fichier |
|---|---|---|
| UDP (états) | `9000` | `server.properties` : `udp.port` |
| TCP (agents) | `9001` | `server.properties` : `tcp.port` |
| REST / web | `8080` | `server.properties` : `http.port` |
| RMI registry | `1099` | `server.properties` : `rmi.port` |
| RMI objet exporté | `1100` | `server.properties` : `rmi.object.port` |

Les ports, délais et seuils se règlent dans ces fichiers ; le code n'en contient que les valeurs par défaut.

Autres clés de `server.properties` : `data.dir`, `web.dir`, `rmi.hostname`, et les réglages que l'administrateur peut changer depuis le site (`alert.threshold`, `agent.timeout.seconds`, `reservation.expire.minutes`, `agent.ack.timeout.ms`… : liste et bornes en commentaire dans le fichier).
Clés `parkingXX.properties` : `parking.id`, `parking.name`, `parking.city`, `parking.address`, `parking.places`, `server.host`, `server.udp.port`, `server.tcp.port`, `udp.interval.ms`, `sim.interval.ms`, `sim.target`, `sim.anomaly.probability`.

### 4.2 États d'une place (un caractère)

| Code | Signification | Qui le décide |
|---|---|---|
| `F` | Libre | Agent |
| `O` | Occupée (véhicule détecté par le capteur) | Agent (simulation) |
| `R` | Réservée | Serveur (ordre `RESERVE`) |
| `U` | Utilisée (réservation honorée, `CHECK_IN`) | Serveur (ordre `CHECK_IN`) |

### 4.3 UDP : agent → serveur (un datagramme JSON)

```json
{ "parkingId": "PARKING_01", "totalPlaces": 100, "occupiedPlaces": 72,
  "availablePlaces": 25, "reservedPlaces": 3,
  "timestamp": "2026-05-12T14:03:22", "session": "<jeton>", "seq": 41,
  "places": "FFOOFFRO..." }
```
- Les 5 premiers champs viennent de l'énoncé. `session`, `seq` et `places` sont des ajouts du projet.
- Le serveur **ignore** un datagramme dont la `session` est inconnue. `seq` sert à détecter les pertes et les paquets déjà vus.

### 4.4 TCP : une ligne JSON par message

| Sens | `type` | Champs | Rôle |
|---|---|---|---|
| A → S | `REGISTER` | `parkingId, name, city, address, totalPlaces` | Premier message après connexion |
| S → A | `REGISTERED` | `session, reservations:[{place,state}]` | Accepté. L'agent resynchronise ses places réservées |
| S → A | `REJECTED` | `reason` | Refusé |
| A → S | `EVENT` | `event, message` | Événement critique |
| S → A | `SET_PLACE` | `reqId, action, place` | Ordre de réservation, de passage, de libération |
| A → S | `ACK` | `reqId, ok, reason` | Réponse à un `SET_PLACE` |
| S → A | `CONTROL` | `action, seconds` | Pilotage de démo : `OUTAGE`, `ANOMALY`, `FILL`, `EMPTY`, `AUTO` |

- `event` ∈ `ENTRY`, `EXIT`, `FULL`, `SPACE_AVAILABLE`, `ANOMALY`. Un autre événement est journalisé et ignoré.
- `action` de `SET_PLACE` ∈ `RESERVE`, `CHECK_IN`, `FREE`
- Un `SET_PLACE` sans `ACK` après un délai (**3 s**, `agent.ack.timeout.ms`) est considéré comme échoué.

### 4.5 Types d'historique (`HistoryEntry`)

`ENTREE`, `SORTIE`, `RESERVATION`, `ARRIVEE`, `ANNULATION`, `LIBERATION`, `EXPIRATION`, `ALERTE_SEUIL`, `ALERTE_SEUIL_LEVEE`, `SEUIL_MODIFIE`, `COMPLET`, `PLACES_DISPONIBLES`, `ANOMALIE`, `AGENT_INACTIF`, `AGENT_RECONNECTE`, `CONNEXION`.
Correspondance avec les événements de l'agent : `ENTRY` → `ENTREE`, `EXIT` → `SORTIE`, `FULL` → `COMPLET`, `SPACE_AVAILABLE` → `PLACES_DISPONIBLES`, `ANOMALY` → `ANOMALIE`.
Statuts d'une réservation : `ACTIVE`, `UTILISEE`, `LIBEREE`, `ANNULEE`, `EXPIREE` (`EN_ATTENTE` reste interne au serveur). Définitions complètes : README partie 3.
Cette liste est la même dans le code, le CSV, l'écran et le rapport.

### 4.6 Statuts d'un parking

`EN_LIGNE`, `COMPLET`, `ALERTE_SEUIL`, `INACTIF`. Un seul statut affiché, avec cette priorité : **`INACTIF` > `COMPLET` > `ALERTE_SEUIL` > `EN_LIGNE`**.

### 4.7 Interface RMI (contrat de référence : `ParkNetRemote`)

```java
String login(String user, String password);
List<ParkingInfo> listParkings(String token);
ParkingInfo getParking(String token, String parkingId);
Reservation reserve(String token, String parkingId, int place, String plate);
Reservation checkIn(String token, String reservationId);
Reservation release(String token, String reservationId);
Reservation cancel(String token, String reservationId);
List<Reservation> listReservations(String token);
List<HistoryEntry> history(String token, int limit);
```
Toutes les méthodes déclarent `throws RemoteException, ServiceException`. Tous les modèles qu'elles renvoient sont `Serializable`.
**Toute nouvelle méthode** (seuil, utilisateurs, export CSV, statistiques) est ajoutée ici **par PR**, avec accord du Lot B et du Lot C.

### 4.8 API REST

Format : JSON, en-tête `Authorization: Bearer <token>`, codes HTTP standard (200, 201, 400, 401, 403, 404, 405, **409** pour une place déjà prise ou un véhicule qui a déjà une réservation en cours, 413, 503 si l'agent est injoignable).

| Méthode | Route | Rôle requis | Corps / paramètres |
|---|---|---|---|
| POST | `/api/login` | aucun | `{username, password}` → `{token, username, role}` |
| POST | `/api/register` | aucun | `{username, password}` : crée un compte `USER` (le rôle demandé est ignoré) et renvoie la session |
| POST | `/api/logout` | USER | invalide le jeton |
| GET | `/api/parkings` | USER | `?q=&city=&available=true` |
| GET | `/api/parkings/{id}` | USER | détail + chaîne `places` |
| POST | `/api/reservations` | USER | `{parkingId, place, plate}` |
| GET | `/api/reservations` | USER | les siennes (ADMIN : toutes) |
| POST | `/api/reservations/{id}/cancel` | USER | |
| POST | `/api/reservations/{id}/checkin` | USER | |
| POST | `/api/reservations/{id}/release` | USER | |
| GET | `/api/alerts` | USER | alertes récentes, champ `active` (le front filtre) |
| GET | `/api/history` | ADMIN | `?limit=&type=&parkingId=` |
| GET | `/api/stats` | ADMIN | `{globalOccupancyRate, globalThreshold, parkings:[...]}` |
| GET | `/api/export/history.csv` | ADMIN | fichier CSV |
| GET | `/api/export/stats-occupation.csv` | ADMIN | fichier CSV |
| GET, PUT | `/api/parkings/{id}/threshold` | ADMIN | `{threshold}` : seuil propre au parking, `null` = seuil global |
| GET | `/api/settings` | ADMIN | liste des réglages (valeur, défaut, bornes) |
| PUT | `/api/settings/{clé}` | ADMIN | `{value}` |
| PUT | `/api/settings/threshold` | ADMIN | `{value}` : seuil global |
| GET | `/api/users` | ADMIN | liste des utilisateurs |
| POST | `/api/users` | ADMIN | `{username, password, role}` |
| PUT | `/api/users/{username}` | ADMIN | `{role}` |
| DELETE | `/api/users/{username}` | ADMIN | coupe ses sessions et annule ses réservations actives |
| POST | `/api/parkings/{id}/control` | ADMIN | `{action, seconds}` (démo) |

Un champ numérique doit être un entier : `1.5` est refusé (400).
Les erreurs ont toutes la forme `{ "error": "message lisible" }`.

---

## 5. Rôles et responsabilités

| Lot | Responsable | Périmètre | Packages (propriétaire exclusif) |
|---|---|---|---|
| **A** | Ibrahim | Agent, UDP/TCP côté agent, simulation, panne, `.properties` agents, scripts agents | `agent/`, `config/agents/` |
| **B** | Jean-Arthur | UDP/TCP côté serveur, watchdog, réservations concurrentes, historique/CSV, RMI, test de concurrence | `server/network`, `server/service`, `server/rmi`, `client/` |
| **C** | Mohammed | Web, REST (`RestController`), authentification côté UI, filtres, alertes, admin, captures | `frontend/`, `server/api/` |
| Tous | | `common/`, `server/model/`, ce document | modification **uniquement par PR validée par les 3** |

Chacun écrit sa partie du rapport (A : agent et threads, B : serveur, synchronisation et RMI, C : UI, cas d'utilisation et captures). Le rapport est relu par tous.

---

## 6. Règles de concurrence (communes à tous)

1. **Toute donnée partagée entre threads est protégée.** Soit une classe dont les méthodes sont `synchronized` (comme `ParkingLot`), soit un `ReentrantLock`, soit une collection concurrente (`ConcurrentHashMap`, `BlockingQueue`).
2. **Drapeaux d'arrêt ou d'état** lus par un autre thread : `volatile`.
3. **Jamais de `synchronized` ou de verrou sur les données pendant une opération réseau** (envoi d'un ordre, attente d'`ACK`, appel RMI). Un agent lent bloquerait tout le serveur. Une seule exception : `send()` garde un verrou propre à la connexion, le temps d'écrire une ligne TCP, pour que deux messages ne se mélangent pas (voir README partie 6).
4. **Un verrou par parking** pour l'état des places. Exception : un seul verrou pour les listes de `ReservationService` (voir README partie 6).
5. `lock()` est toujours suivi de `try { ... } finally { unlock(); }`.
6. `wait()` est toujours dans un `while`, jamais dans un `if`.
7. **Un thread = un nom** (`new Thread(runnable, "udp-sender")`) pour lire les logs.
8. **Réservation en 3 temps** (cœur du sujet) :
   1. Sous le verrou de `ReservationService` : la place et le véhicule sont-ils libres ? Si oui, inscrire la réservation dans `byPlace` (statut `EN_ATTENTE`).
   2. Hors verrou : envoyer `SET_PLACE RESERVE` à l'agent et attendre l'`ACK` (3 s max).
   3. Sous verrou : `ACK ok` → réservation `ACTIVE`, place `R`. Sinon ou timeout → la retirer de `byPlace`, renvoyer une erreur propre.
9. Test d'acceptation : **50 threads sur la même place → 1 succès, 49 refus** (voir partie 8).

---

## 7. Conventions de code

- **Packages** : `ma.parknet.<module>` (minuscules). **Classes** : `PascalCase`. **Méthodes et variables** : `camelCase`. **Constantes** : `UPPER_SNAKE_CASE`.
- **Fichiers de config** : clés en minuscules avec points (`udp.interval.ms`).
- **Erreurs métier** : `ServiceException` avec un message lisible par l'utilisateur. Pas de `catch` vide : on journalise, sauf à la fermeture d'une socket.
- **Logs** : via `Log.info(...)` uniquement. Pas de `System.out.println` dispersé (sauf la console de l'agent).
- **Encodage** : UTF-8 partout (fichiers, sockets, CSV).
- **Dates** : `java.time`. Format texte ISO-8601 (`2026-05-12T14:03:22`).
- **Commentaires** : chaque classe a une Javadoc de 2-3 lignes (rôle, threads concernés). On commente le **pourquoi**, pas le **quoi**.
- **Pas de nombres magiques** : un délai, un port ou un seuil vient de la configuration, ou d'une constante nommée.
- **Fin de ligne** : LF dans git, fixé par `.gitattributes` (`.bat` en CRLF).
- **Un fichier = une classe publique.** Une méthode tient sur un écran.

---

## 8. Plan de tests (les 4 scénarios obligatoires)

| # | Scénario | Preuve attendue | Responsable principal |
|---|---|---|---|
| 1 | 3 à 4 agents en parallèle | Tableau de bord mis à jour en direct, captures + logs | A + C |
| 2 | Concurrence : `TestConcurrenceReservations`, 50 threads, même place | Console : 1 acceptée, 49 refusées | B |
| 3 | Seuil / parking complet | Abaisser le seuil ou `remplir` : alerte à l'écran + ligne d'historique | A + B + C |
| 4 | Agent inactif | `panne 30` sur un agent : `INACTIF` après `agent.timeout.seconds`, retour `EN_LIGNE` à la reconnexion | A + B |

Les scripts de lancement (à la racine) permettent de rejouer chaque scénario en une commande. Les captures vont dans `docs/rapport/captures/`.

---

## 9. Méthode de collaboration

### Git
- Branche `main` = toujours compilable, **protégée** (pas de push direct).
- Branches : `lot-a/<sujet>`, `lot-b/<sujet>`, `lot-c/<sujet>`, `fix/<sujet>`, `docs/<sujet>`.
- **Commits** : `type(lot): message court`, par exemple `feat(agent): reconnexion TCP automatique`, `fix(server): ACK perdu`.
- **Pull request** : titre clair, 3 lignes de description, **1 relecteur minimum** (un autre lot). Le relecteur lance le code avant d'approuver.
- Petites PR, merge **au moins une fois par jour**. Une branche de plus de 2 jours devient un problème d'intégration.
- Avant de commencer : `git pull --rebase origin main`.
- Jamais de `git push --force` sur `main`.

### Changer un contrat (partie 4)
1. Ouvrir une issue `contrat: ...` qui décrit le changement et son impact sur A, B et C.
2. Obtenir l'accord des lots concernés (réponse sous 24 h).
3. Une seule PR modifie ce document **et** le code concerné.

### Rituels
- **Réunion de 15 min** à jours fixes. Chacun dit : ce que j'ai fini, ce que je fais, ce qui me bloque.
- **Intégration** à chaque réunion : lancer `main` avec 3 agents + serveur + web. Si ça casse, on corrige avant tout nouveau développement.
- **Revue croisée de 45 min** avant la fin : chaque membre explique à tour de rôle UDP, TCP multi-threads, `synchronized` / `ReentrantLock`, RMI, REST. C'est la condition de la soutenance (p. 5 du PDF).

### Définition de « terminé » pour une fonctionnalité
Elle compile sur `main`, elle respecte les contrats de la partie 4, elle est lancée et testée avec au moins un autre lot, elle est commentée, et la personne qui l'a écrite sait l'expliquer.

---

## 10. Planning prévu (2 semaines)

| Jours | Objectif | Livrable |
|---|---|---|
| **J1** | Réunion, votes, nettoyage du dépôt, ce document | Tag `v0-base-propre` |
| **J2** | Contrats figés (partie 4) en code : modèles, `ParkNetRemote`, constantes, `.properties`. Squelettes compilables | Tous les lots compilent |
| **J3-J5** | Chaque lot développe seul. **A** : agent complet. **B** : UDP/TCP + watchdog + réservations. **C** : écrans avec données fictives | PR quotidiennes |
| **J6** | **Première intégration** : 1 agent, 1 serveur, 1 écran | Scénario 1 partiel |
| **J7-J9** | Historique, CSV, RMI, authentification et rôles, filtres, alertes, admin | Fonctionnalités complètes |
| **J10** | **Intégration complète** + `TestConcurrenceReservations` | Scénarios 1 à 4 |
| **J11-J12** | Rapport UML (cas d'utilisation, classes, 3 séquences), captures, README, scripts | Livrables 7 à 11 |
| **J13** | Revue croisée, répétition de la démo, corrections | Support de présentation |
| **J14** | Marge de sécurité, **gel du code**, tag `v1.0` | Livrable final |

---

## 11. Choix retenus (en place dans le code)

| Point | Choix |
|---|---|
| D-001 : option de l'énoncé | Option 2 : Web + REST + RMI. Le client RMI de test couvre l'exigence RMI |
| Temps réel | polling toutes les 2 s, pas de WebSocket |
| JSON | classe `Json` de l'équipe, sans bibliothèque |
| Serveur HTTP | `com.sun.net.httpserver`, fourni avec le JDK |
| Délais | `ACK` 3 s, agent inactif après 10 s, réservation expirée après 15 min (réglables) |
| Verrou des réservations | un seul `ReentrantLock` pour toutes, jamais tenu pendant un envoi réseau |
| Véhicule | une seule réservation en cours, tous parkings confondus |
| Compte supprimé | ses réservations actives sont annulées ; une voiture déjà garée est libérée par un administrateur |
