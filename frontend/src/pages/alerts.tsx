import { useState } from 'react';
import type { Alert } from '../api';
import { alertDetail, fmtDate, timeValue, tone, typeLabels } from '../ui';

export function Alerts({ alerts }: { alerts?: Alert[] }) {
  const [onlyActive, setOnlyActive] = useState(false);

  const rows = [...(alerts ?? [])]
    .filter(a => !onlyActive || a.active)
    .sort((a, b) => Number(b.active) - Number(a.active) || timeValue(b.time) - timeValue(a.time));
  const activeCount = (alerts ?? []).filter(a => a.active).length;

  return (
    <>
      <header className="page-head row">
        <div>
          <h1>Alertes</h1>
          <p>Parkings complets, dépassements de seuil, anomalies de capteur et agents inactifs.</p>
        </div>
        <label className="check">
          <input type="checkbox" checked={onlyActive} onChange={e => setOnlyActive(e.target.checked)} />
          Alertes actives seulement ({activeCount})
        </label>
      </header>
      {alerts === undefined && <div className="empty">Chargement…</div>}
      {alerts && rows.length === 0 && <div className="empty">{onlyActive ? 'Aucune alerte active.' : 'Aucune alerte pour le moment.'}</div>}
      <div className="notifs">
        {rows.map(a => (
          <div key={`${a.time}|${a.type}|${a.parkingId}`} className={'notif ' + (a.active ? tone(a.type) : 'ended')}>
            <div>
              <strong>{typeLabels[a.type] ?? a.type}</strong>
              {alertDetail(a.type, a.message) && <span>{a.message}</span>}
            </div>
            <div className="notif-side">
              <span className={'badge ' + (a.active ? tone(a.type) : 'off')}>{a.active ? 'Active' : 'Terminée'}</span>
              <small>{a.parkingId || '-'} · {fmtDate(a.time)}</small>
            </div>
          </div>
        ))}
      </div>
    </>
  );
}
