import { useCallback, useEffect, useRef, useState } from 'react';

/** Période d'actualisation automatique (cadrage, partie 1 : polling toutes les 2 s, pas de WebSocket). */
export const POLL_MS = 2000;

/**
 * Appelle `fetcher` tout de suite puis toutes les POLL_MS ms.
 * - Une réponse arrivée en retard (requête plus ancienne que la dernière lancée) est ignorée.
 * - En cas d'erreur, on garde les dernières données connues et on expose le message.
 * - L'onglet masqué ne consomme rien ; au retour, une actualisation est faite aussitôt.
 */
export function usePolling<T>(fetcher: () => Promise<T>, deps: unknown[] = []) {
  const [data, setData] = useState<T | undefined>(undefined);
  const [error, setError] = useState('');
  const latest = useRef(fetcher);
  latest.current = fetcher;
  const seq = useRef(0);

  const reload = useCallback(async () => {
    const mine = ++seq.current;
    try {
      const d = await latest.current();
      if (mine === seq.current) { setData(d); setError(''); }
    } catch (e) {
      if (mine === seq.current) setError((e as Error).message);
    }
  }, []);

  useEffect(() => {
    reload();
    const tick = setInterval(() => { if (!document.hidden) reload(); }, POLL_MS);
    const onVisible = () => { if (!document.hidden) reload(); };
    document.addEventListener('visibilitychange', onVisible);
    return () => {
      clearInterval(tick);
      document.removeEventListener('visibilitychange', onVisible);
      seq.current++; // invalide une requête encore en vol
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [reload, ...deps]);

  return { data, error, reload };
}

/** Valeur retardée : évite une requête à chaque frappe dans un champ de recherche. */
export function useDebounced<T>(value: T, ms = 250): T {
  const [v, setV] = useState(value);
  useEffect(() => {
    const t = setTimeout(() => setV(value), ms);
    return () => clearTimeout(t);
  }, [value, ms]);
  return v;
}
