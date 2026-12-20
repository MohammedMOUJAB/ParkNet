# Charte d'interface Lot B (serveur) et Lot C (REST + web)

> Ce document est un engagement mutuel. Il fixe, à la frontière entre Artur (Lot B) et Mohammed (Lot C), les mots, les formes et les règles que **les deux** respectent.
> Il passe avant le code existant et avant les préférences de chacun. En cas de conflit avec le README, on corrige le README **et** cette charte dans la même PR.
> Le README (§3 et §5) donne le détail des classes. Cette charte donne les règles et le vocabulaire commun.

---

## 1. Principe : la langue dépend de la frontière

| Frontière | Langue | Exemples |
|---|---|---|
| Intérieur du code Java (classes, méthodes, variables) | anglais | `reservePlace`, `availablePlaces` |
| **B ↔ C et écrans** : toute valeur métier qui traverse la frontière (JSON, CSV, RMI, écran) | **français** | `ANNULEE`, `COMPLET`, `AGENT_INACTIF` |
| A ↔ B (protocole technique agent ↔ serveur) | anglais | `REGISTER`, `ENTRY`, `SET_PLACE` |

Règle d'or : **pour tout enum qui franchit la frontière B ↔ C, le nom de la constante Java est exactement la valeur JSON** (`ReservationStatus.ANNULEE` donne `"ANNULEE"`). Il n'y a **aucune table de traduction** à maintenir. Un `String.valueOf(enum)` suffit.

La traduction anglais → français pour les messages de l'agent se fait **une seule fois**, dans `ParkingService.onAgentEvent` (table du §2). Elle ne se refait jamais ailleurs.

---

## 2. Vocabulaire figé

Ces valeurs s'écrivent exactement ainsi dans le serveur, l'API REST, le front, le CSV et le rapport.

| Concept | Enum (fichier de premier niveau dans `server/model/`) | Valeurs |
|---|---|---|
| Rôle | `Role` | `ADMIN`, `USER` |
| Statut d'un parking | `ParkingStatus` | `EN_LIGNE`, `COMPLET`, `ALERTE_SEUIL`, `INACTIF`. Un seul statut est affiché, avec cette priorité : `INACTIF` > `COMPLET` > `ALERTE_SEUIL` > `EN_LIGNE` |
| Statut d'une réservation | `ReservationStatus` | `EN_ATTENTE` (interne, **jamais envoyé à un client**), `ACTIVE`, `UTILISEE`, `LIBEREE`, `ANNULEE`, `EXPIREE` |
| Type d'historique et d'alerte | `HistoryType` | `ENTREE`, `SORTIE`, `RESERVATION`, `ARRIVEE`, `ANNULATION`, `LIBERATION`, `EXPIRATION`, `ALERTE_SEUIL`, `ALERTE_SEUIL_LEVEE`, `SEUIL_MODIFIE`, `COMPLET`, `PLACES_DISPONIBLES`, `ANOMALIE`, `AGENT_INACTIF`, `AGENT_RECONNECTE`, `CONNEXION` |

### Correspondance avec le code actuel de B (à renommer)

| Aujourd'hui dans le code | Devient |
|---|---|
| `PENDING` | `EN_ATTENTE` |
| `IN_USE` | `UTILISEE` |
| `COMPLETED` | `LIBEREE` |
| `CANCELLED` | `ANNULEE` |
| `EXPIRED` | `EXPIREE` |
| type d'historique `CANCELLATION` | `ANNULATION` |
| type d'historique `CHECK_IN` | `ARRIVEE` |
| type d'historique `RELEASE` | `LIBERATION` |
| `SPACE_AVAILABLE` rangé en `ALERTE_SEUIL_LEVEE` | `PLACES_DISPONIBLES` |
| changement de seuil rangé en `ALERTE_SEUIL` | `SEUIL_MODIFIE` |
| événement agent inconnu rangé en `CONNEXION` | ignoré avec un `Log.info`, jamais mélangé à `CONNEXION` |

### Correspondance événement de l'agent → type d'historique

`ENTRY` → `ENTREE`, `EXIT` → `SORTIE`, `FULL` → `COMPLET`, `SPACE_AVAILABLE` → `PLACES_DISPONIBLES`, `ANOMALY` → `ANOMALIE`.

### Alerte active (champ `active`)

`COMPLET` est active jusqu'à `PLACES_DISPONIBLES`. `ALERTE_SEUIL` jusqu'à `ALERTE_SEUIL_LEVEE`. `AGENT_INACTIF` jusqu'à `AGENT_RECONNECTE`. `ANOMALIE` est ponctuelle (`active = false`). **[À VALIDER par B et C]**

---

## 3. Formes figées (ce que B fournit, ce que C lit)

| Objet | Champs, dans cet ordre | Remarques |
|---|---|---|
| `ParkingInfo` (record) | `parkingId`, `name`, `city`, `address`, `totalPlaces`, `occupiedPlaces`, `availablePlaces`, `reservedPlaces`, `occupancyRate` (0 à 100), `status` (`ParkingStatus`), `threshold`, `lastSeen` (ms), `places` (chaîne `F/O/R/U`) | `occupancyRate` jamais `NaN` ni infini |
| `Reservation` | `id`, `parkingId`, `place`, `username`, `plate`, `status` (`ReservationStatus`), `createdAt`, `expiresAt` | |
| `HistoryEntry` (record) | `time`, `type` (`HistoryType`), `parkingId`, `username`, `message` | |
| `Alert` (record) | `time`, `type` (`HistoryType`), `parkingId`, `message`, `active` | |
| `User` | `username`, `role` | `salt` et `hash` ne sortent **jamais** du serveur : `RestController` n'expose que `username` et `role` |

