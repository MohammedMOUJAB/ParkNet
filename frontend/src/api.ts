// Tous les appels au serveur passent par ce fichier (README, partie 5.6).
// Une fonction par route du cadrage, partie 4.8, nommée comme la méthode de service correspondante.

export type Role = 'ADMIN' | 'USER';
export type ParkingStatus = 'EN_LIGNE' | 'COMPLET' | 'ALERTE_SEUIL' | 'INACTIF';
/** Enum ReservationStatus du serveur (README, partie 3). */
export type ReservationStatus = 'EN_ATTENTE' | 'ACTIVE' | 'UTILISEE' | 'LIBEREE' | 'ANNULEE' | 'EXPIREE';
/** F libre, O occupée (capteur), R réservée, U utilisée (réservation honorée). */
export type PlaceState = 'F' | 'O' | 'R' | 'U';
export type AgentAction = 'OUTAGE' | 'ANOMALY' | 'FILL' | 'EMPTY' | 'AUTO';

/** Le serveur renvoie soit des millisecondes, soit un texte ISO-8601 selon le modèle. */
export type Instant = number | string;

export interface Session { token: string; username: string; role: Role }

export interface ParkingInfo {
  parkingId: string; name: string; city: string; address: string;
  totalPlaces: number; occupiedPlaces: number; availablePlaces: number; reservedPlaces: number;
  occupancyRate: number; status: ParkingStatus; threshold: number; lastSeen: number; places: string;
}
export interface Reservation {
  id: string; parkingId: string; place: number; username: string; plate: string;
  status: ReservationStatus; createdAt: Instant; expiresAt: Instant;
}
export interface HistoryEntry { time: Instant; type: string; parkingId: string; username: string; message: string }
export interface Alert { time: Instant; type: string; parkingId: string; message: string; active: boolean }
export interface UserRow { username: string; role: Role }
export interface Stats { globalOccupancyRate: number; globalThreshold: number; parkings: ParkingInfo[] }
/** Réglage modifiable par l'administrateur (durée, seuil, limite). advanced = section « Avancé ». */
export interface Setting {
  key: string; description: string; unit: string;
  value: number; defaultValue: number; min: number; max: number; advanced: boolean;
}

// ---------------------------------------------------------------- session

const KEY = 'parknet.session';

export function loadSession(): Session | null {
  try { return JSON.parse(sessionStorage.getItem(KEY) ?? 'null'); } catch { return null; }
}

export function saveSession(s: Session | null) {
  try {
    if (s) sessionStorage.setItem(KEY, JSON.stringify(s)); else sessionStorage.removeItem(KEY);
  } catch { /* stockage indisponible (navigation privée) : la session reste en mémoire dans App */ }
}

let onUnauthorized: () => void = () => {};
/** App y branche la déconnexion : appelée quand le serveur répond 401 à un utilisateur connecté. */
export function setUnauthorizedHandler(f: () => void) { onUnauthorized = f; }

// ---------------------------------------------------------------- transport

async function request(path: string, method = 'GET', body?: unknown): Promise<Response> {
  const s = loadSession();
  let res: Response;
  try {
    res = await fetch('/api/' + path, {
      method,
      headers: {
        ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
        ...(s ? { Authorization: 'Bearer ' + s.token } : {}),
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new Error('Le serveur central est injoignable');
  }
  if (!res.ok) {
    if (res.status === 401 && s) onUnauthorized();
    const e = await res.json().catch(() => null);
    throw new Error(e?.error ?? 'Erreur ' + res.status);
  }
  return res;
}

const json = <T,>(path: string, method = 'GET', body?: unknown): Promise<T> =>
  request(path, method, body).then(r => r.json() as Promise<T>);

/** Télécharge un fichier protégé par le jeton (un simple lien <a> ne peut pas envoyer l'en-tête). */
async function download(path: string, filename: string) {
  const blob = await (await request(path)).blob();
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}

function query(params: Record<string, string | number | boolean | undefined>): string {
  const q = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) if (v !== undefined && v !== '' && v !== false) q.set(k, String(v));
  const s = q.toString();
  return s ? '?' + s : '';
}

// ---------------------------------------------------------------- authentification

export const login = (username: string, password: string) =>
  json<Session>('login', 'POST', { username, password });

/** Inscription publique : crée un compte USER (jamais ADMIN) et renvoie directement la session. */
export const register = (username: string, password: string) =>
  json<Session>('register', 'POST', { username, password });

export const logout = () => json('logout', 'POST', {}).catch(() => undefined);

// ---------------------------------------------------------------- parkings

export const listParkings = () => json<ParkingInfo[]>('parkings');

export const searchParkings = (q: string, city: string, onlyAvailable: boolean) =>
  json<ParkingInfo[]>('parkings' + query({ q, city, available: onlyAvailable }));

export const getParking = (parkingId: string) =>
  json<ParkingInfo>('parkings/' + encodeURIComponent(parkingId));

// ---------------------------------------------------------------- réservations

export const reserve = (parkingId: string, place: number, plate: string) =>
  json<Reservation>('reservations', 'POST', { parkingId, place, plate });

export const listReservations = () => json<Reservation[]>('reservations');

const reservationAction = (id: string, verb: 'cancel' | 'checkin' | 'release') =>
  json<Reservation>(`reservations/${encodeURIComponent(id)}/${verb}`, 'POST', {});

export const cancel = (reservationId: string) => reservationAction(reservationId, 'cancel');
export const checkIn = (reservationId: string) => reservationAction(reservationId, 'checkin');
export const release = (reservationId: string) => reservationAction(reservationId, 'release');

// ---------------------------------------------------------------- alertes, historique, statistiques

export const listAlerts = () => json<Alert[]>('alerts');

export const listEntries = (limit: number, type = '', parkingId = '') =>
  json<HistoryEntry[]>('history' + query({ limit, type, parkingId }));

export const getStats = () => json<Stats>('stats');

export const exportHistoryCsv = () => download('export/history.csv', 'history.csv');
export const exportStatsCsv = () => download('export/stats-occupation.csv', 'stats-occupation.csv');

// ---------------------------------------------------------------- administration

export const setGlobalThreshold = (value: number) =>
  json<{ threshold: number }>('settings/threshold', 'PUT', { value });

export const listSettings = () => json<Setting[]>('settings');

export const setSetting = (key: string, value: number) =>
  json<Setting>('settings/' + encodeURIComponent(key), 'PUT', { value });

/** Seuil propre à un parking ; null = le parking suit le seuil global. */
export const getParkingThreshold = (parkingId: string) =>
  json<{ threshold: number | null }>('parkings/' + encodeURIComponent(parkingId) + '/threshold');

export const setParkingThreshold = (parkingId: string, threshold: number | null) =>
  json<{ threshold: number | null }>('parkings/' + encodeURIComponent(parkingId) + '/threshold', 'PUT', { threshold });

export const sendControl = (parkingId: string, action: AgentAction, seconds: number) =>
  json('parkings/' + encodeURIComponent(parkingId) + '/control', 'POST', { action, seconds });

export const listUsers = () => json<UserRow[]>('users');

export const createUser = (username: string, password: string, role: Role) =>
  json<UserRow>('users', 'POST', { username, password, role });

export const setUserRole = (username: string, role: Role) =>
  json<UserRow>('users/' + encodeURIComponent(username), 'PUT', { role });

export const deleteUser = (username: string) =>
  json('users/' + encodeURIComponent(username), 'DELETE');
