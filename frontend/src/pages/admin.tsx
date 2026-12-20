import { useCallback, useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import {
  createUser, deleteUser, exportHistoryCsv, exportStatsCsv, getStats, listEntries, listSettings, listUsers, sendControl,
  setSetting, setUserRole,
} from '../api';
import type { AgentAction, HistoryEntry, ParkingInfo, Role, Setting, UserRow } from '../api';
import { usePolling } from '../hooks';
import { Icon, fmtDate, historyTypes, levelOf, typeLabels } from '../ui';
import { CountUp } from '../anim';

type Msg = { ok: boolean; text: string } | null;

const tabs = [
  { key: '', label: 'Agents' },
  { key: 'users', label: 'Utilisateurs' },
  { key: 'settings', label: 'Réglages' },
  { key: 'history', label: 'Historique' },
  { key: 'stats', label: 'Statistiques' },
];

/** Page d'administration : un onglet par sujet (#/admin, #/admin/users, #/admin/settings, #/admin/history, #/admin/stats). */
export function Admin({ parkings, me, tab }: { parkings: ParkingInfo[]; me: string; tab: string }) {
  const current = tabs.some(t => t.key === tab) ? tab : '';
  return (
    <>
      <header className="page-head"><h1>Administration</h1><p>Agents, comptes, réglages du système et historique.</p></header>
      <nav className="tabs">
        {tabs.map(t => (
          <a key={t.key} href={'#/admin' + (t.key ? '/' + t.key : '')} className={current === t.key ? 'active' : ''}>{t.label}</a>
        ))}
      </nav>
      {current === '' && <Agents parkings={parkings} />}
      {current === 'users' && <Users me={me} />}
      {current === 'settings' && <Settings />}
      {current === 'history' && <History parkings={parkings} />}
      {current === 'stats' && <Stats />}
    </>
  );
}

// ---------------------------------------------------------------- agents

function Agents({ parkings }: { parkings: ParkingInfo[] }) {
  const [seconds, setSeconds] = useState('30');
  const [msg, setMsg] = useState<Msg>(null);

  async function control(p: ParkingInfo, action: AgentAction, label: string) {
    setMsg(null);
    try {
      await sendControl(p.parkingId, action, Number(seconds));
      setMsg({ ok: true, text: `${label} : commande envoyée à ${p.parkingId}` });
    } catch (e) {
      setMsg({ ok: false, text: (e as Error).message });
    }
  }

  return (
    <div className="card section">
      <h3>Agents</h3>
      {msg && <div className={'banner ' + (msg.ok ? 'ok' : '')}>{msg.text}</div>}
      <p className="muted">Pilotez la simulation pour démontrer les alertes, les anomalies et la détection d’un agent inactif.
        Le seuil d’alerte propre à un parking se règle sur la page du parking.</p>
      <label className="short">Durée d’une panne simulée (secondes)
        <input type="number" min={1} max={3600} value={seconds} onChange={e => setSeconds(e.target.value)} />
      </label>
      {parkings.length === 0 && <div className="empty">Aucun agent enregistré.</div>}
      <div className="agents">
        {parkings.map(p => {
          const online = p.status !== 'INACTIF';
          return (
            <div key={p.parkingId} className="agent">
              <div className="agent-head">
                <div><strong>{p.name}</strong><small>{p.parkingId}</small></div>
                <span className={'badge ' + (online ? 'ok' : 'off')}>{online ? 'En ligne' : 'Inactif'}</span>
              </div>
              <div className="agent-btns">
                <button className="btn sm" disabled={!online} onClick={() => control(p, 'FILL', 'Remplir')}>Remplir</button>
                <button className="btn sm" disabled={!online} onClick={() => control(p, 'EMPTY', 'Vider')}>Vider</button>
                <button className="btn sm" disabled={!online} onClick={() => control(p, 'AUTO', 'Mode normal')}>Normal</button>
                <button className="btn sm" disabled={!online} onClick={() => control(p, 'ANOMALY', 'Anomalie')}>Anomalie</button>
                <button className="btn danger sm" disabled={!online} onClick={() => control(p, 'OUTAGE', 'Panne')}>Simuler une panne</button>
              </div>
              <a className="btn sm link" href={'#/parking/' + encodeURIComponent(p.parkingId)}>Seuil d’alerte : {p.threshold} % →</a>
            </div>
          );
        })}
      </div>
    </div>
  );
}

// ---------------------------------------------------------------- utilisateurs

function Users({ me }: { me: string }) {
  const [users, setUsers] = useState<UserRow[]>([]);
  const [msg, setMsg] = useState<Msg>(null);
  const [form, setForm] = useState<{ username: string; password: string; role: Role }>({ username: '', password: '', role: 'USER' });

  const load = useCallback(() => listUsers().then(setUsers).catch(e => setMsg({ ok: false, text: (e as Error).message })), []);
  useEffect(() => { load(); }, [load]);

  async function run(label: string, f: () => Promise<unknown>) {
    setMsg(null);
    try { await f(); setMsg({ ok: true, text: label }); } catch (e) { setMsg({ ok: false, text: (e as Error).message }); }
    load();
  }

  function addUser(e: FormEvent) {
    e.preventDefault();
    run(`Compte « ${form.username} » créé`, async () => {
      await createUser(form.username, form.password, form.role);
      setForm({ username: '', password: '', role: 'USER' });
    });
  }

  return (
    <div className="card section">
      <h3>Utilisateurs</h3>
      {msg && <div className={'banner ' + (msg.ok ? 'ok' : '')}>{msg.text}</div>}
      <div className="table-wrap flat"><table>
        <thead><tr><th>Identifiant</th><th>Rôle</th><th></th></tr></thead>
        <tbody>{users.map(u => (
          <tr key={u.username}>
            <td>{u.username}</td>
            <td>
              <select value={u.role} disabled={u.username === me} aria-label={'Rôle de ' + u.username}
                onChange={e => run('Rôle mis à jour', () => setUserRole(u.username, e.target.value as Role))}>
                <option value="USER">Utilisateur</option>
                <option value="ADMIN">Administrateur</option>
              </select>
            </td>
            <td className="row-actions">
              {u.username !== me && <button className="btn danger sm"
                onClick={() => confirm(`Supprimer le compte « ${u.username} » ?`) && run('Compte supprimé', () => deleteUser(u.username))}>Supprimer</button>}
            </td>
          </tr>
        ))}</tbody>
      </table></div>
      <form className="inline wrap" onSubmit={addUser}>
        <label>Identifiant<input value={form.username} onChange={e => setForm({ ...form, username: e.target.value })} required /></label>
        <label>Mot de passe<input type="password" value={form.password} onChange={e => setForm({ ...form, password: e.target.value })} required autoComplete="new-password" /></label>
        <label>Rôle
          <select value={form.role} onChange={e => setForm({ ...form, role: e.target.value as Role })}>
            <option value="USER">Utilisateur</option>
            <option value="ADMIN">Administrateur</option>
          </select>
        </label>
        <button className="btn primary">Ajouter</button>
      </form>
    </div>
  );
}

// ---------------------------------------------------------------- réglages

/** Formulaire généré à partir de GET /api/settings : aucune clé n'est écrite en dur ici. */
function Settings() {
  const [settings, setSettings] = useState<Setting[] | null>(null);
  const [error, setError] = useState('');

  useEffect(() => {
    listSettings().then(setSettings).catch(e => setError((e as Error).message));
  }, []);

  const replace = (s: Setting) => setSettings(list => list && list.map(x => (x.key === s.key ? s : x)));

  if (error) return <div className="banner">{error}</div>;
  if (!settings) return <div className="empty">Chargement des réglages…</div>;
  const basic = settings.filter(s => !s.advanced);
  const advanced = settings.filter(s => s.advanced);

  return (
    <div className="card section">
      <h3>Réglages du système</h3>
      <p className="muted">Durées, seuils et limites appliqués par le serveur. Chaque valeur est enregistrée séparément,
        prend effet immédiatement et est conservée après un redémarrage.</p>
      <div className="settings">
        {basic.map(s => <SettingRow key={s.key} setting={s} onSaved={replace} />)}
      </div>
      {advanced.length > 0 && (
        <details className="advanced">
          <summary>Avancé</summary>
          <p className="muted">Réglages techniques : à ne modifier qu’en connaissance de cause.</p>
          <div className="settings">
            {advanced.map(s => <SettingRow key={s.key} setting={s} onSaved={replace} />)}
          </div>
        </details>
      )}
    </div>
  );
}

function SettingRow({ setting: s, onSaved }: { setting: Setting; onSaved: (s: Setting) => void }) {
  const [draft, setDraft] = useState(String(s.value));
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState<Msg>(null);

  useEffect(() => { setDraft(String(s.value)); }, [s.value]);

  async function save(value: number) {
    setBusy(true); setMsg(null);
    try {
      const saved = await setSetting(s.key, value);
      onSaved(saved);
      setMsg({ ok: true, text: 'Enregistré' });
    } catch (e) {
      setMsg({ ok: false, text: (e as Error).message });
    }
    setBusy(false);
  }

  const n = Number(draft);
  const valid = draft.trim() !== '' && Number.isInteger(n) && n >= s.min && n <= s.max;

  return (
    <div className="setting">
      <div className="setting-text">
        <strong>{s.description}</strong>
        <small>Entre {s.min} et {s.max} {s.unit} · par défaut {s.defaultValue} {s.unit}</small>
      </div>
      <form className="inline" onSubmit={e => { e.preventDefault(); if (valid) save(n); }}>
        <input type="number" min={s.min} max={s.max} step={1} value={draft} aria-label={s.description}
          onChange={e => { setDraft(e.target.value); setMsg(null); }} />
        <span className="unit">{s.unit}</span>
        <button className="btn sm primary" disabled={busy || !valid || n === s.value}>Enregistrer</button>
        <button type="button" className="btn sm" disabled={busy || s.value === s.defaultValue}
          onClick={() => save(s.defaultValue)}>Rétablir</button>
      </form>
      {msg && <div className={'feedback ' + (msg.ok ? 'ok' : 'err')} role={msg.ok ? undefined : 'alert'}>{msg.text}</div>}
    </div>
  );
}

// ---------------------------------------------------------------- historique

function History({ parkings }: { parkings: ParkingInfo[] }) {
  const [type, setType] = useState('');
  const [parkingId, setParkingId] = useState('');
  const [rows, setRows] = useState<HistoryEntry[] | null>(null);
  const [error, setError] = useState('');

  useEffect(() => {
    setError('');
    listEntries(200, type, parkingId).then(setRows).catch(e => setError((e as Error).message));
  }, [type, parkingId]);

  return (
    <div className="card section">
      <h3>Historique</h3>
      <form className="inline wrap" onSubmit={e => e.preventDefault()}>
        <label>Type
          <select value={type} onChange={e => setType(e.target.value)}>
            <option value="">Tous</option>
            {historyTypes.map(t => <option key={t} value={t}>{typeLabels[t]}</option>)}
          </select>
        </label>
        <label>Parking
          <select value={parkingId} onChange={e => setParkingId(e.target.value)}>
            <option value="">Tous</option>
            {parkings.map(p => <option key={p.parkingId} value={p.parkingId}>{p.parkingId}</option>)}
          </select>
        </label>
        <button type="button" className="btn" onClick={() => exportHistoryCsv().catch(e => setError((e as Error).message))}>Exporter en CSV</button>
      </form>
      {error && <div className="banner">{error}</div>}
      {rows && rows.length === 0 && <div className="empty">Aucune entrée.</div>}
      {rows && rows.length > 0 && (
        <div className="table-wrap flat"><table>
          <thead><tr><th>Date</th><th>Type</th><th>Parking</th><th>Utilisateur</th><th>Détail</th></tr></thead>
          <tbody>{rows.map((r, i) => (
            <tr key={i}>
              <td>{fmtDate(r.time)}</td>
              <td>{typeLabels[r.type] ?? r.type}</td>
              <td>{r.parkingId || '-'}</td>
              <td>{r.username || '-'}</td>
              <td>{r.message}</td>
            </tr>
          ))}</tbody>
        </table></div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------- statistiques

/** Taux d'occupation calculés par le serveur (GET /api/stats), actualisés toutes les 2 s, et export CSV. */
function Stats() {
  const stats = usePolling(getStats);
  const [error, setError] = useState('');
  const s = stats.data;

  if (!s) return stats.error ? <div className="banner">{stats.error}</div> : <div className="empty">Chargement des statistiques…</div>;

  // Répartition des places des parkings en ligne, pour l'anneau
  const online = s.parkings.filter(p => p.status !== 'INACTIF');
  let total = 0, occupied = 0, reserved = 0, free = 0;
  for (const p of online) {
    total += p.totalPlaces; occupied += p.occupiedPlaces; reserved += p.reservedPlaces; free += p.availablePlaces;
  }
  const pct = (n: number) => (total ? n * 100 / total : 0);
  const a = pct(occupied), b = a + pct(reserved);

  return (
    <>
      <div className="page-head row">
        <p className="muted">Calculées en direct sur les parkings en ligne · seuil global d’alerte : {s.globalThreshold} %</p>
        <button className="btn primary" onClick={() => exportStatsCsv().catch(e => setError((e as Error).message))}>
          <Icon name="download" size={18} />Exporter les statistiques (CSV)
        </button>
      </div>
      {(error || stats.error) && <div className="banner">{error || stats.error}</div>}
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
          {s.parkings.length === 0 && <div className="empty">Aucun parking connu.</div>}
          {s.parkings.map(p => {
            const on = p.status !== 'INACTIF';
            return (
              <div key={p.parkingId} className="stat-row">
                <div className="stat-label"><span>{p.name} <small className="muted">{p.parkingId}</small></span>
                  <b>{on ? p.occupancyRate.toFixed(1) + ' %' : 'inactif'}</b></div>
                <div className={'bar tall ' + levelOf(p.status)}>
                  <i style={{ width: (on ? p.occupancyRate : 0) + '%' }} />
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
