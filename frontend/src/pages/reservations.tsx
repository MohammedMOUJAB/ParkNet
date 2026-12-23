import { useState } from 'react';
import { cancel, checkIn, release } from '../api';
import type { ParkingInfo, Reservation, ReservationStatus } from '../api';
import { Plate, fmtShort, shortName, timeValue } from '../ui';

const labels: Record<ReservationStatus, string> = {
  EN_ATTENTE: 'En attente', ACTIVE: 'Active', UTILISEE: 'En cours', LIBEREE: 'Terminée', ANNULEE: 'Annulée', EXPIREE: 'Expirée',
};
const titles: Partial<Record<ReservationStatus, string>> = {
  EN_ATTENTE: 'Réservation en attente', ACTIVE: 'Réservation active', UTILISEE: 'Stationnement en cours',
};
const filters: { key: '' | ReservationStatus; label: string }[] = [
  { key: '', label: 'Toutes' }, { key: 'LIBEREE', label: 'Terminées' }, { key: 'ANNULEE', label: 'Annulées' }, { key: 'EXPIREE', label: 'Expirées' },
];
const actions = { cancel, checkin: checkIn, release };
const PAST_MAX = 20;

/** Un ticket par réservation en cours, puis le panneau des réservations passées. */
export function Reservations({ reservations: data, parkings, admin, refresh }:
  { reservations?: Reservation[]; parkings: ParkingInfo[]; admin: boolean; refresh: () => void }) {
  const [filter, setFilter] = useState<'' | ReservationStatus>('');
  const [all, setAll] = useState(false);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState('');

  async function act(id: string, action: keyof typeof actions) {
    setError(''); setBusy(id);
    try { await actions[action](id); } catch (e) { setError((e as Error).message); }
    setBusy('');
    refresh();
  }

  if (data === undefined) return <p className="notice">Chargement des réservations…</p>;

  const where = (r: Reservation) => {
    const p = parkings.find(x => x.parkingId === r.parkingId);
    return p ? `${shortName(p)}, ${p.city}` : r.parkingId;
  };
  const sorted = [...data].sort((a, b) => timeValue(b.createdAt) - timeValue(a.createdAt));
  const current = sorted.filter(r => titles[r.status]);
  const past = sorted.filter(r => !titles[r.status]);
  const matching = past.filter(r => !filter || r.status === filter);
  const shown = all ? matching : matching.slice(0, PAST_MAX);

  return (
    <>
      {error && <p className="notice" role="alert">{error}</p>}
      {current.length === 0 && (
        <section className="ticket">
          <h2>Aucune réservation en cours<img src="/logo-bleu.png" alt="" /></h2>
          <p><a className="link" href="#/">Choisir une place</a></p>
        </section>
      )}
      {current.map(r => (
        <section key={r.id} className="ticket">
          <h2>{titles[r.status]}<img src="/logo-bleu.png" alt="" /></h2>
          <div className="ticket-line">
            <div className="number">Place {r.place}</div>
            <Plate value={r.plate} />
            <div>
              <strong>{where(r)}</strong>
              <span>{r.status === 'ACTIVE' ? `Arrivée avant ${fmtShort(r.expiresAt)}` : r.status === 'UTILISEE' ? 'Véhicule arrivé' : 'Confirmation de l’agent attendue'}</span>
              <span className="note">Ticket {r.id}, créé à {fmtShort(r.createdAt)}{admin && ` par ${r.username}`}</span>
            </div>
            <div className="actions">
              {r.status === 'ACTIVE' && <>
                <button className="btn" disabled={busy === r.id} onClick={() => act(r.id, 'checkin')}>Je suis arrivé</button>
                <button className="btn plain" disabled={busy === r.id} onClick={() => act(r.id, 'cancel')}>Annuler</button>
              </>}
              {r.status === 'UTILISEE' && <button className="btn plain" disabled={busy === r.id} onClick={() => act(r.id, 'release')}>Libérer la place</button>}
            </div>
          </div>
        </section>
      ))}

      {past.length > 0 && (
        <section>
          <div className="tabs">
            {filters.map(f => <button key={f.key} className={filter === f.key ? 'on' : ''} aria-pressed={filter === f.key} onClick={() => setFilter(f.key)}>{f.label}</button>)}
          </div>
          <div className="board">
            <h2><span>Réservations passées</span><span>état</span></h2>
            {shown.map(r => (
              <div key={r.id} className="row">
                <i>P</i>
                <span>Place {r.place}<small>{[where(r), fmtShort(r.createdAt), r.plate, admin && r.username].filter(Boolean).join(' · ')}</small></span>
                <b className="text">{labels[r.status]}</b>
              </div>
            ))}
            {shown.length === 0 && <p className="row-empty">Aucune réservation dans cet état.</p>}
          </div>
          {shown.length < matching.length && <button className="btn plain" onClick={() => setAll(true)}>Tout afficher ({matching.length})</button>}
        </section>
      )}
    </>
  );
}
