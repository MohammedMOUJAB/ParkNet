import { useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import {
  createUser, deleteUser, exportHistoryCsv, exportStatsCsv, getStats, listEntries, listUsers,
  sendControl, setGlobalThreshold, setUserRole,
} from '../api';
import type { AgentAction, ParkingInfo, Role } from '../api';
import { usePolling } from '../hooks';
import { Icon, fmtDate, levelOf, statusLabels, tone, typeLabels } from '../ui';
import { CountUp } from '../anim';

const TABS = [
  { key: 'stats', label: 'Statistiques' },
  { key: 'history', label: 'Historique' },
  { key: 'agents', label: 'Seuil et agents' },
  { key: 'users', label: 'Utilisateurs' },
];

export function Admin({ parkings, me, tab }: { parkings: ParkingInfo[]; me: string; tab: string }) {
  const current = TABS.some(t => t.key === tab) ? tab : 'stats';
  return (
    <>
      <header className="page-head"><h1>Administration</h1><p>Statistiques, historique, alertes, agents et comptes.</p></header>
      <nav className="tabs" aria-label="Sections d’administration">
        {TABS.map(t => (
          <a key={t.key} href={'#/admin/' + t.key} className={current === t.key ? 'active' : ''}>{t.label}</a>
        ))}
      </nav>
      {current === 'stats' && <StatsTab />}
      {current === 'history' && <HistoryTab parkings={parkings} />}
      {current === 'agents' && <AgentsTab parkings={parkings} />}
      {current === 'users' && <UsersTab me={me} />}
    </>
  );
}

/** Exécute une action d'administration et affiche son résultat dans un bandeau. */
function useAction() {
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null);
  const run = async (okText: string, f: () => Promise<unknown>) => {
    setMsg(null);
    try { await f(); setMsg({ ok: true, text: okText }); return true; }
    catch (e) { setMsg({ ok: false, text: (e as Error).message }); return false; }
  };
  const banner = msg && <div className={'banner ' + (msg.ok ? 'ok' : '')} role="alert">{msg.text}</div>;
  return { run, banner, setMsg };
}

// ---------------------------------------------------------------- statistiques

function StatsTab() {
  const stats = usePolling(getStats);
  const { run, banner } = useAction();
  const s = stats.data;
  if (!s) return stats.error ? <div className="banner">{stats.error}</div> : <div className="empty">Chargement…</div>;

  const online = s.parkings.filter(p => p.status !== 'INACTIF');
  const total = online.reduce((a, p) => a + p.totalPlaces, 0);
  const free = online.reduce((a, p) => a + p.availablePlaces, 0);
  const reserved = online.reduce((a, p) => a + p.reservedPlaces, 0);
  const occupied = Math.max(0, total - free - reserved);
  const pct = (n: number) => (total ? n * 100 / total : 0);
  const a = pct(occupied), b = a + pct(reserved);

  return (
    <>
      <div className="toolbar">
        <p className="muted">Taux d’occupation global : {s.globalOccupancyRate.toFixed(1)} % · seuil global : {s.globalThreshold} %</p>
        <button className="btn primary" onClick={() => run('Fichier stats-occupation.csv téléchargé', exportStatsCsv)}>
          <Icon name="download" size={18} />Exporter en CSV
        </button>
      </div>
      {banner}
      <div className="stats">
        <div className="card donut-card">
          <h3>Occupation globale</h3>
          <div className="donut" style={total ? { ['--a' as string]: a + '%', ['--b' as string]: b + '%' } : { background: 'var(--line)' }}>
            <div><strong><CountUp value={s.globalOccupancyRate} decimals={1} suffix=" %" /></strong><span>d’occupation</span></div>
          </div>
          <div className="legend col">
            <span><i className="place O" />Occupées : {occupied}</span>
            <span><i className="place R" />Réservées : {reserved}</span>
            <span><i className="place F" />Libres : {free}</span>
          </div>
        </div>
        <div className="card">
          <h3>Taux d’occupation par parking</h3>
          {s.parkings.map(p => {
            const off = p.status === 'INACTIF';
            return (
              <div key={p.parkingId} className="stat-row">
                <div className="stat-label"><span>{p.name}</span><b>{off ? 'inactif' : p.occupancyRate.toFixed(1) + ' %'}</b></div>
                <div className={'bar tall ' + levelOf(p.status)}>
                  <i style={{ width: (off ? 0 : Math.min(100, p.occupancyRate)) + '%' }} />
                  <em style={{ left: p.threshold + '%' }} title={'Seuil : ' + p.threshold + ' %'} />
                </div>
              </div>
            );
          })}
          <p className="muted">Le trait vertical indique le seuil d’alerte de chaque parking.</p>
        </div>
      </div>
    </>
  );
}

