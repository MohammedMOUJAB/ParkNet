import { useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { getParking, getParkingThreshold, reserve, setParkingThreshold } from '../api';
import type { ParkingInfo, Reservation, Session } from '../api';
import { usePolling } from '../hooks';
import { Car, fmtTime, shortName } from '../ui';

const placeNames: Record<string, string> = { F: 'libre', O: 'occupée', R: 'réservée', U: 'véhicule arrivé' };
const CAR_COLORS = ['#3f464d', '#6b737b', '#8c8577', '#2b4a66'];
const ARRIVED = '#0e518d';
/** Places montrées à la fois : quatre rangées de dix. */
const ZONE = 40;
const PER_ROW = 10;

/** Le ticket de réservation et le plan au sol d'un parking. */
export function ParkingDetail({ parkingId, info, reservations, session, refresh }:
  { parkingId: string; info?: ParkingInfo; reservations: Reservation[]; session: Session; refresh: () => void }) {
  const detail = usePolling(() => getParking(parkingId), [parkingId]);
  const [zone, setZone] = useState(0);
  const [place, setPlace] = useState<number | null>(null);
  const [plate, setPlate] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const plateInput = useRef<HTMLInputElement>(null);

  const p = detail.data ?? info;
  const states = p?.places ?? '';
  const inactive = p?.status === 'INACTIF';

  // Le curseur va dans le ticket dès qu'une place est choisie.
  useEffect(() => { if (place !== null) plateInput.current?.focus(); }, [place]);

  // La place choisie peut être prise par quelqu'un d'autre avant la confirmation.
  const taken = place !== null && !busy && states !== '' && states[place - 1] !== 'F';
  useEffect(() => {
    if (!taken) return;
    setError(`La place ${place} vient d’être prise. Choisissez-en une autre.`);
    setPlace(null);
  }, [taken, place]);

  if (!p) return <p className="notice">{detail.error || 'Chargement du parking…'}</p>;

  const mine = reservations.filter(r => r.username === session.username);
  const current = mine.filter(r => r.status === 'ACTIVE' || r.status === 'UTILISEE');
  const myPlaces = new Set(current.filter(r => r.parkingId === p.parkingId).map(r => r.place));

  function pick(n: number) {
    setPlace(n); setError('');
    // Même véhicule que la dernière fois, modifiable ; pas s'il est déjà garé ou attendu ailleurs (le serveur refuserait).
    if (!plate && current.length === 0 && mine.length > 0) setPlate(mine[0].plate);
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (place === null) return;
    setBusy(true); setError('');
    try {
      await reserve(parkingId, place, plate.trim());
      refresh();
      location.hash = '#/reservations';
    } catch (err) {
      setError((err as Error).message);
      detail.reload(); // la place a peut-être été prise entre-temps
      setBusy(false);
    }
  }

  const zones = Math.max(1, Math.ceil(states.length / ZONE));
  const first = Math.min(zone, zones - 1) * ZONE;
  const zoneLabel = (z: number) => `Places ${z * ZONE + 1} à ${Math.min(states.length, (z + 1) * ZONE)}`;
  const rows: string[] = [];
  for (let i = first; i < Math.min(states.length, first + ZONE); i += PER_ROW) rows.push(states.slice(i, Math.min(i + PER_ROW, first + ZONE)));

  return (
    <div className="duo">
      <section className="ticket">
        <h2>Réserver<img src="/logo-bleu.png" alt="" /></h2>
        {place === null
          ? <p>{inactive ? 'Réservation impossible pour le moment.' : p.availablePlaces === 0 ? 'Aucune place libre pour le moment.' : 'Choisissez une place libre sur le plan.'}</p>
          : (
            <form onSubmit={submit}>
              <div className="number">Place {place}</div>
              <label>Immatriculation
                <input ref={plateInput} value={plate} onChange={e => setPlate(e.target.value)} placeholder="12345-A-6" maxLength={30} required />
              </label>
              <button className="btn wide" disabled={busy || inactive}>{busy ? 'Réservation…' : 'Confirmer'}</button>
            </form>
          )}
        {error && <p className="error" role="alert">{error}</p>}
        {current.length > 0 && (
          <p className="note"><a href="#/reservations">{current.length > 1 ? `${current.length} tickets en cours` : `Ticket en cours : place ${current[0].place}`}</a></p>
        )}
      </section>

      <section>
        <div className="title">
          <h1>{shortName(p)}</h1><span>{p.address}, {p.city}</span>
          {zones > 1 && zones <= 4 && (
            <div className="tabs">
              {Array.from({ length: zones }, (_, z) => (
                <button key={z} className={z * ZONE === first ? 'on' : ''} aria-pressed={z * ZONE === first} onClick={() => setZone(z)}>{zoneLabel(z)}</button>
              ))}
            </div>
          )}
          {zones > 4 && (
            <select className="zones" value={first / ZONE} onChange={e => setZone(Number(e.target.value))} aria-label="Partie du parking">
              {Array.from({ length: zones }, (_, z) => <option key={z} value={z}>{zoneLabel(z)}</option>)}
            </select>
          )}
        </div>
        {inactive && <p className="notice">Agent hors ligne : dernier état connu, réservation impossible.</p>}
        {p.status === 'COMPLET' && <p className="notice">Ce parking est complet.</p>}

        <div className={'plan' + (inactive ? ' off' : '')}>
          {rows.map((row, r) => (
            <div key={r} className="lane-group">
              <div className={'places ' + (r % 2 ? 'top' : 'bottom')}>
                {[...row].map((s, c) => {
                  const n = first + r * PER_ROW + c + 1;
                  return (
                    <button key={n} className={`place ${s}${place === n ? ' chosen' : ''}${myPlaces.has(n) ? ' mine' : ''}`}
                      disabled={s !== 'F' || inactive} aria-pressed={place === n}
                      aria-label={`Place ${n}, ${placeNames[s] ?? s}${myPlaces.has(n) ? ' (à vous)' : ''}`} onClick={() => pick(n)}>
                      {s === 'O' && <Car color={CAR_COLORS[(n * 7) % CAR_COLORS.length]} />}
                      {s === 'U' && <Car color={ARRIVED} />}
                      <em>{n}</em>
                    </button>
                  );
                })}
              </div>
              {r % 2 === 0 && <div className="lane" aria-hidden="true">{[0, 1, 2].map(k => <span key={k}>{r ? '←' : '→'}</span>)}</div>}
            </div>
          ))}
        </div>
        <div className="legend">
          <span><i className="F" />Libre</span><span><i><Car color={CAR_COLORS[0]} /></i>Occupée</span>
          <span><i className="R" />Réservée</span><span><i><Car color={ARRIVED} /></i>Véhicule arrivé</span>
          <span><i className="mine" />À vous</span><span><i className="chosen" />Votre choix</span>
        </div>
        <p className="note">{p.occupancyRate.toFixed(1).replace('.', ',')} % d’occupation, alerte à {p.threshold} %. Dernier message de l’agent {p.parkingId} : {p.lastSeen ? fmtTime(p.lastSeen) : 'aucun'}.</p>
        {session.role === 'ADMIN' && <ThresholdForm parkingId={p.parkingId} onSaved={detail.reload} />}
      </section>
    </div>
  );
}

/** Seuil d'alerte propre au parking (administrateur) ; sans seuil propre, le parking suit le seuil global. */
function ThresholdForm({ parkingId, onSaved }: { parkingId: string; onSaved: () => void }) {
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
      setMsg({ ok: true, text: r.threshold === null ? 'Le parking suit le seuil global.' : `Seuil fixé à ${r.threshold} %.` });
      onSaved();
    } catch (err) {
      setMsg({ ok: false, text: (err as Error).message });
    }
    setBusy(false);
  }

  return (
    <form className="sheet threshold" onSubmit={save}>
      <strong>Seuil d’alerte de ce parking</strong>
      <label className="check">
        <input type="checkbox" checked={useGlobal} onChange={e => { setUseGlobal(e.target.checked); setMsg(null); }} />
        Suivre le seuil global
      </label>
      {!useGlobal && (
        <span className="unit"><input type="number" min={1} max={100} step={1} value={value} required aria-label="Seuil en pourcentage"
          onChange={e => { setValue(e.target.value); setMsg(null); }} />%</span>
      )}
      <button className="btn" disabled={busy}>Enregistrer</button>
      {msg && <span className={msg.ok ? 'note' : 'error'} role={msg.ok ? 'status' : 'alert'}>{msg.text}</span>}
    </form>
  );
}
