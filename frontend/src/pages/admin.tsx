import { useCallback, useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import { api } from '../api';
import type { Parking, Role, UserRow } from '../api';

export function Admin({ parkings, me, refresh }: { parkings: Parking[]; me: string; refresh: () => Promise<void> }) {
  const [users, setUsers] = useState<UserRow[]>([]);
  const [global, setGlobal] = useState('');
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null);
  const [form, setForm] = useState<{ username: string; password: string; role: Role }>({ username: '', password: '', role: 'USER' });
  const [seconds, setSeconds] = useState('30');

  const loadUsers = useCallback(() => api<UserRow[]>('admin/users').then(setUsers).catch(() => {}), []);
  useEffect(() => {
    loadUsers();
    api<{ threshold: number }>('admin/settings').then(s => setGlobal(String(s.threshold))).catch(() => {});
  }, [loadUsers]);

  async function run(label: string, f: () => Promise<unknown>) {
    setMsg(null);
    try { await f(); setMsg({ ok: true, text: label }); } catch (e) { setMsg({ ok: false, text: (e as Error).message }); }
    refresh(); loadUsers();
  }
  const control = (p: Parking, action: string, label: string) =>
    run(`${label} : commande envoyée à ${p.id}`, () => api('admin/control', 'POST', { parkingId: p.id, action, seconds: Number(seconds) }));
  const threshold = (parkingId: string, value: string) =>
    run(`Seuil fixé à ${value} %`, () => api('admin/threshold', 'POST', { parkingId, value: Number(value) }));

  function addUser(e: FormEvent) {
    e.preventDefault();
    run(`Compte « ${form.username} » créé`, async () => {
      await api('admin/users', 'POST', form);
      setForm({ username: '', password: '', role: 'USER' });
    });
  }

  return (
    <>
      <header className="page-head"><h1>Administration</h1><p>Agents, alertes et comptes utilisateurs.</p></header>
      {msg && <div className={'banner ' + (msg.ok ? 'ok' : '')}>{msg.text}</div>}

      <div className="card section">
        <h3>Alertes</h3>
        <form className="inline" onSubmit={e => { e.preventDefault(); threshold('', global); }}>
          <label>Seuil global d’occupation (%)
            <input type="number" min={1} max={100} value={global} onChange={e => setGlobal(e.target.value)} />
          </label>
          <button className="btn primary">Enregistrer</button>
        </form>
      </div>

      <div className="card section">
        <h3>Agents</h3>
        <p className="muted">Pilotez la simulation pour démontrer les alertes, les anomalies et la détection d’un agent inactif.</p>
        <label className="short">Durée d’une panne simulée (secondes)
          <input type="number" min={5} max={600} value={seconds} onChange={e => setSeconds(e.target.value)} />
        </label>
        <div className="agents">
          {parkings.map(p => (
            <div key={p.id} className="agent">
              <div className="agent-head">
                <div><strong>{p.name}</strong><small>{p.id}</small></div>
                <span className={'badge ' + (p.online ? 'ok' : 'off')}>{p.online ? 'En ligne' : 'Inactif'}</span>
              </div>
              <div className="agent-btns">
                <button className="btn sm" disabled={!p.online} onClick={() => control(p, 'FILL', 'Remplir')}>Remplir</button>
                <button className="btn sm" disabled={!p.online} onClick={() => control(p, 'EMPTY', 'Vider')}>Vider</button>
                <button className="btn sm" disabled={!p.online} onClick={() => control(p, 'AUTO', 'Mode normal')}>Normal</button>
                <button className="btn sm" disabled={!p.online} onClick={() => control(p, 'ANOMALY', 'Anomalie')}>Anomalie</button>
                <button className="btn danger sm" disabled={!p.online} onClick={() => control(p, 'OUTAGE', 'Panne')}>Simuler une panne</button>
              </div>
              <form className="inline" onSubmit={e => {
                e.preventDefault();
                threshold(p.id, (e.currentTarget.elements.namedItem('t') as HTMLInputElement).value);
              }}>
                <label>Seuil d’alerte (%)
                  <input name="t" type="number" min={1} max={100} key={p.threshold} defaultValue={p.threshold} />
                </label>
                <button className="btn sm">Appliquer</button>
              </form>
            </div>
          ))}
        </div>
      </div>

      <div className="card section">
        <h3>Utilisateurs</h3>
        <div className="table-wrap flat"><table>
          <thead><tr><th>Identifiant</th><th>Rôle</th><th></th></tr></thead>
          <tbody>{users.map(u => (
            <tr key={u.username}>
              <td>{u.username}</td>
              <td>
                <select value={u.role} disabled={u.username === me} aria-label={'Rôle de ' + u.username}
                  onChange={e => run('Rôle mis à jour', () => api('admin/users/' + u.username, 'PUT', { role: e.target.value }))}>
                  <option value="USER">Utilisateur</option>
                  <option value="ADMIN">Administrateur</option>
                </select>
              </td>
              <td className="row-actions">
                {u.username !== me && <button className="btn danger sm"
                  onClick={() => confirm(`Supprimer le compte « ${u.username} » ?`) && run('Compte supprimé', () => api('admin/users/' + u.username, 'DELETE'))}>Supprimer</button>}
              </td>
            </tr>
          ))}</tbody>
        </table></div>
        <form className="inline wrap" onSubmit={addUser}>
          <label>Identifiant<input value={form.username} onChange={e => setForm({ ...form, username: e.target.value })} required /></label>
          <label>Mot de passe<input type="password" value={form.password} onChange={e => setForm({ ...form, password: e.target.value })} required minLength={6} autoComplete="new-password" /></label>
          <label>Rôle
            <select value={form.role} onChange={e => setForm({ ...form, role: e.target.value as Role })}>
              <option value="USER">Utilisateur</option>
              <option value="ADMIN">Administrateur</option>
            </select>
          </label>
          <button className="btn primary">Ajouter</button>
        </form>
      </div>
    </>
  );
}