### Règles de forme

1. **Les services publics renvoient des objets du modèle**, jamais des `Map` ni des `String` qui cachent un type. `RestController` est le **seul** endroit qui transforme un objet en JSON (`toJson`). Les services ne fabriquent jamais de JSON.
2. **Toute date est un `long` : millisecondes depuis 1970.** Le texte ISO-8601 n'existe qu'entre l'agent et le serveur (UDP).
3. **Jamais de `null` dans le JSON pour un texte.** Quand une valeur ne s'applique pas (événement global sans parking, action du système sans utilisateur), B met `""`. C n'a pas à tester `null`.
4. **Un service lève `ServiceException(status, message)`** avec un message en français lisible par l'utilisateur, sans trace Java. `RestController` ne fait que traduire `status` en code HTTP.
5. **Une opération porte le même nom partout** : méthode de service, méthode RMI, fonction de `api.ts`. Exemples : `reserve`, `cancel`, `checkIn`, `release`, `listParkings`, `getParking`.
6. **Pas de chaîne magique.** Les valeurs de §2 viennent des enums. Les valeurs du protocole agent viennent de `Protocol`.

### Codes d'erreur (`ServiceException.status`)

| Code | Quand |
|---|---|
| 400 | requête ou champ invalide |
| 401 | pas connecté ou jeton invalide |
| 403 | rôle insuffisant |
| 404 | parking, réservation ou utilisateur inconnu |
| 405 | méthode HTTP non autorisée (RestController seul) |
| 409 | conflit : place déjà prise, réservation déjà terminée |
| 413 | corps de requête trop gros (RestController seul) |
| 503 | agent déconnecté ou qui ne répond pas dans les 3 s |

---

## 4. Qui possède quoi

| Zone | Propriétaire | Modifier |
|---|---|---|
| `server/service/`, `server/rmi/`, `server/network/`, `CentralServer` | B | B seul |
| `server/api/`, `frontend/` | C | C seul |
| `server/model/`, `common/`, `docs/CHARTE_INTERFACE_B_C.md`, README §3 et §5 | partagé | PR **approuvée par A, B et C** |

Les enums de §2 et les formes de §3 appartiennent à la zone partagée. Personne n'en change une valeur seul.

---

## 5. Changer cette charte

1. Ouvrir une issue `charte: <sujet>` avec l'ancien et le nouveau texte.
2. Accord écrit de l'autre lot sous 24 h. En cas de désaccord, vote à 3 (A, B, C).
3. **Une seule PR** modifie : la charte, le code de B, le code de C et le README si besoin. On ne merge pas une moitié.

---

## 6. Checklist à cocher dans chaque PR de B ou de C

- [ ] `scripts/1-compiler` passe sur ma branche, **sans erreur** (le backend entier, pas seulement mon dossier).
- [ ] Si le front a changé : `npm run build` passe dans `frontend/`.
- [ ] Aucune valeur de §2 n'est écrite en dur : elle vient d'un enum.
- [ ] Aucun fichier de `server/model/` modifié sans l'accord des deux lots.
- [ ] Je n'ai pas introduit de nom qui ne diffère d'un autre que par la casse (blocage de `git pull` sous Windows).
- [ ] J'ai lancé le test de fumée du §7 qui concerne ma PR et noté le résultat dans la description.
- [ ] Le relecteur est d'un **autre** lot et a lancé le code.

**Règle de merge : `main` compile toujours.** Une PR dont la compilation échoue n'est pas mergée, même si elle ne touche qu'un petit fichier. Aujourd'hui `main` ne compile pas (voir README §5.7) : tant que ce n'est pas corrigé, c'est la priorité de B et C.

---

## 7. Test de fumée (5 minutes, à lancer avant de demander la relecture)

Serveur lancé avec `scripts/2-serveur`, un agent lancé avec `scripts/3-agents`. Remplacer `<jeton>` par la valeur de `token` renvoyée par le login.

```powershell
curl.exe -s -X POST http://localhost:8080/api/login -H "Content-Type: application/json" -d "{\"username\":\"<user>\",\"password\":\"<mot-de-passe>\"}"
curl.exe -s http://localhost:8080/api/parkings -H "Authorization: Bearer <jeton>"
curl.exe -s -X POST http://localhost:8080/api/reservations -H "Authorization: Bearer <jeton>" -H "Content-Type: application/json" -d "{\"parkingId\":\"PARKING_01\",\"place\":12,\"plate\":\"AB-123-CD\"}"
curl.exe -s http://localhost:8080/api/reservations -H "Authorization: Bearer <jeton>"
curl.exe -s http://localhost:8080/api/alerts -H "Authorization: Bearer <jeton>"
```

À vérifier dans les réponses :
- les clés de `ParkingInfo` sont celles du §3, et `status` vaut l'une des 4 valeurs de `ParkingStatus` ;
- le `status` de la réservation vaut `ACTIVE` ;
- aucun champ texte n'est `null` ;
- une seconde réservation de la même place renvoie **409** avec `{ "error": "..." }`.

---

## 8. Engagement

| Lot | Responsable | Engagé le | Commentaire |
|---|---|---|---|
| A | Ibrahim | | |
| B | Artur | | |
| C | Mohammed | | |

Chacun approuve la PR qui introduit cette charte, avec le commentaire « J'ai lu la charte et je m'y conforme ».
