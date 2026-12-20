import { useState } from 'react';
import type { ParkingInfo } from '../api';
import { Icon, levelOf, statusLabels } from '../ui';
import { CountUp, Lane } from '../anim';

export function Dashboard({ parkings: data }: { parkings?: ParkingInfo[] }) {
  const parkings = data ?? [];
  const [q, setQ] = useState('');
  const [city, setCity] = useState('');
  const [avail, setAvail] = useState('');

  const isOnline = (p: ParkingInfo) => p.status !== 'INACTIF';
  const online = parkings.filter(isOnline);
  const sum = (f: (p: ParkingInfo) => number) => online.reduce((a, p) => a + f(p), 0);
  const cities = [...new Set(parkings.map(p => p.city))].sort();
  const norm = (s: string) => s.toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '');
  const shown = parkings.filter(p =>
    (!q || norm(`${p.parkingId} ${p.name} ${p.city} ${p.address}`).includes(norm(q))) &&
    (!city || p.city === city) &&
    (!avail || (avail === 'free' ? isOnline(p) && p.availablePlaces > 0
      : avail === 'full' ? isOnline(p) && p.availablePlaces === 0 : !isOnline(p))));

  return (
    <>
      <header className="page-head">
        <h1>Tableau de bord</h1>
        <p>{online.length} parking{online.length > 1 ? 's' : ''} en ligne sur {parkings.length}</p>
      </header>
      <Lane rate={sum(p => p.totalPlaces) ? sum(p => p.totalPlaces - p.availablePlaces) * 100 / sum(p => p.totalPlaces) : 0} />
      <div className="kpis">
        <div className="kpi hero"><span>Places disponibles</span><strong><CountUp value={sum(p => p.availablePlaces)} /></strong></div>
        <div className="kpi"><span>Places au total</span><strong><CountUp value={sum(p => p.totalPlaces)} /></strong></div>
        <div className="kpi"><span>Places occupées</span><strong><CountUp value={sum(p => p.occupiedPlaces)} /></strong></div>
        <div className="kpi"><span>Places réservées</span><strong><CountUp value={sum(p => p.reservedPlaces)} /></strong></div>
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
        <div className="empty">{data === undefined ? 'Chargement des parkings…' : parkings.length ? 'Aucun parking ne correspond à ces filtres.' : 'Aucun parking connu. Démarrez au moins un agent.'}</div>
      )}
      <div className="cards">
        {shown.map((p, idx) => {
          const lv = levelOf(p.status);
          return (
            <a key={p.parkingId} className={'card parking ' + lv} href={'#/parking/' + encodeURIComponent(p.parkingId)} style={{ ['--d' as string]: idx * 90 + 'ms' }}>
              <div className="card-top">
                <div>
                  <small>{p.parkingId}</small>
                  <h3>{p.name}</h3>
                  <div className="loc"><Icon name="pin" size={15} />{p.city} · {p.address}</div>
                </div>
                <span className={'badge ' + lv}>{statusLabels[p.status]}</span>
              </div>
              <div className="big"><strong><CountUp value={p.availablePlaces} /></strong><span>places libres sur {p.totalPlaces}</span></div>
              <div className="bar"><i style={{ width: p.occupancyRate + '%' }} /></div>
              <div className="card-foot">
                <span>{p.occupiedPlaces} occupées</span><span>{p.reservedPlaces} réservées</span><b><CountUp value={p.occupancyRate} decimals={1} suffix=" %" /></b>
              </div>
            </a>
          );
        })}
      </div>
    </>
  );
}
