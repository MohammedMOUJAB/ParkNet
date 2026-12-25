import { useState } from 'react';
import type { ParkingInfo, Reservation, Session } from '../api';
import { levelOf, plural, shortName, statusNotes } from '../ui';
import { ParkingDetail } from './parking-detail';

const isOnline = (p: ParkingInfo) => p.status !== 'INACTIF';
const counts = (p: ParkingInfo) => [plural(p.totalPlaces, 'place'), plural(p.occupiedPlaces, 'occupée'), p.reservedPlaces > 0 && plural(p.reservedPlaces, 'réservée')].filter(Boolean).join(', ');
const norm = (s: string) => s.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '');

/** Page Parkings : le panneau avec tous les parkings, puis le plan du parking choisi (#/parking/ID). */
export function Dashboard({ parkings: data, chosen, reservations, session, refresh }:
  { parkings?: ParkingInfo[]; chosen: string; reservations: Reservation[]; session: Session; refresh: () => void }) {
  const parkings = data ?? [];
  const [q, setQ] = useState('');
  const [city, setCity] = useState('');
  const [avail, setAvail] = useState('');

  const online = parkings.filter(isOnline);
  const sum = (f: (p: ParkingInfo) => number) => online.reduce((a, p) => a + f(p), 0);
  const cities = [...new Set(parkings.map(p => p.city))].sort();
  const shown = parkings.filter(p =>
    (!q || norm(`${p.parkingId} ${p.name} ${p.city} ${p.address}`).includes(norm(q))) &&
    (!city || p.city === city) &&
    (!avail || (avail === 'free' ? isOnline(p) && p.availablePlaces > 0
      : avail === 'full' ? isOnline(p) && p.availablePlaces === 0 : !isOnline(p))));
  const filtering = Boolean(q || city || avail);

  // Sans choix (ou si les filtres cachent le parking choisi), on montre le premier de la liste.
  const current = chosen && (!filtering || shown.some(p => p.parkingId === chosen)) ? chosen : shown[0]?.parkingId;

  return (
    <>
      <section>
        <div className="filters">
          <input type="search" placeholder="Rechercher un nom, une adresse, un identifiant" aria-label="Rechercher un parking"
            value={q} onChange={e => setQ(e.target.value)} />
          <select value={city} onChange={e => setCity(e.target.value)} aria-label="Ville">
            <option value="">Toutes les villes</option>
            {cities.map(c => <option key={c}>{c}</option>)}
          </select>
          <select value={avail} onChange={e => setAvail(e.target.value)} aria-label="Disponibilité">
            <option value="">Toutes disponibilités</option>
            <option value="free">Avec places libres</option>
            <option value="full">Complets</option>
            <option value="offline">Hors service</option>
          </select>
        </div>
        <nav className="board" aria-label="Parkings">
          <h2>
            <span>Parkings{online.length < parkings.length && ` (${online.length} en service sur ${parkings.length})`}</span>
            <span>{parkings.length > 0 ? `${plural(sum(p => p.availablePlaces), 'place')} ${sum(p => p.availablePlaces) > 1 ? 'libres' : 'libre'} sur ${sum(p => p.totalPlaces)}` : 'places libres'}</span>
          </h2>
          <div className="rows">
            {shown.map(p => (
              <a key={p.parkingId} href={'#/parking/' + encodeURIComponent(p.parkingId)} aria-current={p.parkingId === current || undefined}
                className={`row ${levelOf(p.status)}${p.parkingId === current ? ' on' : ''}`}>
                <i>P</i>
                <span>{p.city}
                  <small>{[shortName(p), counts(p), statusNotes[p.status]].filter(Boolean).join(' · ')}</small>
                </span>
                <b>{isOnline(p) ? p.availablePlaces : '–'}</b>
              </a>
            ))}
            {shown.length === 0 && (
              <p className="row-empty">{data === undefined ? 'Chargement des parkings…'
                : parkings.length ? 'Aucun parking ne correspond à cette recherche.' : 'Aucun parking connu. Démarrez au moins un agent.'}</p>
            )}
          </div>
        </nav>
      </section>
      {current && (
        <ParkingDetail key={current} parkingId={current} info={parkings.find(p => p.parkingId === current)}
          reservations={reservations} session={session} refresh={refresh} />
      )}
    </>
  );
}
