import { useEffect, useState } from 'react';
import type { FormEvent } from 'react';
import { getParking, getParkingThreshold, reserve, setParkingThreshold } from '../api';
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
      {session.role === 'ADMIN' && <ThresholdCard parkingId={p.parkingId} onSaved={detail.reload} />}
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

/** Seuil d'alerte propre au parking (administrateur) ; sans seuil propre, le parking suit le seuil global. */
function ThresholdCard({ parkingId, onSaved }: { parkingId: string; onSaved: () => void }) {
  const [useGlobal, setUseGlobal] = useState(true);
  const [value, setValue] = useState('');
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    getParkingThreshold(parkingId)
      .then(r => { setUseGlobal(r.threshold === null); setValue(r.threshold === null ? '' : String(r.threshold)); })
      .catch(e => setMsg({ ok: false, text: (e as Error).message }));
  }, [parkingId]);

  async function save(e: FormEvent) {
    e.preventDefault();
    setBusy(true); setMsg(null);
    try {
      const r = await setParkingThreshold(parkingId, useGlobal ? null : Number(value));
      setMsg({ ok: true, text: r.threshold === null ? 'Le parking suit le seuil global' : `Seuil fixé à ${r.threshold} %` });
      onSaved();
    } catch (err) {
      setMsg({ ok: false, text: (err as Error).message });
    }
    setBusy(false);
  }

  return (
    <div className="card section" style={{ marginTop: 18 }}>
      <h3>Seuil d’alerte propre</h3>
      <form className="inline wrap" onSubmit={save}>
        <label className="check">
          <input type="checkbox" checked={useGlobal} onChange={e => { setUseGlobal(e.target.checked); setMsg(null); }} />
          Utiliser le seuil global
        </label>
        <label>Seuil (%)
          <input type="number" min={1} max={100} step={1} value={value} disabled={useGlobal} required={!useGlobal}
            onChange={e => { setValue(e.target.value); setMsg(null); }} />
        </label>
        <button className="btn primary" disabled={busy}>Enregistrer</button>
      </form>
      {msg && <div className={msg.ok ? 'banner ok' : 'form-error'} style={{ marginTop: 12 }} role={msg.ok ? undefined : 'alert'}>{msg.text}</div>}
    </div>
  );
}
