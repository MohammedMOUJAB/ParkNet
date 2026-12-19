import { useEffect, useState } from 'react';
import { api, download } from '../api';
import type { HistoryEntry, Parking } from '../api';
import { Icon, fmtDate, tone, typeLabels } from '../ui';

export function History({ parkings }: { parkings: Parking[] }) {
  const [rows, setRows] = useState<HistoryEntry[]>([]);
  const [type, setType] = useState('');
  const [parking, setParking] = useState('');
  const [error, setError] = useState('');

  useEffect(() => {
    let alive = true;
    const load = () => api<HistoryEntry[]>('admin/history?' + new URLSearchParams({ type, parkingId: parking }))
      .then(r => { if (alive) { setRows(r); setError(''); } })
      .catch(e => { if (alive) setError(e.message); });
    load();
    const t = setInterval(load, 4000);
    return () => { alive = false; clearInterval(t); };
  }, [type, parking]);

  return (
    <>
      <header className="page-head row">
        <div><h1>Historique</h1><p>Entrées, sorties, réservations et événements (500 lignes les plus récentes).</p></div>
        <button className="btn primary" onClick={() => download('admin/export/history', 'parknet-historique.csv').catch(e => setError(e.message))}>
          <Icon name="download" size={18} />Exporter en CSV
        </button>
      </header>
      <div className="filters">
        <select value={type} onChange={e => setType(e.target.value)} aria-label="Type">
          <option value="">Tous les types</option>
          {Object.entries(typeLabels).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
        <select value={parking} onChange={e => setParking(e.target.value)} aria-label="Parking">
          <option value="">Tous les parkings</option>
          {parkings.map(p => <option key={p.id} value={p.id}>{p.name}</option>)}
        </select>
      </div>
      {error && <div className="banner">{error}</div>}
      {rows.length === 0 ? <div className="empty">Aucune opération enregistrée.</div> : (
        <div className="table-wrap"><table>
          <thead><tr><th>Date</th><th>Type</th><th>Parking</th><th>Utilisateur</th><th>Détail</th></tr></thead>
          <tbody>{rows.map((h, i) => (
            <tr key={h.time + '-' + i}>
              <td className="nowrap">{fmtDate(h.time)}</td>
              <td><span className={'badge ' + tone(h.type)}>{typeLabels[h.type] ?? h.type}</span></td>
              <td>{h.parkingId || '-'}</td><td>{h.username || '-'}</td><td>{h.message}</td>
            </tr>
          ))}</tbody>
        </table></div>
      )}
    </>
  );
}
