import { useState } from 'react';
import { cancel, checkIn, release } from '../api';
import type { ParkingInfo, Reservation, ReservationStatus } from '../api';
import { fmtDate } from '../ui';

type View = ReservationStatus | 'ARRIVEE';

const labels: Record<View, string> = {
  ACTIVE: 'Active', ARRIVEE: 'Arrivé', ANNULEE: 'Annulée', LIBEREE: 'Libérée',
};

export function Reservations({ reservations, parkings, admin, refresh }:
  { reservations?: Reservation[]; parkings: ParkingInfo[]; admin: boolean; refresh: () => void }) {
  const [filter, setFilter] = useState('');
  const [error, setError] = useState('');
  const [pending, setPending] = useState('');

  // Le modèle ne distingue pas « arrivé » : une réservation ACTIVE est arrivée quand sa place est à l'état U.
  const view = (r: Reservation): View => {
    const places = parkings.find(p => p.parkingId === r.parkingId)?.places;
    return r.status === 'ACTIVE' && places?.[r.place - 1] === 'U' ? 'ARRIVEE' : r.status;
  };

  async function act(r: Reservation, call: (id: string) => Promise<Reservation>) {
    setError(''); setPending(r.id);
    try { await call(r.id); } catch (e) { setError((e as Error).message); }
    setPending('');
    refresh();
  }

  const rows = (reservations ?? []).filter(r => !filter || view(r) === filter);
  return (
    <>
      <header className="page-head">
        <h1>{admin ? 'Réservations' : 'Mes réservations'}</h1>
        <p>Signalez votre arrivée, libérez votre place ou annulez une réservation.</p>
      </header>
      <div className="filters">
        <select value={filter} onChange={e => setFilter(e.target.value)} aria-label="État">
          <option value="">Tous les états</option>
          {Object.entries(labels).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
      </div>
      {error && <div className="banner" role="alert">{error}</div>}
      {reservations === undefined ? <div className="empty">Chargement…</div>
        : rows.length === 0 ? <div className="empty">Aucune réservation. Choisissez une place libre depuis le tableau de bord.</div> : (
        <div className="table-wrap"><table>
          <thead><tr>
            <th>N°</th><th>Parking</th><th>Place</th><th>Véhicule</th>{admin && <th>Utilisateur</th>}
            <th>Créée le</th><th>État</th><th></th>
          </tr></thead>
          <tbody>{rows.map(r => {
            const v = view(r);
            return (
              <tr key={r.id}>
                <td><code>{r.id}</code></td>
                <td>{parkings.find(p => p.parkingId === r.parkingId)?.name ?? r.parkingId}</td>
                <td>{r.place}</td><td>{r.plate}</td>{admin && <td>{r.username}</td>}
                <td>{fmtDate(r.createdAt)}</td>
                <td>
                  <span className={'badge status-' + v}>{labels[v]}</span>
                  {v === 'ACTIVE' && <small className="expires">expire le {fmtDate(r.expiresAt)}</small>}
                </td>
                <td className="row-actions">
                  {v === 'ACTIVE' && <>
                    <button className="btn primary sm" disabled={pending === r.id} onClick={() => act(r, checkIn)}>Je suis arrivé</button>
                    <button className="btn danger sm" disabled={pending === r.id} onClick={() => act(r, cancel)}>Annuler</button>
                  </>}
                  {v === 'ARRIVEE' && (
                    <button className="btn primary sm" disabled={pending === r.id} onClick={() => act(r, release)}>Libérer la place</button>
                  )}
                </td>
              </tr>
            );
          })}</tbody>
        </table></div>
      )}
    </>
  );
}
