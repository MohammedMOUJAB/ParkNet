import type { ReactNode } from 'react';

const paths: Record<string, string> = {
  dashboard: 'M3 3h8v8H3zM13 3h8v5h-8zM13 10h8v11h-8zM3 13h8v8H3z',
  ticket: 'M3 7a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v3a2 2 0 0 0 0 4v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-3a2 2 0 0 0 0-4zM14 5v14',
  bell: 'M6 9a6 6 0 0 1 12 0c0 6 2 7 2 7H4s2-1 2-7M10 20a2 2 0 0 0 4 0',
  history: 'M3 12a9 9 0 1 0 3-6.7L3 8M3 3v5h5M12 7v5l4 2',
  chart: 'M4 20V10M10 20V4M16 20v-7M2 20h20',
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
  return (
    <div className="modal-back" onClick={onClose}>
      <div className="modal" role="dialog" aria-label={title} onClick={e => e.stopPropagation()}>
        <div className="modal-head">
          <h3>{title}</h3>
          <button className="icon-btn" onClick={onClose} aria-label="Fermer">×</button>
        </div>
        {children}
      </div>
    </div>
  );
}

export const fmtDate = (t: number) =>
  new Date(t).toLocaleString('fr-FR', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit' });

export const typeLabels: Record<string, string> = {
  ENTRY: 'Entrée', EXIT: 'Sortie', FULL: 'Parking complet', SPACE_AVAILABLE: 'Places disponibles',
  ANOMALY: 'Anomalie', AGENT_OFFLINE: 'Agent inactif', AGENT_ONLINE: 'Agent en ligne',
  AGENT_REGISTERED: 'Agent enregistré', THRESHOLD: 'Alerte de seuil', THRESHOLD_CLEARED: 'Fin d’alerte',
  RESERVATION: 'Réservation', CANCELLATION: 'Annulation', CHECK_IN: 'Arrivée', RELEASE: 'Libération',
  EXPIRATION: 'Expiration', CONFIG: 'Configuration', OTHER: 'Autre',
};

export function tone(type: string) {
  if (['FULL', 'AGENT_OFFLINE', 'ANOMALY'].includes(type)) return 'danger';
  if (type === 'THRESHOLD') return 'warn';
  if (['SPACE_AVAILABLE', 'AGENT_ONLINE', 'THRESHOLD_CLEARED'].includes(type)) return 'ok';
  return 'info';
}

export function level(rate: number, threshold: number) {
  return rate >= 100 ? 'danger' : rate >= threshold ? 'warn' : 'ok';
}
