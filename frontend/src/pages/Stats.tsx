import { useState } from 'react';
import { download } from '../api';
import type { Parking } from '../api';
import { Icon, level } from '../ui';
import { CountUp } from '../anim';

export function Stats({ parkings }: { parkings: Parking[] }) {
  const [error, setError] = useState('');
  const online = parkings.filter(p => p.online);
  const total = online.reduce((a, p) => a + p.total, 0);
  const free = online.reduce((a, p) => a + p.available, 0);
  const reserved = online.reduce((a, p) => a + p.reserved, 0);
  const rate = total ? (total - free) * 100 / total : 0;
  const pct = (n: number) => (total ? n * 100 / total : 0);
  const a = pct(total - free - reserved), b = a + pct(reserved);

  return (
    <>
      <header className="page-head row">
        <div><h1>Statistiques</h1><p>Calculées en direct sur les parkings en ligne.</p></div>
        <button className="btn primary" onClick={() => download('admin/export/stats', 'parknet-statistiques.csv').catch(e => setError(e.message))}>
          <Icon name="download" size={18} />Exporter en CSV
        </button>
      </header>
      {error && <div className="banner">{error}</div>}
      <div className="stats">
        <div className="card donut-card">
          <h3>Occupation globale</h3>
          <div className="donut" style={total ? { ['--a' as string]: a + '%', ['--b' as string]: b + '%' } : { background: 'var(--line)' }}>
            <div><strong><CountUp value={rate} decimals={1} suffix=" %" /></strong><span>d’occupation</span></div>
          </div>
          <div className="legend col">
            <span><i className="place O" />Occupées : {total - free - reserved}</span>
            <span><i className="place R" />Réservées : {reserved}</span>
            <span><i className="place F" />Libres : {free}</span>
          </div>
        </div>
        <div className="card">
          <h3>Taux d’occupation par parking</h3>
          {parkings.map(p => (
            <div key={p.id} className="stat-row">
              <div className="stat-label"><span>{p.name}</span><b>{p.online ? p.occupancyRate.toFixed(1) + ' %' : 'inactif'}</b></div>
              <div className={'bar tall ' + (p.online ? level(p.occupancyRate, p.threshold) : 'off')}>
                <i style={{ width: (p.online ? p.occupancyRate : 0) + '%' }} />
                <em style={{ left: p.threshold + '%' }} title={'Seuil : ' + p.threshold + ' %'} />
              </div>
            </div>
          ))}
          <p className="muted">Le trait vertical indique le seuil d’alerte de chaque parking.</p>
        </div>
      </div>
    </>
  );
}
