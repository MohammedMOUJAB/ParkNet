import { useCallback, useEffect, useRef, useState } from 'react';
import { listAlerts, listParkings, listReservations, loadSession, logout, saveSession, setUnauthorizedHandler } from './api';
import type { Alert, Session } from './api';
import { usePolling } from './hooks';
import { alertDetail, fmtTime, shortName, typeLabels } from './ui';
import { Login } from './pages/login';
import { Dashboard } from './pages/dashboard';
import { Reservations } from './pages/reservations';
import { Alerts } from './pages/alerts';
import { Admin } from './pages/admin';

function useRoute() {
  const [hash, setHash] = useState(location.hash);
  useEffect(() => {
    const f = () => setHash(location.hash);
    addEventListener('hashchange', f);
    return () => removeEventListener('hashchange', f);
  }, []);
  return hash.replace(/^#\/?/, '').split('/').map(decode);
}

function decode(s: string) {
  try { return decodeURIComponent(s); } catch { return s; }
}

const alertKey = (a: Alert) => `${a.time}|${a.type}|${a.parkingId}`;
const TOAST_MS = 6000;

export function App() {
  const [session, setSession] = useState<Session | null>(loadSession);
  const exit = useCallback(() => {
    saveSession(null);
    setSession(null);
    location.hash = '';
  }, []);
  useEffect(() => setUnauthorizedHandler(exit), [exit]);
  if (!session) return <Login onLogin={s => { saveSession(s); setSession(s); }} />;
  return <Shell session={session} onLogout={() => { logout().finally(exit); }} />;
}

function Shell({ session, onLogout }: { session: Session; onLogout: () => void }) {
  const [route = '', param = ''] = useRoute();
  const page = route === 'parking' ? '' : route; // un parking choisi s'affiche sur la page Parkings
  const admin = session.role === 'ADMIN';
  useEffect(() => { scrollTo(0, 0); }, [page]);

  // Actualisation automatique (polling REST toutes les 2 s) : les données sont partagées par toutes les pages.
  const parkings = usePolling(listParkings);
  const reservations = usePolling(listReservations);
  const alerts = usePolling(listAlerts);
  const refresh = useCallback(() => {
    parkings.reload(); reservations.reload(); alerts.reload();
  }, [parkings.reload, reservations.reload, alerts.reload]);
  const error = parkings.error || reservations.error || alerts.error;

  const active = (alerts.data ?? []).filter(a => a.active);
  const nameOf = (id: string) => {
    const p = parkings.data?.find(x => x.parkingId === id);
    return p ? shortName(p) : id;
  };

  // Notifications à l'écran : une alerte active qui n'était pas là au tour précédent déclenche un message.
  const seen = useRef<Set<string> | null>(null);
  const [toasts, setToasts] = useState<(Alert & { key: string })[]>([]);
  useEffect(() => {
    if (!alerts.data) return;
    const now = alerts.data.filter(a => a.active);
    const previous = seen.current;
    seen.current = new Set(now.map(alertKey));
    if (previous === null) return; // premier chargement : on n'annonce pas l'existant
    const fresh = now.filter(a => !previous.has(alertKey(a))).map(a => ({ ...a, key: alertKey(a) }));
    if (fresh.length === 0) return;
    setToasts(t => [...t, ...fresh].slice(-3));
    setTimeout(() => setToasts(t => t.filter(x => !fresh.some(f => f.key === x.key))), TOAST_MS);
  }, [alerts.data]);

  const nav = [
    { key: '', label: 'Parkings' },
    { key: 'reservations', label: admin ? 'Réservations' : 'Mes réservations' },
    { key: 'alerts', label: `Alertes (${active.length})` },
    ...(admin ? [{ key: 'admin', label: 'Administration' }] : []),
  ];

  let content;
  switch (page) {
    case 'reservations':
      content = <Reservations reservations={reservations.data} parkings={parkings.data ?? []} admin={admin} refresh={refresh} />;
      break;
    case 'alerts':
      content = <Alerts alerts={alerts.data} parkings={parkings.data ?? []} />;
      break;
    case 'admin':
      content = admin
        ? <Admin parkings={parkings.data ?? []} me={session.username} tab={param} />
        : <p className="notice">Cette page est réservée aux administrateurs.</p>;
      break;
    default:
      content = <Dashboard parkings={parkings.data} chosen={param} reservations={reservations.data ?? []} session={session} refresh={refresh} />;
  }

  return (
    <>
      <header className="topbar">
        <a className="brand" href="#/"><img src="/logo-blanc.png" alt="" />ParkNet</a>
        <nav>
          {nav.map(n => (
            <a key={n.key} href={'#/' + n.key} className={page === n.key ? 'on' : ''} aria-current={page === n.key ? 'page' : undefined}>{n.label}</a>
          ))}
        </nav>
        <span className="who">{session.username}<button onClick={onLogout}>Quitter</button></span>
      </header>
      <main>
        {error && <p className="notice" role="alert">{error}. Les données affichées sont les dernières reçues.</p>}
        {content}
      </main>
      <div className="toasts" aria-live="polite">
        {toasts.map(t => (
          <a key={t.key} className="toast" href="#/alerts">
            <strong>{typeLabels[t.type] ?? t.type}, {nameOf(t.parkingId)}</strong>
            <span>{alertDetail(t.type, t.message)} <small>{fmtTime(t.time)}</small></span>
          </a>
        ))}
      </div>
    </>
  );
}
