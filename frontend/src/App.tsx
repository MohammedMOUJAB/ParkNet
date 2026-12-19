import { useCallback, useEffect, useRef, useState } from 'react';
import { api, loadSession, saveSession, setUnauthorizedHandler } from './api';
import type { Notif, Parking, Reservation, Session } from './api';
import { Icon, tone, typeLabels } from './ui';
import { Login } from './pages/Login';
import { Dashboard } from './pages/Dashboard';
import { ParkingDetail } from './pages/ParkingDetail';
import { Reservations } from './pages/Reservations';
import { Notifications } from './pages/Notifications';
import { History } from './pages/History';
import { Stats } from './pages/Stats';
import { Admin } from './pages/Admin';

function useRoute() {
  const [hash, setHash] = useState(location.hash);
  useEffect(() => {
    const f = () => setHash(location.hash);
    addEventListener('hashchange', f);
    return () => removeEventListener('hashchange', f);
  }, []);
  return hash.replace(/^#\/?/, '').split('/');
}

export function App() {
  const [session, setSession] = useState<Session | null>(loadSession);
  const logout = useCallback(() => {
    saveSession(null);
    setSession(null);
    location.hash = '';
  }, []);
  useEffect(() => setUnauthorizedHandler(logout), [logout]);
  if (!session) return <Login onLogin={s => { saveSession(s); setSession(s); }} />;
  return <Shell session={session} onLogout={() => { api('auth/logout', 'POST', {}).catch(() => {}).finally(logout); }} />;
}

function Shell({ session, onLogout }: { session: Session; onLogout: () => void }) {
  const [page = '', param] = useRoute();
  const [parkings, setParkings] = useState<Parking[]>([]);
  const [reservations, setReservations] = useState<Reservation[]>([]);
  const [notifs, setNotifs] = useState<Notif[]>([]);
  const [error, setError] = useState('');
  const [live, setLive] = useState(false);
  const [toasts, setToasts] = useState<Notif[]>([]);
  const timer = useRef<number | undefined>(undefined);
  const admin = session.role === 'ADMIN';

  const refresh = useCallback(async () => {
    try {
      const [p, r, n] = await Promise.all([
        api<Parking[]>('parkings'), api<Reservation[]>('reservations'), api<Notif[]>('notifications'),
      ]);
      setParkings(p); setReservations(r); setNotifs(n); setError('');
    } catch (e) {
      setError((e as Error).message);
    }
  }, []);

  // Actualisation automatique : polling REST + WebSocket pour le temps réel.
  useEffect(() => {
    refresh();
    const poll = setInterval(refresh, 4000);
    let ws: WebSocket | null = null, retry = 0, closed = false;
    const connect = () => {
      const scheme = location.protocol === 'https:' ? 'wss' : 'ws';
      ws = new WebSocket(`${scheme}://${location.hostname}:${session.wsPort}/?token=${session.token}`);
      ws.onopen = () => setLive(true);
      ws.onclose = () => { setLive(false); if (!closed) retry = window.setTimeout(connect, 3000); };
      ws.onmessage = ev => {
        const msg = JSON.parse(ev.data);
        if (msg.kind === 'notification') {
          const n: Notif = msg.data;
          setToasts(t => [...t.slice(-2), n]);
          setTimeout(() => setToasts(t => t.filter(x => x.id !== n.id)), 5000);
        }
        if (timer.current === undefined) {
          timer.current = window.setTimeout(() => { timer.current = undefined; refresh(); }, 400);
        }
      };
    };
    connect();
    return () => { closed = true; clearInterval(poll); clearTimeout(retry); ws?.close(); };
  }, [refresh, session]);

  const nav = [
    { key: '', label: 'Tableau de bord', icon: 'dashboard' },
    { key: 'reservations', label: admin ? 'Réservations' : 'Mes réservations', icon: 'ticket' },
    { key: 'notifications', label: 'Notifications', icon: 'bell' },
    ...(admin ? [
      { key: 'historique', label: 'Historique', icon: 'history' },
      { key: 'statistiques', label: 'Statistiques', icon: 'chart' },
      { key: 'administration', label: 'Administration', icon: 'settings' },
    ] : []),
  ];

  let content;
  switch (page) {
    case 'parking': content = <ParkingDetail parking={parkings.find(p => p.id === param)} reservations={reservations} session={session} refresh={refresh} />; break;
    case 'reservations': content = <Reservations reservations={reservations} parkings={parkings} admin={admin} refresh={refresh} />; break;
    case 'notifications': content = <Notifications notifs={notifs} />; break;
    case 'historique': content = admin ? <History parkings={parkings} /> : null; break;
    case 'statistiques': content = admin ? <Stats parkings={parkings} /> : null; break;
    case 'administration': content = admin ? <Admin parkings={parkings} me={session.username} refresh={refresh} /> : null; break;
    default: content = <Dashboard parkings={parkings} />;
  }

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
            </a>
          ))}
        </nav>
        <div className="me">
          <div className="avatar">{session.username[0].toUpperCase()}</div>
          <div className="who"><strong>{session.username}</strong><small>{admin ? 'Administrateur' : 'Utilisateur'}</small></div>
          <button className="icon-btn light" onClick={onLogout} title="Se déconnecter"><Icon name="logout" /></button>
        </div>
      </aside>
      <main>
        <div className={'live ' + (live ? 'on' : '')}>
          <i />{live ? 'Temps réel (WebSocket)' : 'Actualisation automatique (REST)'}
        </div>
        {error && <div className="banner">{error}</div>}
        <div className="page" key={page + (param ?? '')}>{content}</div>
      </main>
      <div className="toasts">
        {toasts.map(t => (
          <div key={t.id} className={'toast ' + tone(t.type)}>
            <strong>{typeLabels[t.type] ?? t.type} · {t.parkingId}</strong>
            <span>{t.message}</span>
          </div>
        ))}
      </div>
    </div>
  );
}
