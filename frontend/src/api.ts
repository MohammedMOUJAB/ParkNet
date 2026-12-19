export type Role = 'ADMIN' | 'USER';
export interface Session { token: string; username: string; role: Role; wsPort: number }
export interface Parking {
  id: string; name: string; city: string; address: string;
  total: number; available: number; occupied: number; reserved: number;
  occupancyRate: number; online: boolean; threshold: number; alerting: boolean;
  lastSeen: number; places: string;
}
export type Status = 'PENDING' | 'ACTIVE' | 'IN_USE' | 'COMPLETED' | 'CANCELLED' | 'EXPIRED';
export interface Reservation {
  id: string; parkingId: string; place: number; username: string; plate: string;
  createdAt: number; expiresAt: number; status: Status;
}
export interface Notif { id: number; time: number; type: string; parkingId: string; message: string }
export interface HistoryEntry { time: number; type: string; parkingId: string; username: string; message: string }
export interface UserRow { username: string; role: Role }

const KEY = 'parknet.session';
export function loadSession(): Session | null {
  try { return JSON.parse(sessionStorage.getItem(KEY) ?? 'null'); } catch { return null; }
}
export function saveSession(s: Session | null) {
  if (s) sessionStorage.setItem(KEY, JSON.stringify(s)); else sessionStorage.removeItem(KEY);
}

let onUnauthorized = () => {};
export function setUnauthorizedHandler(f: () => void) { onUnauthorized = f; }

async function raw(path: string, method = 'GET', body?: unknown): Promise<Response> {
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

export const api = <T,>(path: string, method = 'GET', body?: unknown): Promise<T> =>
  raw(path, method, body).then(r => r.json() as Promise<T>);

export async function download(path: string, filename: string) {
  const blob = await (await raw(path)).blob();
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}
