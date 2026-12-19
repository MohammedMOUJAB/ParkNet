import { useState } from 'react';
import { api } from '../api';
import type { Parking, Reservation, Status } from '../api';
import { fmtDate } from '../ui';

const labels: Record<Status, string> = {
  PENDING: 'En attente', ACTIVE: 'Active', IN_USE: 'En cours', COMPLETED: 'Terminée', CANCELLED: 'Annulée', EXPIRED: 'Expirée',
};

export function Reservations({ reservations, parkings, admin, refresh }:
  { reservations: Reservation[]; parkings: Parking[]; admin: boolean; refresh: () => Promise<void> }) {
  const [filter, setFilter] = useState('');
  const [error, setError] = useState('');

  async function act(id: string, action: string) {
    setError('');
    try { await api(`reservations/${id}/${action}`, 'POST', {}); } catch (e) { setError((e as Error).message); }
    refresh();
  }

  const rows = reservations.filter(r => !filter || r.status === filter);
  return (
    <>
      <header className="page-head">
        <h1>{admin ? 'Réservations' : 'Mes réservations'}</h1>
        <p>Signalez votre arrivée, libérez votre place ou annulez une réservation.</p>
      </header>
      <div className="filters">
        <select value={filter} onChange={e => setFilter(e.target.value)} aria-label="État">
          <option value="">Tous les états</option>
          {Object.entries(labels).filter(([k]) => k !== 'PENDING').map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
      </div>
      {error && <div className="banner">{error}</div>}
      {rows.length === 0 ? <div className="empty">Aucune réservation. Choisissez une place libre depuis le tableau de bord.</div> : (
        <div className="table-wrap"><table>
          <thead><tr>
            <th>N°</th><th>Parking</th><th>Place</th><th>Véhicule</th>{admin && <th>Utilisateur</th>}
            <th>Créée le</th><th>État</th><th></th>
          </tr></thead>
          <tbody>{rows.map(r => (
            <tr key={r.id}>
              <td><code>{r.id}</code></td>
              <td>{parkings.find(p => p.id === r.parkingId)?.name ?? r.parkingId}</td>
              <td>{r.place}</td><td>{r.plate}</td>{admin && <td>{r.username}</td>}
              <td>{fmtDate(r.createdAt)}</td>
              <td>
                <span className={'badge status-' + r.status}>{labels[r.status]}</span>
                {r.status === 'ACTIVE' && <small className="expires">expire le {fmtDate(r.expiresAt)}</small>}
              </td>
              <td className="row-actions">
                {r.status === 'ACTIVE' && <>
                  <button className="btn primary sm" onClick={() => act(r.id, 'checkin')}>Je suis arrivé</button>
                  <button className="btn danger sm" onClick={() => act(r.id, 'cancel')}>Annuler</button>
                </>}
                {r.status === 'IN_USE' && <button className="btn primary sm" onClick={() => act(r.id, 'release')}>Libérer la place</button>}
              </td>
            </tr>
          ))}</tbody>
        </table></div>
      )}
    </>
  );
}
