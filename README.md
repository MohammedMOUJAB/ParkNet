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
│   ├─ common/                    Config, Json, Log, constantes de protocole   [PARTAGÉ]
│   ├─ agent/                     ParkingAgent, ParkingLot                     [LOT A]
│   ├─ server/
│   │   ├─ CentralServer.java     Point d'entrée du serveur
│   │   ├─ model/                 Parking, ParkingInfo, Reservation,
│   │   │                         HistoryEntry, User (tous Serializable)       [PARTAGÉ]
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

## 5. Règles de concurrence (obligatoires)

1. Toute donnée partagée entre threads est protégée : méthodes `synchronized`, `ReentrantLock` ou collection concurrente.
2. Un drapeau lu par un autre thread est `volatile`.
3. **Jamais de verrou tenu pendant une opération réseau** (envoi TCP, attente d'ACK, appel RMI).
4. **Un verrou par parking**, pas de verrou global.
5. `lock()` est toujours suivi de `try { ... } finally { unlock(); }`.
6. `wait()` est toujours dans un `while`.
7. Chaque thread a un nom.

---

## 6. Règles de code

- Encodage **UTF-8** partout (fichiers, sockets, CSV). Fin de ligne **LF**.
- Logs via `Log.info(...)`. Pas de `System.out.println` dispersé.
- Pas de `catch` vide : on journalise l'erreur ou on la relance.
- Erreurs métier : `ServiceException` avec un message lisible par l'utilisateur.
- Dates : `java.time` uniquement.
- Chaque classe a une Javadoc de 2 à 3 lignes : son rôle et les threads qui l'utilisent. On commente le **pourquoi**, pas le **quoi**.
- Pas de code mort, pas de code commenté, pas de fichier généré dans git (`*.class`, `out/`, `node_modules/`, `.idea/`).

---

## 7. Lancement (provisoire)

```bash
scripts/1-compiler      # compile le backend dans out/
scripts/2-serveur       # démarre le serveur central
scripts/3-agents        # démarre les agents (parking01..04)
scripts/4-client-rmi    # démarre le client RMI de test
```
Ouvrir ensuite `http://localhost:8080`.
Commandes de la console d'un agent : `status`, `panne [secondes]`, `anomalie`, `remplir`, `vider`, `auto`, `quitter`.

---

## 8. Responsables

| Lot | Responsable | Périmètre |
|---|---|---|
| A | Ibrahim | Agent, simulation, UDP/TCP côté agent, panne, config agents |
| B | Artur | Serveur réseau, watchdog, réservations, historique/CSV, RMI, test de concurrence |
| C | Mohammed | Web, REST, authentification côté UI, filtres, alertes, admin |
