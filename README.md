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



## 2. Lancement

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

## 3. Utilisation du site

| Page | Utilisateur | Administrateur |
|---|:---:|:---:|
| Tableau de bord, recherche et filtres | oui | oui |
| Détail d'un parking, réservation d'une place | oui | oui |
| Mes réservations : arrivée, libération, annulation | oui | oui (toutes) |
| Notifications en temps réel | oui | oui |
| Historique + export CSV | | oui |
| Statistiques + export CSV | | oui |
| Seuils d'alerte, pilotage des agents, gestion des comptes | | oui |

## 4. Organisation du code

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