// ---------------------------------------------------------------- historique

const LIMITS = [100, 250, 500, 1000];

function HistoryTab({ parkings }: { parkings: ParkingInfo[] }) {
  const [type, setType] = useState('');
  const [parking, setParking] = useState('');
  const [limit, setLimit] = useState(100);
  const rows = usePolling(() => listEntries(limit, type, parking), [limit, type, parking]);
  const { run, banner } = useAction();

  return (
    <>
      <div className="toolbar">
        <div className="filters">
          <select value={type} onChange={e => setType(e.target.value)} aria-label="Type d’événement">
            <option value="">Tous les types</option>
            {Object.entries(typeLabels).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
          </select>
          <select value={parking} onChange={e => setParking(e.target.value)} aria-label="Parking">
            <option value="">Tous les parkings</option>
            {parkings.map(p => <option key={p.parkingId} value={p.parkingId}>{p.name}</option>)}
          </select>
          <select value={limit} onChange={e => setLimit(Number(e.target.value))} aria-label="Nombre de lignes">
            {LIMITS.map(n => <option key={n} value={n}>{n} dernières lignes</option>)}
          </select>
        </div>
        <button className="btn primary" onClick={() => run('Fichier history.csv téléchargé', exportHistoryCsv)}>
          <Icon name="download" size={18} />Exporter en CSV
        </button>
      </div>
      {banner}
      {rows.error && <div className="banner">{rows.error}</div>}
      {rows.data === undefined && !rows.error ? <div className="empty">Chargement…</div>
        : rows.data && rows.data.length === 0 ? <div className="empty">Aucune opération enregistrée.</div>
        : rows.data && (
        <div className="table-wrap"><table>
          <thead><tr><th>Date</th><th>Type</th><th>Parking</th><th>Utilisateur</th><th>Détail</th></tr></thead>
          <tbody>{rows.data.map((h, i) => (
            <tr key={i + '-' + h.time}>
              <td className="nowrap">{fmtDate(h.time)}</td>
              <td><span className={'badge ' + tone(h.type)}>{typeLabels[h.type] ?? h.type}</span></td>
              <td>{h.parkingId || '-'}</td><td>{h.username || '-'}</td><td>{h.message}</td>
            </tr>
          ))}</tbody>
        </table></div>
      )}
    </>
  );
}

// ---------------------------------------------------------------- seuil et agents

const CONTROLS: { action: AgentAction; label: string; danger?: boolean }[] = [
  { action: 'FILL', label: 'Remplir' },
  { action: 'EMPTY', label: 'Vider' },
  { action: 'AUTO', label: 'Mode normal' },
  { action: 'ANOMALY', label: 'Anomalie' },
  { action: 'OUTAGE', label: 'Simuler une panne', danger: true },
];

function AgentsTab({ parkings }: { parkings: ParkingInfo[] }) {
  const [threshold, setThreshold] = useState('');
  const [seconds, setSeconds] = useState('30');
  const { run, banner } = useAction();

  useEffect(() => { getStats().then(s => setThreshold(String(s.globalThreshold))).catch(() => {}); }, []);

  const saveThreshold = (e: FormEvent) => {
    e.preventDefault();
    run(`Seuil global fixé à ${threshold} %`, () => setGlobalThreshold(Number(threshold)));
  };
  const control = (p: ParkingInfo, action: AgentAction, label: string) =>
    run(`${label} : commande envoyée à ${p.parkingId}`, () => sendControl(p.parkingId, action, Number(seconds)));

  return (
    <>
      {banner}
      <div className="card section">
        <h3>Alertes</h3>
        <form className="inline" onSubmit={saveThreshold}>
          <label>Seuil global d’occupation (%)
            <input type="number" min={1} max={100} value={threshold} onChange={e => setThreshold(e.target.value)} required />
          </label>
          <button className="btn primary">Enregistrer</button>
        </form>
        <p className="muted tight">Une alerte est déclenchée quand le taux d’occupation atteint ce seuil, et levée quand il redescend.</p>
      </div>
      <div className="card section">
        <h3>Agents</h3>
        <p className="muted">Pilotez la simulation pour démontrer les alertes, les anomalies et la détection d’un agent inactif.</p>
        <label className="short">Durée d’une panne simulée (secondes)
          <input type="number" min={1} max={3600} value={seconds} onChange={e => setSeconds(e.target.value)} />
        </label>
        {parkings.length === 0 && <div className="empty">Aucun agent connu.</div>}
        <div className="agents">
          {parkings.map(p => {
            const off = p.status === 'INACTIF';
            return (
              <div key={p.parkingId} className="agent">
                <div className="agent-head">
                  <div><strong>{p.name}</strong><small>{p.parkingId} · seuil {p.threshold} %</small></div>
                  <span className={'badge ' + levelOf(p.status)}>{statusLabels[p.status]}</span>
                </div>
                <div className="agent-btns">
                  {CONTROLS.map(c => (
                    <button key={c.action} className={'btn sm' + (c.danger ? ' danger' : '')} disabled={off}
                      onClick={() => control(p, c.action, c.label)}>{c.label}</button>
                  ))}
                </div>
              </div>
            );
          })}
        </div>
      </div>
    </>
  );
}

// ---------------------------------------------------------------- utilisateurs

const roleLabels: Record<Role, string> = { USER: 'Utilisateur', ADMIN: 'Administrateur' };

function UsersTab({ me }: { me: string }) {
  const users = usePolling(listUsers);
  const { run, banner } = useAction();
  const [form, setForm] = useState<{ username: string; password: string; role: Role }>({ username: '', password: '', role: 'USER' });

  const act = async (okText: string, f: () => Promise<unknown>) => { if (await run(okText, f)) users.reload(); };

  function add(e: FormEvent) {
    e.preventDefault();
    act(`Compte « ${form.username} » créé`, async () => {
      await createUser(form.username.trim(), form.password, form.role);
      setForm({ username: '', password: '', role: 'USER' });
    });
  }

  return (
    <div className="card section">
      <h3>Utilisateurs</h3>
      {banner}
      {users.error && <div className="banner">{users.error}</div>}
      <div className="table-wrap flat"><table>
        <thead><tr><th>Identifiant</th><th>Rôle</th><th></th></tr></thead>
        <tbody>{(users.data ?? []).map(u => (
          <tr key={u.username}>
            <td>{u.username}{u.username === me && <small className="expires">vous</small>}</td>
            <td>
              <select value={u.role} disabled={u.username === me} aria-label={'Rôle de ' + u.username}
                onChange={e => act(`Rôle de « ${u.username} » mis à jour`, () => setUserRole(u.username, e.target.value as Role))}>
                {Object.entries(roleLabels).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
              </select>
            </td>
            <td className="row-actions">
              {u.username !== me && (
                <button className="btn danger sm"
                  onClick={() => confirm(`Supprimer le compte « ${u.username} » ?`) && act('Compte supprimé', () => deleteUser(u.username))}>
                  Supprimer
                </button>
              )}
            </td>
          </tr>
        ))}</tbody>
      </table></div>
      <form className="inline wrap" onSubmit={add}>
        <label>Identifiant
          <input value={form.username} onChange={e => setForm({ ...form, username: e.target.value })} required autoComplete="off" />
        </label>
        <label>Mot de passe
          <input type="password" value={form.password} onChange={e => setForm({ ...form, password: e.target.value })}
            required minLength={6} autoComplete="new-password" />
        </label>
        <label>Rôle
          <select value={form.role} onChange={e => setForm({ ...form, role: e.target.value as Role })}>
            {Object.entries(roleLabels).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
          </select>
        </label>
        <button className="btn primary">Ajouter</button>
      </form>
    </div>
  );
}
