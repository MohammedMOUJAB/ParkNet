import type { Instant, ParkingInfo, ParkingStatus } from './api';

// ---------------------------------------------------------------- dessins

/** Voiture vue de dessus, garée dans une place du plan. */
export function Car({ color }: { color: string }) {
  return (
    <svg viewBox="0 0 30 56" aria-hidden="true">
      <rect x="3" y="1" width="24" height="54" rx="9" fill={color} />
      <path d="M6 17Q15 12 24 17L22 24H8Z" fill="#e8ecef" />
      <path d="M8 39H22L23 45Q15 48 7 45Z" fill="#e8ecef" />
      <path d="M1 20h3v5H1zM26 20h3v5h-3z" fill={color} />
    </svg>
  );
}

/** Immatriculation dessinée comme une plaque : 12345-A-6 donne trois cases. */
export function Plate({ value }: { value: string }) {
  const parts = value.split('-').map(s => s.trim());
  return (
    <span className="plate">
      {(parts.length === 3 && parts.every(Boolean) ? parts : [value]).map((s, i) => <bdi key={i}>{s}</bdi>)}
    </span>
  );
}

// ---------------------------------------------------------------- dates

const toDate = (t: Instant) => new Date(t);

export function fmtDate(t: Instant): string {
  const d = toDate(t);
  return isNaN(d.getTime()) ? String(t)
    : d.toLocaleString('fr-FR', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit' });
}

export function fmtTime(t: Instant): string {
  const d = toDate(t);
  return isNaN(d.getTime()) ? String(t) : d.toLocaleTimeString('fr-FR');
}

/** « 10:11 » si c'est aujourd'hui, sinon « 21/12 à 18:20 ». */
export function fmtShort(t: Instant): string {
  const d = toDate(t);
  if (isNaN(d.getTime())) return String(t);
  const time = d.toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' });
  return d.toDateString() === new Date().toDateString() ? time
    : d.toLocaleDateString('fr-FR', { day: '2-digit', month: '2-digit' }) + ' à ' + time;
}

/** Pour trier : les dates illisibles passent en dernier. */
export const timeValue = (t: Instant) => { const v = toDate(t).getTime(); return isNaN(v) ? 0 : v; };

// ---------------------------------------------------------------- libellés (valeurs figées du README, partie 3)

/** « ParkNet Maarif » devient « Maarif » : le nom de l'application est déjà dans l'en-tête. */
export const shortName = (p: ParkingInfo) => p.name.replace(/^ParkNet\s+/i, '') || p.name;

export const plural = (n: number, word: string) => `${n} ${word}${n > 1 ? 's' : ''}`;

/** Précision affichée à côté d'un parking ; rien quand tout va bien. */
export const statusNotes: Record<ParkingStatus, string> = {
  EN_LIGNE: '', COMPLET: 'complet', ALERTE_SEUIL: 'seuil d’alerte dépassé', INACTIF: 'hors service',
};

/** Niveau visuel d'un parking : ok / warn / danger / off. */
export function levelOf(status: ParkingStatus): 'ok' | 'warn' | 'danger' | 'off' {
  switch (status) {
    case 'INACTIF': return 'off';
    case 'COMPLET': return 'danger';
    case 'ALERTE_SEUIL': return 'warn';
    default: return 'ok';
  }
}

export const typeLabels: Record<string, string> = {
  ENTREE: 'Entrée', SORTIE: 'Sortie', RESERVATION: 'Réservation', ARRIVEE: 'Arrivée',
  ANNULATION: 'Annulation', LIBERATION: 'Libération', EXPIRATION: 'Réservation expirée',
  ALERTE_SEUIL: 'Alerte de seuil', ALERTE_SEUIL_LEVEE: 'Fin d’alerte de seuil', SEUIL_MODIFIE: 'Seuil modifié',
  COMPLET: 'Parking complet', PLACES_DISPONIBLES: 'Places de nouveau disponibles',
  ANOMALIE: 'Anomalie capteur', AGENT_INACTIF: 'Agent inactif', AGENT_RECONNECTE: 'Agent reconnecté',
  CONNEXION: 'Connexion', PARAMETRE_MODIFIE: 'Réglage modifié',
};

/** Types d'historique (enum HistoryType du serveur), dans l'ordre du filtre de la page Historique. */
export const historyTypes = Object.keys(typeLabels);

/** Le message d'une alerte répète parfois le libellé de son type : on évite le doublon à l'écran. */
export function alertDetail(type: string, message: string): string {
  const label = typeLabels[type] ?? type;
  const rest = message.startsWith(label) ? message.slice(label.length).replace(/^\s*:\s*/, '') : message;
  return rest.charAt(0).toUpperCase() + rest.slice(1);
}
