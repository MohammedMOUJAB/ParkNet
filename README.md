# ParkNet : système de gestion intelligente de parkings

Plateforme distribuée : agents Java (parkings simulés) + serveur central Java + interface web React/TypeScript.

![Tableau de bord ParkNet](docs/shot-1-dashboard.png)

## 1. Architecture

```
 Agent PARKING_01 ─┐   UDP :9000  état des places (toutes les 2 s)
 Agent PARKING_02 ─┤ ───────────────────────────►  ┌─────────────────────────┐
 Agent PARKING_03 ─┤   TCP :9001  événements,      │     SERVEUR CENTRAL     │
 Agent PARKING_04 ─┘ ◄─────────────────────────►   │  services métier        │
                       ordres + accusés (ACK)      └───┬────────┬────────┬───┘
                                                  REST │     WS │    RMI │
                                                 :8080 │  :8081 │  :1099 │
                                                   ┌───▼────────▼──┐  ┌──▼──────────┐
                                                   │ Site ParkNet  │  │ Client Java │
                                                   │ React + TS    │  │ de test RMI │
                                                   └───────────────┘  └─────────────┘
```

## 2. Installation

Seul prérequis : **JDK 17 ou plus** (vérifier avec `java -version` et `javac -version`).
Aucune bibliothèque à télécharger, pas de Maven, pas de base de données.
L'interface web est déjà compilée dans `frontend/dist` : **Node.js n'est pas nécessaire pour lancer le projet.**

## 3. Lancement

| Étape | Windows (double-clic) | Linux / macOS |
|---|---|---|
| 1. Compiler (une fois) | `1-compiler.bat` | `bash 1-compiler.sh` |
| 2. Serveur central | `2-serveur.bat` | `bash 2-serveur.sh` |
| 3. Les 4 agents (autre fenêtre) | `3-agents.bat` | `bash 3-agents.sh` |
| 4. Ouvrir le site | http://localhost:8080 | http://localhost:8080 |
| 5. Client RMI (facultatif) | `4-client-rmi.bat` | `bash 4-client-rmi.sh` |

Comptes par défaut :

- Administrateur : `admin` / `admin123`
- Utilisateur : `user` / `user123`

### Lancer un agent seul (avec sa console)

```
java -cp out ma.parknet.agent.ParkingAgent config/agents/parking01.properties
```

Commandes de la console : `status`, `panne 30`, `anomalie`, `remplir`, `vider`, `auto`, `quitter`.

### Ajouter un parking

Copier `config/agents/parking01.properties` en `parking05.properties`, changer `parking.id`
(unique), le nom, la ville, le nombre de places, puis lancer l'agent avec ce fichier.

### Lancer sur plusieurs machines

- Dans le fichier de chaque agent : `server.host=<IP du serveur>`
- Dans `config/server.properties` : `rmi.hostname=<IP du serveur>`
- Autoriser les ports 8080, 8081, 9000 (UDP), 9001, 1099, 1100 dans le pare-feu.
- Client RMI distant : `java -cp out ma.parknet.client.RmiTestClient <IP du serveur>`

## 4. Utilisation du site

| Page | Utilisateur | Administrateur |
|---|:---:|:---:|
| Tableau de bord, recherche et filtres | oui | oui |
| Détail d'un parking, réservation d'une place | oui | oui |
| Mes réservations : arrivée, libération, annulation | oui | oui (toutes) |
| Notifications en temps réel | oui | oui |
| Historique + export CSV | | oui |
| Statistiques + export CSV | | oui |
| Seuils d'alerte, pilotage des agents, gestion des comptes | | oui |

## 5. Organisation du code

```
backend/src/ma/parknet/
├── common/              Json, Config, Log
├── agent/
│   ├── ParkingAgent     threads : simulation, envoi UDP, lecture TCP, écriture TCP
│   └── ParkingLot       places du parking (ressource partagée, synchronized)
├── server/
│   ├── CentralServer    point d'entrée
│   ├── model/           M de MVC : Parking, Reservation, User, HistoryEntry
│   ├── service/         logique métier : parkings, réservations, auth, historique, notifications
│   ├── network/         UdpServer, TcpServer
│   ├── api/             C de MVC : RestController + WebSocketServer
│   └── rmi/             ParkNetRemote (interface) + implémentation
└── client/RmiTestClient client Java de démonstration RMI
frontend/src/            V de MVC : pages React en TypeScript
config/                  configuration du serveur et des agents
```

