import { useCallback, useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import {
  createUser, deleteUser, exportHistoryCsv, exportStatsCsv, getStats, listEntries, listSettings, listUsers, sendControl,
  setSetting, setUserRole,
} from '../api';
import type { AgentAction, HistoryEntry, ParkingInfo, Role, Setting, UserRow } from '../api';
import { usePolling } from '../hooks';
import { fmtDate, historyTypes, levelOf, plural, shortName, typeLabels } from '../ui';

type Msg = { ok: boolean; text: string } | null;

/** Résultat de la dernière action : discret si tout va bien, visible en cas d'erreur. */
const Feedback = ({ msg }: { msg: Msg }) =>
  msg && <p className={msg.ok ? 'note' : 'error'} role={msg.ok ? 'status' : 'alert'}>{msg.text}</p>;

const orders: { action: AgentAction; label: string }[] = [
  { action: 'FILL', label: 'Remplir' }, { action: 'EMPTY', label: 'Vider' }, { action: 'AUTO', label: 'Normal' },
  { action: 'ANOMALY', label: 'Anomalie' }, { action: 'OUTAGE', label: 'Panne' },
];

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
      <nav className="tabs" aria-label="Administration">
        {tabs.map(t => (
          <a key={t.key} href={'#/admin' + (t.key ? '/' + t.key : '')} className={current === t.key ? 'on' : ''}>{t.label}</a>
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
    <>
      <section className="board">
        <h2><span>Agents</span><span>simulation</span></h2>
        {parkings.map(p => {
          const online = p.status !== 'INACTIF';
          return (
            <div key={p.parkingId} className={'row agent' + (online ? '' : ' off')}>
              <i>P</i>
              <span>{p.city}
                <small>{p.parkingId} · {online ? 'en ligne' : 'inactif'} · <a href={'#/parking/' + encodeURIComponent(p.parkingId)}>alerte à {p.threshold}&nbsp;%</a></small>
              </span>
              <div className="actions">
                {orders.map(o => (
                  <button key={o.action} className="btn" disabled={!online} onClick={() => control(p, o.action, o.label)}>{o.label}</button>
                ))}
              </div>
            </div>
          );
        })}
        {parkings.length === 0 && <p className="row-empty">Aucun agent enregistré.</p>}
      </section>
      <Feedback msg={msg} />
      <section className="sheet">
        <label className="line setting">
          <span>Durée d’une panne simulée<small>Au-delà du délai d’inactivité, le parking passe hors service.</small></span>
          <span className="unit"><input type="number" min={1} max={3600} value={seconds} onChange={e => setSeconds(e.target.value)} />s</span>
        </label>
      </section>
    </>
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
    <>
      <section className="sheet">
        {users.map(u => (
          <div key={u.username} className="line account">
            <strong>{u.username}</strong>
            <select value={u.role} disabled={u.username === me} aria-label={'Rôle de ' + u.username}
              onChange={e => run('Rôle mis à jour', () => setUserRole(u.username, e.target.value as Role))}>
              <option value="USER">Utilisateur</option>
              <option value="ADMIN">Administrateur</option>
            </select>
            {u.username === me ? <span className="note">votre compte</span> : (
              <button className="btn plain"
                onClick={() => confirm(`Supprimer le compte « ${u.username} » ?`) && run('Compte supprimé', () => deleteUser(u.username))}>Supprimer</button>
            )}
          </div>
        ))}
      </section>
      <Feedback msg={msg} />
      <section className="ticket">
        <h2>Nouveau compte</h2>
        <form className="fields" onSubmit={addUser}>
          <label>Identifiant<input value={form.username} onChange={e => setForm({ ...form, username: e.target.value })} required /></label>
          <label>Mot de passe<input type="password" value={form.password} onChange={e => setForm({ ...form, password: e.target.value })} required autoComplete="new-password" /></label>
          <label>Rôle
            <select value={form.role} onChange={e => setForm({ ...form, role: e.target.value as Role })}>
              <option value="USER">Utilisateur</option>
              <option value="ADMIN">Administrateur</option>
            </select>
          </label>
          <button className="btn">Ajouter</button>
        </form>
      </section>
    </>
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

  if (error) return <p className="notice" role="alert">{error}</p>;
  if (!settings) return <p className="notice">Chargement des réglages…</p>;
  const basic = settings.filter(s => !s.advanced);
  const advanced = settings.filter(s => s.advanced);

  return (
    <>
      <section className="sheet">
        {basic.map(s => <SettingRow key={s.key} setting={s} onSaved={replace} />)}
      </section>
      {advanced.length > 0 && (
        <details>
          <summary>Réglages techniques</summary>
          <section className="sheet">
            {advanced.map(s => <SettingRow key={s.key} setting={s} onSaved={replace} />)}
          </section>
        </details>
      )}
      <p className="note">Chaque valeur s’applique tout de suite et reste après un redémarrage du serveur.</p>
    </>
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
    <form className="line setting" onSubmit={e => { e.preventDefault(); if (valid) save(n); }}>
      <span>{s.description}<small>De {s.min} à {s.max} {s.unit}, {s.defaultValue} par défaut</small></span>
      <span className="unit">
        <input type="number" min={s.min} max={s.max} step={1} value={draft} aria-label={s.description}
          onChange={e => { setDraft(e.target.value); setMsg(null); }} />
        <span>{s.unit}</span>
      </span>
      <span className="actions">
        <button className="btn" disabled={busy || !valid || n === s.value}>Enregistrer</button>
        <button type="button" className="btn plain" disabled={busy || s.value === s.defaultValue}
          onClick={() => save(s.defaultValue)}>Rétablir</button>
      </span>
      <Feedback msg={msg} />
    </form>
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
    <section>
      <div className="filters">
        <select value={type} onChange={e => setType(e.target.value)} aria-label="Type d’événement">
          <option value="">Tous les événements</option>
          {historyTypes.map(t => <option key={t} value={t}>{typeLabels[t]}</option>)}
        </select>
        <select value={parkingId} onChange={e => setParkingId(e.target.value)} aria-label="Parking">
          <option value="">Tous les parkings</option>
          {parkings.map(p => <option key={p.parkingId} value={p.parkingId}>{shortName(p)}, {p.city}</option>)}
        </select>
        <button className="btn" onClick={() => exportHistoryCsv().catch(e => setError((e as Error).message))}>Exporter en CSV</button>
      </div>
      {error && <p className="notice" role="alert">{error}</p>}
      {rows && rows.length === 0 && <p className="notice">Aucun événement.</p>}
      {rows && rows.length > 0 && (
        <div className="sheet scroll"><table>
          <thead><tr><th>Date</th><th>Événement</th><th>Parking</th><th>Utilisateur</th><th>Détail</th></tr></thead>
          <tbody>{rows.map((r, i) => (
            <tr key={i}>
              <td><strong>{fmtDate(r.time)}</strong></td>
              <td>{typeLabels[r.type] ?? r.type}</td>
              <td>{r.parkingId || '–'}</td>
              <td>{r.username || '–'}</td>
              <td>{r.message}</td>
            </tr>
          ))}</tbody>
        </table></div>
      )}
    </section>
  );
}

// ---------------------------------------------------------------- statistiques

/** Taux d'occupation calculés par le serveur (GET /api/stats), actualisés toutes les 2 s, et export CSV. */
function Stats() {
  const stats = usePolling(getStats);
  const [error, setError] = useState('');
  const s = stats.data;

  if (!s) return <p className="notice">{stats.error || 'Chargement des statistiques…'}</p>;

  // Répartition des places des parkings en ligne
  const online = s.parkings.filter(p => p.status !== 'INACTIF');
  let total = 0, occupied = 0, reserved = 0, free = 0;
  for (const p of online) {
    total += p.totalPlaces; occupied += p.occupiedPlaces; reserved += p.reservedPlaces; free += p.availablePlaces;
  }

  return (
    <>
      <section className="board">
        <h2><span>Taux d’occupation</span><span>{percent(s.globalOccupancyRate)} au total</span></h2>
        {s.parkings.map(p => {
          const on = p.status !== 'INACTIF';
          return (
            <div key={p.parkingId} className={'row stat ' + levelOf(p.status)}>
              <i>P</i>
              <span>{p.city}<small>{shortName(p)}</small></span>
              <div className="gauge">
                <u style={{ width: (on ? p.occupancyRate : 0) + '%' }} />
                <s style={{ left: p.threshold + '%' }} title={`Alerte à ${p.threshold} %`} />
              </div>
              <b>{on ? percent(p.occupancyRate) : '–'}</b>
            </div>
          );
        })}
        {s.parkings.length === 0 && <p className="row-empty">Aucun parking connu.</p>}
      </section>
      <p className="note">Le trait jaune indique le seuil d’alerte de chaque parking (seuil global : {s.globalThreshold} %). Les parkings hors service ne comptent pas dans le total.</p>
      <section className="sheet">
        <div className="line setting">
          <span>{plural(total, 'place')} en service<small>{occupied} occupées, {reserved} réservées, {free} libres</small></span>
          <span className="actions"><button className="btn" onClick={() => exportStatsCsv().catch(e => setError((e as Error).message))}>Exporter en CSV</button></span>
        </div>
      </section>
      {(error || stats.error) && <p className="notice" role="alert">{error || stats.error}</p>}
    </>
  );
}

const percent = (n: number) => n.toFixed(1).replace('.', ',') + ' %';
