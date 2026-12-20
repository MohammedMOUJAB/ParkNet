import { useCallback, useEffect, useRef, useState } from 'react';
import { listAlerts, listParkings, listReservations, loadSession, logout, saveSession, setUnauthorizedHandler } from './api';
import type { Alert, Session } from './api';
import { usePolling } from './hooks';
import { Icon, alertDetail, fmtTime, tone, typeLabels } from './ui';
import { Login } from './pages/login';
import { Dashboard } from './pages/dashboard';
import { ParkingDetail } from './pages/parking-detail';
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
  return hash.replace(/^#\/?/, '').split('/');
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
  const [page = '', param] = useRoute();
  const admin = session.role === 'ADMIN';

  // Actualisation automatique (polling REST toutes les 2 s) : les données sont partagées par toutes les pages.
  const parkings = usePolling(listParkings);
  const reservations = usePolling(listReservations);
  const alerts = usePolling(listAlerts);
  const refresh = useCallback(() => {
    parkings.reload(); reservations.reload(); alerts.reload();
  }, [parkings.reload, reservations.reload, alerts.reload]);
  const error = parkings.error || reservations.error || alerts.error;

  const active = (alerts.data ?? []).filter(a => a.active);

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
    { key: '', label: 'Tableau de bord', icon: 'dashboard', badge: 0 },
    { key: 'reservations', label: admin ? 'Réservations' : 'Mes réservations', icon: 'ticket', badge: 0 },
    { key: 'alerts', label: 'Alertes', icon: 'bell', badge: active.length },
    ...(admin ? [{ key: 'admin', label: 'Administration', icon: 'settings', badge: 0 }] : []),
  ];

  let content;
  switch (page) {
    case 'parking':
      content = <ParkingDetail parkingId={param ?? ''} reservations={reservations.data ?? []} session={session} refresh={refresh} />;
      break;
    case 'reservations':
      content = <Reservations reservations={reservations.data} parkings={parkings.data ?? []} admin={admin} refresh={refresh} />;
      break;
    case 'alerts':
      content = <Alerts alerts={alerts.data} />;
      break;
    case 'admin':
      content = admin
        ? <Admin parkings={parkings.data ?? []} me={session.username} tab={param ?? ''} />
        : <div className="empty">Cette page est réservée aux administrateurs.</div>;
      break;
    default:
      content = <Dashboard parkings={parkings.data} />;
  }

  const worst = active.some(a => tone(a.type) === 'danger') ? 'danger' : 'warn';
  const latest = active[0];

  return (
    <div className="shell">
      <aside className="sidebar">
        <a className="brand" href="#/">
          <span className="logo-wrap"><i className="ring" /><img src="/logo.png" alt="" /></span>
          <span>Park<b>Net</b></span>
        </a>
        <nav>
          {nav.map(n => (
            <a key={n.key} href={'#/' + n.key} title={n.label}
              className={page === n.key || (n.key === '' && page === 'parking') ? 'active' : ''}>
              <Icon name={n.icon} /><span>{n.label}</span>
              {n.badge > 0 && <em className="nav-badge" aria-label={n.badge + ' alertes actives'}>{n.badge}</em>}
            </a>
          ))}
        </nav>
        <div className="me">
          <div className="avatar">{session.username[0].toUpperCase()}</div>
          <div className="who"><strong>{session.username}</strong><small>{admin ? 'Administrateur' : 'Utilisateur'}</small></div>
          <button className="icon-btn light" onClick={onLogout} title="Se déconnecter" aria-label="Se déconnecter"><Icon name="logout" /></button>
        </div>
      </aside>
      <main>
        <div className={'live ' + (error ? '' : 'on')}>
          <i />{error ? 'Connexion au serveur interrompue' : 'Actualisation automatique (toutes les 2 s)'}
        </div>
        {error && <div className="banner">{error}</div>}
        {latest && page !== 'alerts' && (
          <a className={'alert-strip ' + worst} href="#/alerts">
            <strong>{active.length > 1 ? `${active.length} alertes actives` : 'Alerte active'}</strong>
            <span>{latest.parkingId} · {typeLabels[latest.type] ?? latest.type}{alertDetail(latest.type, latest.message) && ' : ' + latest.message}</span>
          </a>
        )}
        <div className="page" key={page + (param ?? '')}>{content}</div>
      </main>
      <div className="toasts" aria-live="polite">
        {toasts.map(t => (
          <div key={t.key} className={'toast ' + tone(t.type)}>
            <strong>{typeLabels[t.type] ?? t.type} · {t.parkingId}</strong>
            {alertDetail(t.type, t.message) && <span>{t.message}</span>}
            <small>{fmtTime(t.time)}</small>
          </div>
        ))}
      </div>
    </div>
  );
}
