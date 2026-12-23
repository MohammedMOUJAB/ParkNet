import { useState } from 'react';
import type { Alert, ParkingInfo } from '../api';
import { alertDetail, fmtShort, levelOf, shortName, timeValue, typeLabels } from '../ui';

const ENDED_MAX = 20;
const keyOf = (a: Alert, i: number) => `${a.time}|${a.type}|${a.parkingId}|${i}`;

/** Les alertes en cours sur le panneau, celles qui sont terminées en dessous. */
export function Alerts({ alerts, parkings }: { alerts?: Alert[]; parkings: ParkingInfo[] }) {
  const [all, setAll] = useState(false);
  if (alerts === undefined) return <p className="notice">Chargement des alertes…</p>;

  const sorted = [...alerts].sort((a, b) => timeValue(b.time) - timeValue(a.time));
  const active = sorted.filter(a => a.active);
  const ended = sorted.filter(a => !a.active);
  const shown = all ? ended : ended.slice(0, ENDED_MAX);
  const parkingOf = (a: Alert) => parkings.find(p => p.parkingId === a.parkingId);
  const nameOf = (a: Alert) => { const p = parkingOf(a); return p ? shortName(p) : a.parkingId; };

  return (
    <>
      <section className="board">
        <h2><span>Alertes en cours</span><span>{active.length}</span></h2>
        {active.map((a, i) => {
          const p = parkingOf(a);
          return (
            <a key={keyOf(a, i)} className={'row ' + (p ? levelOf(p.status) : '')} href={'#/parking/' + encodeURIComponent(a.parkingId)}>
              <i>!</i>
              <span>{p?.city ?? a.parkingId}<small>{[nameOf(a), alertDetail(a.type, a.message), 'depuis ' + fmtShort(a.time)].filter(Boolean).join(' · ')}</small></span>
              <b className="text">{typeLabels[a.type] ?? a.type}</b>
            </a>
          );
        })}
        {active.length === 0 && <p className="row-empty">Aucune alerte. Tous les parkings fonctionnent.</p>}
      </section>
      {ended.length > 0 && (
        <section>
          <div className="title"><h1>Alertes terminées</h1></div>
          <div className="sheet">
            {shown.map((a, i) => (
              <div key={keyOf(a, i)} className="line event">
                <strong>{fmtShort(a.time)}</strong>
                <span>{typeLabels[a.type] ?? a.type}</span>
                <span>{[nameOf(a), alertDetail(a.type, a.message)].filter(Boolean).join(' · ')}</span>
              </div>
            ))}
          </div>
          {shown.length < ended.length && <button className="btn plain" onClick={() => setAll(true)}>Tout afficher ({ended.length})</button>}
        </section>
      )}
    </>
  );
}
