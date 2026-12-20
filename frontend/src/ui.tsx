import { useEffect } from 'react';
import type { ReactNode } from 'react';
import type { Instant, ParkingStatus } from './api';

const paths: Record<string, string> = {
  dashboard: 'M3 3h8v8H3zM13 3h8v5h-8zM13 10h8v11h-8zM3 13h8v8H3z',
  ticket: 'M3 7a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v3a2 2 0 0 0 0 4v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-3a2 2 0 0 0 0-4zM14 5v14',
  bell: 'M6 9a6 6 0 0 1 12 0c0 6 2 7 2 7H4s2-1 2-7M10 20a2 2 0 0 0 4 0',
  settings: 'M4 7h10M18 7h2M16 5v4M4 17h2M10 17h10M8 15v4',
  logout: 'M10 4H5v16h5M15 8l4 4-4 4M19 12H9',
  search: 'M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM20 20l-4-4',
  pin: 'M12 21s7-6 7-12a7 7 0 0 0-14 0c0 6 7 12 7 12zM12 11.5a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5z',
  back: 'M19 12H5M11 6l-6 6 6 6',
  download: 'M12 3v12M7 10l5 5 5-5M4 21h16',
};

export function Icon({ name, size = 20 }: { name: string; size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor"
      strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d={paths[name]} />
    </svg>
  );
}

export function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') onClose(); };
    addEventListener('keydown', onKey);
    return () => removeEventListener('keydown', onKey);
  }, [onClose]);
  return (
    <div className="modal-back" onClick={onClose}>
      <div className="modal" role="dialog" aria-modal="true" aria-label={title} onClick={e => e.stopPropagation()}>
        <div className="modal-head">
          <h3>{title}</h3>
          <button className="icon-btn" onClick={onClose} aria-label="Fermer">×</button>
        </div>
        {children}
      </div>
    </div>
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

/** Pour trier : les dates illisibles passent en dernier. */
export const timeValue = (t: Instant) => { const v = toDate(t).getTime(); return isNaN(v) ? 0 : v; };

// ---------------------------------------------------------------- libellés (valeurs figées du README §3)

export const statusLabels: Record<ParkingStatus, string> = {
  EN_LIGNE: 'En ligne', COMPLET: 'Complet', ALERTE_SEUIL: 'Alerte seuil', INACTIF: 'Agent inactif',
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
export const alertDetail = (type: string, message: string) =>
  message && message !== (typeLabels[type] ?? type) ? message : '';

export function tone(type: string): 'danger' | 'warn' | 'ok' | 'info' {
  if (['COMPLET', 'AGENT_INACTIF', 'ANOMALIE'].includes(type)) return 'danger';
  if (type === 'ALERTE_SEUIL') return 'warn';
  if (['AGENT_RECONNECTE', 'SORTIE'].includes(type)) return 'ok';
  return 'info';
}
