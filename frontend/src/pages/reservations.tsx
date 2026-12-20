import { useState } from 'react';
import { cancel, checkIn, release } from '../api';
import type { ParkingInfo, Reservation, ReservationStatus } from '../api';
import { fmtDate } from '../ui';

const labels: Record<ReservationStatus, string> = {
  EN_ATTENTE: 'En attente', ACTIVE: 'Active', UTILISEE: 'En cours', LIBEREE: 'Terminée', ANNULEE: 'Annulée', EXPIREE: 'Expirée',
};
const actions = { cancel, checkin: checkIn, release };

export function Reservations({ reservations: data, parkings, admin, refresh }:
  { reservations?: Reservation[]; parkings: ParkingInfo[]; admin: boolean; refresh: () => void }) {
  const reservations = data ?? [];
  const [filter, setFilter] = useState('');
  const [error, setError] = useState('');

  async function act(id: string, action: keyof typeof actions) {
    setError('');
    try { await actions[action](id); } catch (e) { setError((e as Error).message); }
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
          {Object.entries(labels).filter(([k]) => k !== 'EN_ATTENTE').map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
      </div>
      {error && <div className="banner">{error}</div>}
      {data === undefined ? <div className="empty">Chargement…</div> : rows.length === 0 ? <div className="empty">Aucune réservation. Choisissez une place libre depuis le tableau de bord.</div> : (
        <div className="table-wrap"><table>
          <thead><tr>
            <th>N°</th><th>Parking</th><th>Place</th><th>Véhicule</th>{admin && <th>Utilisateur</th>}
            <th>Créée le</th><th>État</th><th></th>
          </tr></thead>
          <tbody>{rows.map(r => (
            <tr key={r.id}>
              <td><code>{r.id}</code></td>
              <td>{parkings.find(p => p.parkingId === r.parkingId)?.name ?? r.parkingId}</td>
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
                {r.status === 'UTILISEE' && <button className="btn primary sm" onClick={() => act(r.id, 'release')}>Libérer la place</button>}
              </td>
            </tr>
          ))}</tbody>
        </table></div>
      )}
    </>
  );
}
