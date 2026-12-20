import { useState } from 'react';
import type { FormEvent } from 'react';
import { getParking, reserve } from '../api';
import type { Reservation, Session } from '../api';
import { usePolling } from '../hooks';
import { Icon, Modal, fmtTime, levelOf, statusLabels } from '../ui';
import { CountUp } from '../anim';

const placeNames: Record<string, string> = {
  F: 'Libre', O: 'Occupée', R: 'Réservée', U: 'Utilisée (réservation honorée)',
};

export function ParkingDetail({ parkingId, reservations, session, refresh }:
  { parkingId: string; reservations: Reservation[]; session: Session; refresh: () => void }) {
  const detail = usePolling(() => getParking(parkingId), [parkingId]);
  const [place, setPlace] = useState<number | null>(null);
  const [plate, setPlate] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const p = detail.data?.parkingId === parkingId ? detail.data : undefined;
  if (!p) {
    return (
      <>
        <a className="back" href="#/"><Icon name="back" size={18} />Retour</a>
        {detail.error ? <div className="banner">{detail.error}</div> : <div className="empty">Chargement du parking…</div>}
      </>
    );
  }

  const inactive = p.status === 'INACTIF';
  const mine = new Set(reservations
    .filter(r => r.parkingId === p.parkingId && r.username === session.username && r.status === 'ACTIVE')
    .map(r => r.place));

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true); setError('');
    try {
      await reserve(p!.parkingId, place!, plate.trim());
      refresh();
      setPlace(null); setPlate('');
      location.hash = '#/reservations';
    } catch (err) {
      setError((err as Error).message);
      detail.reload(); // la place a peut-être été prise entre-temps
    }
    setBusy(false);
  }

  return (
    <>
      <a className="back" href="#/"><Icon name="back" size={18} />Retour</a>
      <header className="page-head row">
        <div>
          <h1>{p.name}</h1>
          <p>{p.parkingId} · {p.city}, {p.address}</p>
        </div>
        <span className={'badge big-badge ' + levelOf(p.status)}>{statusLabels[p.status]}</span>
      </header>
      {inactive && <div className="banner">L’agent de ce parking ne transmet plus de données. Les réservations sont suspendues.</div>}
      {p.status === 'COMPLET' && <div className="banner">Ce parking est complet.</div>}
      {p.status === 'ALERTE_SEUIL' && <div className="banner warn">Taux d’occupation supérieur au seuil d’alerte ({p.threshold} %).</div>}
      <div className="kpis">
        <div className="kpi hero"><span>Disponibles</span><strong><CountUp value={p.availablePlaces} /></strong></div>
        <div className="kpi"><span>Occupées</span><strong><CountUp value={p.occupiedPlaces} /></strong></div>
        <div className="kpi"><span>Réservées</span><strong><CountUp value={p.reservedPlaces} /></strong></div>
        <div className="kpi"><span>Taux d’occupation</span><strong><CountUp value={p.occupancyRate} decimals={1} suffix=" %" /></strong></div>
      </div>
      <div className="card">
        <p className="meta">
          <span>{p.totalPlaces} places au total</span>
          <span>Seuil d’alerte : {p.threshold} %</span>
          <span>Dernier message de l’agent : {p.lastSeen ? fmtTime(p.lastSeen) : 'aucun'}</span>
        </p>
        <div className="legend">
          <span><i className="place F" />Libre</span><span><i className="place O" />Occupée</span>
          <span><i className="place R" />Réservée</span><span><i className="place U" />Utilisée</span>
          <span><i className="place R mine" />Ma réservation</span>
        </div>
        <p className="muted">Cliquez sur une place libre pour la réserver.</p>
        <div className="places">
          {[...p.places].map((s, i) => (
            <button key={i} className={`place ${s}${mine.has(i + 1) ? ' mine' : ''}`}
              disabled={s !== 'F' || inactive} title={`Place ${i + 1} : ${placeNames[s] ?? s}`}
              style={{ ['--d' as string]: Math.min(i * 9, 700) + 'ms' }}
              onClick={() => { setPlace(i + 1); setError(''); }}>
              {i + 1}
            </button>
          ))}
        </div>
      </div>
      {place !== null && (
        <Modal title={`Réserver la place ${place}`} onClose={() => setPlace(null)}>
          <form onSubmit={submit}>
            <p className="muted">{p.name}, {p.city}</p>
            <label>Immatriculation du véhicule
              <input value={plate} onChange={e => setPlate(e.target.value)} placeholder="12345-A-6" maxLength={30} autoFocus required />
            </label>
            {error && <div className="form-error" role="alert">{error}</div>}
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
