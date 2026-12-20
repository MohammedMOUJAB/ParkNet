import { useState } from 'react';
import type { Parking } from '../api';
import { Icon, level } from '../ui';
import { CountUp, Lane } from '../anim';

export function Dashboard({ parkings }: { parkings: Parking[] }) {
  const [q, setQ] = useState('');
  const [city, setCity] = useState('');
  const [avail, setAvail] = useState('');

  const online = parkings.filter(p => p.online);
  const sum = (f: (p: Parking) => number) => online.reduce((a, p) => a + f(p), 0);
  const cities = [...new Set(parkings.map(p => p.city))].sort();
  const norm = (s: string) => s.toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '');
  const shown = parkings.filter(p =>
    (!q || norm(`${p.id} ${p.name} ${p.city} ${p.address}`).includes(norm(q))) &&
    (!city || p.city === city) &&
    (!avail || (avail === 'free' ? p.online && p.available > 0 : avail === 'full' ? p.online && p.available === 0 : !p.online)));

  return (
    <>
      <header className="page-head">
        <h1>Tableau de bord</h1>
        <p>{online.length} parking{online.length > 1 ? 's' : ''} en ligne sur {parkings.length}</p>
      </header>
      <Lane rate={sum(p => p.total) ? sum(p => p.total - p.available) * 100 / sum(p => p.total) : 0} />
      <div className="kpis">
        <div className="kpi hero"><span>Places disponibles</span><strong><CountUp value={sum(p => p.available)} /></strong></div>
        <div className="kpi"><span>Places au total</span><strong><CountUp value={sum(p => p.total)} /></strong></div>
        <div className="kpi"><span>Places occupées</span><strong><CountUp value={sum(p => p.occupied)} /></strong></div>
        <div className="kpi"><span>Places réservées</span><strong><CountUp value={sum(p => p.reserved)} /></strong></div>
      </div>
      <div className="filters">
        <label className="search"><Icon name="search" size={18} />
          <input placeholder="Rechercher par identifiant, nom, localisation…" value={q} onChange={e => setQ(e.target.value)} />
        </label>
        <select value={city} onChange={e => setCity(e.target.value)} aria-label="Ville">
          <option value="">Toutes les villes</option>
          {cities.map(c => <option key={c}>{c}</option>)}
        </select>
        <select value={avail} onChange={e => setAvail(e.target.value)} aria-label="Disponibilité">
          <option value="">Toutes disponibilités</option>
          <option value="free">Avec places libres</option>
          <option value="full">Complets</option>
          <option value="offline">Indisponibles</option>
        </select>
      </div>
      {shown.length === 0 && (
        <div className="empty">{parkings.length ? 'Aucun parking ne correspond à ces filtres.' : 'Aucun parking connu. Démarrez au moins un agent.'}</div>
      )}
      <div className="cards">
        {shown.map((p, idx) => {
          const lv = !p.online ? 'off' : level(p.occupancyRate, p.threshold);
          return (
            <a key={p.id} className={'card parking ' + lv} href={'#/parking/' + p.id} style={{ ['--d' as string]: idx * 90 + 'ms' }}>
              <div className="card-top">
                <div>
                  <small>{p.id}</small>
                  <h3>{p.name}</h3>
                  <div className="loc"><Icon name="pin" size={15} />{p.city} · {p.address}</div>
                </div>
                <span className={'badge ' + lv}>
                  {!p.online ? 'Agent inactif' : p.available === 0 ? 'Complet' : lv === 'warn' ? 'Presque complet' : 'Disponible'}
                </span>
              </div>
              <div className="big"><strong><CountUp value={p.available} /></strong><span>places libres sur {p.total}</span></div>
              <div className="bar"><i style={{ width: p.occupancyRate + '%' }} /></div>
              <div className="card-foot">
                <span>{p.occupied} occupées</span><span>{p.reserved} réservées</span><b><CountUp value={p.occupancyRate} decimals={1} suffix=" %" /></b>
              </div>
            </a>
          );
        })}
      </div>
    </>
  );
}
