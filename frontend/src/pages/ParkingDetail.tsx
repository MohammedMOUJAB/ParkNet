import { useState } from 'react';
import type { FormEvent } from 'react';
import { api } from '../api';
import type { Parking, Reservation, Session } from '../api';
import { Icon, Modal } from '../ui';
import { CountUp } from '../anim';

const names: Record<string, string> = { F: 'Libre', O: 'Occupée', R: 'Réservée', U: 'Occupée (réservation)' };

export function ParkingDetail({ parking: p, reservations, session, refresh }:
  { parking?: Parking; reservations: Reservation[]; session: Session; refresh: () => Promise<void> }) {
  const [place, setPlace] = useState<number | null>(null);
  const [plate, setPlate] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  if (!p) return <div className="empty">Chargement du parking…</div>;
  const mine = new Set(reservations
    .filter(r => r.parkingId === p.id && r.username === session.username && (r.status === 'ACTIVE' || r.status === 'IN_USE'))
    .map(r => r.place));

  async function reserve(e: FormEvent) {
    e.preventDefault();
    setBusy(true); setError('');
    try {
      await api('reservations', 'POST', { parkingId: p!.id, place, plate });
      await refresh();
      setPlace(null); setPlate('');
      location.hash = '#/reservations';
    } catch (err) {
      setError((err as Error).message);
      refresh();
    }
    setBusy(false);
  }

  return (
    <>
      <a className="back" href="#/"><Icon name="back" size={18} />Retour</a>
      <header className="page-head">
        <h1>{p.name}</h1>
        <p>{p.id} · {p.city}, {p.address}</p>
      </header>
      {!p.online && <div className="banner">L’agent de ce parking ne transmet plus de données. Les réservations sont suspendues.</div>}
      {p.online && p.alerting && <div className="banner warn">Taux d’occupation supérieur au seuil d’alerte ({p.threshold} %).</div>}
      <div className="kpis">
        <div className="kpi hero"><span>Disponibles</span><strong><CountUp value={p.available} /></strong></div>
        <div className="kpi"><span>Occupées</span><strong><CountUp value={p.occupied} /></strong></div>
        <div className="kpi"><span>Réservées</span><strong><CountUp value={p.reserved} /></strong></div>
        <div className="kpi"><span>Taux d’occupation</span><strong><CountUp value={p.occupancyRate} decimals={1} suffix=" %" /></strong></div>
      </div>
      <div className="card">
        <div className="legend">
          <span><i className="place F" />Libre</span><span><i className="place O" />Occupée</span>
          <span><i className="place R" />Réservée</span><span><i className="place U" />Occupée (réservation)</span>
          <span><i className="place F mine" />Ma place</span>
        </div>
        <p className="muted">Cliquez sur une place libre pour la réserver.</p>
        <div className="places">
          {[...p.places].map((s, i) => (
            <button key={i} className={`place ${s}${mine.has(i + 1) ? ' mine' : ''}`}
              disabled={s !== 'F' || !p.online} title={`Place ${i + 1} : ${names[s]}`} style={{ ['--d' as string]: Math.min(i * 9, 700) + 'ms' }}
              onClick={() => { setPlace(i + 1); setError(''); }}>
              {i + 1}
            </button>
          ))}
        </div>
      </div>
      {place !== null && (
        <Modal title={`Réserver la place ${place}`} onClose={() => setPlace(null)}>
          <form onSubmit={reserve}>
            <p className="muted">{p.name}, {p.city}</p>
            <label>Immatriculation du véhicule
              <input value={plate} onChange={e => setPlate(e.target.value)} placeholder="12345-A-6" maxLength={30} autoFocus required />
            </label>
            {error && <div className="form-error">{error}</div>}
            <div className="actions">
              <button type="button" className="btn" onClick={() => setPlace(null)}>Fermer</button>
              <button className="btn primary" disabled={busy}>{busy ? 'Réservation…' : 'Confirmer la réservation'}</button>
            </div>
          </form>
        </Modal>
      )}
    </>
  );
}
