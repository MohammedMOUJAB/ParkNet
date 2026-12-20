import { useEffect, useRef, useState } from 'react';

const reduced = () => typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches;

/** Nombre qui « roule » vers sa nouvelle valeur à chaque changement. */
export function CountUp({ value, decimals = 0, suffix = '' }: { value: number; decimals?: number; suffix?: string }) {
  const [shown, setShown] = useState(reduced() ? value : 0);
  const from = useRef(reduced() ? value : 0);
  useEffect(() => {
    if (reduced()) { setShown(value); return; }
    const start = performance.now(), a = from.current, dur = 700;
    let raf = 0;
    const step = (t: number) => {
      const k = Math.min(1, (t - start) / dur), e = 1 - Math.pow(1 - k, 3);
      const v = a + (value - a) * e;
      from.current = v;
      setShown(v);
      if (k < 1) raf = requestAnimationFrame(step);
    };
    raf = requestAnimationFrame(step);
    return () => cancelAnimationFrame(raf);
  }, [value]);
  return <>{shown.toFixed(decimals)}{suffix}</>;
}

export function Car({ className = '' }: { className?: string }) {
  return (
    <svg className={'car ' + className} viewBox="0 0 64 28" aria-hidden="true">
      <path d="M3 21v-6c0-2 1-3.2 3-3.7l9-1.8 6.5-6c1-.9 2-1.5 3.5-1.5h13c1.5 0 2.6.6 3.6 1.6l5 5.6 7 1.5c2 .5 3 1.6 3 3.6v7H3z" fill="currentColor" />
      <path d="M24 6.5h12.5l4 5H20.5z" fill="rgba(255,255,255,.55)" />
      <circle className="wheel" cx="17" cy="22" r="5" fill="#001330" stroke="#fff" strokeWidth="1.5" />
      <circle className="wheel" cx="47" cy="22" r="5" fill="#001330" stroke="#fff" strokeWidth="1.5" />
      <rect x="58" y="14" width="5" height="3" rx="1.5" fill="#ffe9a3" />
    </svg>
  );
}

/** Route décorative : le nombre de voitures suit le taux d'occupation. */
export function Lane({ rate }: { rate: number }) {
  const n = Math.max(1, Math.min(7, Math.round(rate / 14) + 1));
  return (
    <div className="lane" aria-hidden="true">
      {Array.from({ length: n }, (_, i) => (
        <Car key={i} className={'c' + (i % 4)} />
      ))}
      <div className="lane-line" />
    </div>
  );
}
