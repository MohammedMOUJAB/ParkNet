import type { Notif } from '../api';
import { fmtDate, tone, typeLabels } from '../ui';

export function Notifications({ notifs }: { notifs: Notif[] }) {
  return (
    <>
      <header className="page-head">
        <h1>Notifications</h1>
        <p>Parkings complets, agents inactifs, anomalies et alertes de seuil.</p>
      </header>
      {notifs.length === 0 && <div className="empty">Aucune notification pour le moment.</div>}
      <div className="notifs">
        {notifs.map(n => (
          <div key={n.id} className={'notif ' + tone(n.type)}>
            <div><strong>{typeLabels[n.type] ?? n.type}</strong><span>{n.message}</span></div>
            <small>{n.parkingId} · {fmtDate(n.time)}</small>
          </div>
        ))}
      </div>
    </>
  );
}
