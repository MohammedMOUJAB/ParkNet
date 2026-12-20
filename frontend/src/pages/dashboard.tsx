import { useState } from 'react';
import { searchParkings } from '../api';
import type { ParkingInfo } from '../api';
import { useDebounced, usePolling } from '../hooks';
import { Icon, levelOf, statusLabels } from '../ui';
import { CountUp, Lane } from '../anim';

/** `parkings` : liste complète (indicateurs globaux et liste des villes). Les cartes viennent de la recherche. */
export function Dashboard({ parkings }: { parkings?: ParkingInfo[] }) {
  const [q, setQ] = useState('');
  const [city, setCity] = useState('');
  const [onlyAvailable, setOnlyAvailable] = useState(false);

  // Le filtrage est fait par le serveur (ParkingService.searchParkings) : une seule règle, côté service.
  const term = useDebounced(q.trim());
  const found = usePolling(() => searchParkings(term, city, onlyAvailable), [term, city, onlyAvailable]);

  const all = parkings ?? [];
  const online = all.filter(p => p.status !== 'INACTIF');
  const sum = (f: (p: ParkingInfo) => number) => online.reduce((a, p) => a + f(p), 0);
  const cities = [...new Set(all.map(p => p.city))].sort();
  const shown = found.data ?? [];
  const filtering = term !== '' || city !== '' || onlyAvailable;

  return (
    <>
      <header className="page-head">
        <h1>Tableau de bord</h1>
        <p>{online.length} parking{online.length > 1 ? 's' : ''} en ligne sur {all.length}</p>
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
          <input placeholder="Rechercher par identifiant, nom ou localisation…" value={q}
            onChange={e => setQ(e.target.value)} aria-label="Recherche" />
        </label>
        <select value={city} onChange={e => setCity(e.target.value)} aria-label="Ville">
          <option value="">Toutes les villes</option>
          {cities.map(c => <option key={c}>{c}</option>)}
        </select>
        <select value={onlyAvailable ? 'free' : ''} onChange={e => setOnlyAvailable(e.target.value === 'free')} aria-label="Disponibilité">
          <option value="">Toutes disponibilités</option>
          <option value="free">Avec places libres</option>
        </select>
        {filtering && (
          <button className="btn" onClick={() => { setQ(''); setCity(''); setOnlyAvailable(false); }}>Réinitialiser</button>
        )}
      </div>
      {found.error && !found.data && <div className="banner">{found.error}</div>}
      {found.data === undefined && !found.error && <div className="empty">Chargement des parkings…</div>}
      {found.data && shown.length === 0 && (
        <div className="empty">{filtering ? 'Aucun parking ne correspond à ces filtres.' : 'Aucun parking connu. Démarrez au moins un agent.'}</div>
      )}
      <div className="cards">
        {shown.map((p, idx) => {
          const lv = levelOf(p.status);
          return (
            <a key={p.parkingId} className={'card parking ' + lv} href={'#/parking/' + p.parkingId}
              style={{ ['--d' as string]: Math.min(idx, 8) * 90 + 'ms' }}>
              <div className="card-top">
                <div>
                  <small>{p.parkingId}</small>
                  <h3>{p.name}</h3>
                  <div className="loc"><Icon name="pin" size={15} />{p.city} · {p.address}</div>
                </div>
                <span className={'badge ' + lv}>{statusLabels[p.status]}</span>
              </div>
              <div className="big"><strong><CountUp value={p.availablePlaces} /></strong><span>places libres sur {p.totalPlaces}</span></div>
              <div className="bar"><i style={{ width: Math.min(100, p.occupancyRate) + '%' }} /></div>
              <div className="card-foot">
                <span>{p.occupiedPlaces} occupées</span><span>{p.reservedPlaces} réservées</span>
                <b><CountUp value={p.occupancyRate} decimals={1} suffix=" %" /></b>
              </div>
            </a>
          );
        })}
      </div>
    </>
  );
}