## 6. Mécanismes à connaître pour la soutenance

**UDP.** Chaque agent envoie un datagramme JSON toutes les 2 s (champs de l'énoncé + `places`, `session`, `seq`).
UDP ne garantit ni l'ordre ni la livraison : le numéro `seq` permet d'ignorer un paquet en retard,
et `session` un paquet d'une ancienne connexion. Voir `Parking.update()`.

**TCP.** Une connexion persistante par agent, un message JSON par ligne :
`REGISTER`, `REGISTERED`, `EVENT`, `SET_PLACE`, `ACK`, `CONTROL`. Voir `TcpServer`.

**RMI.** `ParkNetRemote` expose les mêmes opérations que l'API REST ; les deux appellent les mêmes services.

**Double réservation.** Deux barrières, dans `ReservationService.reserve()` :
1. `ConcurrentHashMap.putIfAbsent()` est atomique : un seul thread obtient la clé `parking#place`.
2. L'agent confirme par `ACK`, après vérification dans une méthode `synchronized`, qu'aucune voiture n'a pris la place entre-temps.

**Agent inactif.** Un thread `watchdog` compare chaque seconde l'heure du dernier datagramme
à `agent.timeout.seconds`. L'agent se reconnecte seul, et le serveur lui renvoie ses réservations en cours.

**Threads.**

| Thread | Rôle |
|---|---|
| `udp-receiver` + pool de 4 | réception puis traitement des datagrammes |
| `tcp-acceptor` + 1 thread / agent | connexions des agents |
| `watchdog` | agents inactifs, seuils d'alerte, réservations expirées |
| `history-writer` | écriture disque de l'historique (producteur / consommateur) |
| `ws-acceptor`, `ws-broadcast` | notifications vers les navigateurs |
| pool HTTP (32) | requêtes REST |

## 7. API REST

Toutes les routes (sauf login et register) demandent l'en-tête `Authorization: Bearer <token>`.

| Méthode | Route | Description |
|---|---|---|
| POST | `/api/auth/login`, `/api/auth/register`, `/api/auth/logout` | authentification |
| GET | `/api/auth/me` | utilisateur courant |
| GET | `/api/parkings`, `/api/parkings/{id}` | état des parkings |
| GET, POST | `/api/reservations` | lister / créer (`parkingId`, `place`, `plate`) |
| POST | `/api/reservations/{id}/checkin` `/release` `/cancel` | arrivée / libération / annulation |
| GET | `/api/notifications` | notifications récentes |
| GET | `/api/admin/history` | historique (admin) |
| GET | `/api/admin/export/history`, `/api/admin/export/stats` | exports CSV (admin) |
| GET, POST | `/api/admin/settings`, `/api/admin/threshold` | seuils d'alerte (admin) |
| POST | `/api/admin/control` | `OUTAGE`, `ANOMALY`, `FILL`, `EMPTY`, `AUTO` (admin) |
| GET, POST, PUT, DELETE | `/api/admin/users[/{username}]` | gestion des comptes (admin) |

## 8. Modifier l'interface (Node.js 18+ requis, seulement dans ce cas)

```
cd frontend
npm install
npm run dev      # http://localhost:5173, serveur Java lancé à côté
npm run build    # régénère frontend/dist
```

## 9. Données et limites

- Comptes (mots de passe hachés PBKDF2) et historique : conservés dans le dossier `data/`.
- Réservations en cours et seuils modifiés depuis le site : en mémoire, remis à zéro au redémarrage du serveur.
- Projet pédagogique : HTTP sans TLS et comptes de démonstration, à ne pas exposer sur Internet tel quel.

## 10. Problèmes fréquents

- **`javac` n'est pas reconnu** : installer un JDK (par exemple https://adoptium.net) et l'ajouter au PATH.
- **`Address already in use`** : un serveur tourne déjà, ou changer le port dans `config/server.properties`.
- **« Aucun parking connu »** : les agents ne sont pas lancés (étape 3).
