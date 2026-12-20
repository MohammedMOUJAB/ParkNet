import { useState } from 'react';
import type { FormEvent } from 'react';
import { login, register } from '../api';
import type { Session } from '../api';
import { Car } from '../anim';

export function Login({ onLogin }: { onLogin: (s: Session) => void }) {
  const [signup, setSignup] = useState(false);
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true); setError('');
    try {
      // L'inscription renvoie directement la session : pas de seconde connexion
      onLogin(signup ? await register(username, password) : await login(username, password));
    } catch (err) {
      setError((err as Error).message);
      setBusy(false);
    }
  }

  return (
    <div className="login">
      <section className="login-hero">
        {Array.from({ length: 14 }, (_, i) => <i key={i} className="bubble" style={{ ['--i' as string]: i }} />)}
        <div className="road" aria-hidden="true">
          <Car className="d0" /><Car className="d1" /><Car className="d2" /><div className="road-line" />
        </div>
        <div className="hero-logo"><i className="ring" /><i className="ring r2" /><img src="/logo.png" alt="Logo ParkNet" /></div>
        <h1>Park<b>Net</b></h1>
        <p>Vos parkings, vos places et vos réservations, suivis en temps réel.</p>
        <ul>
          <li>Disponibilité place par place</li>
          <li>Réservation sans conflit</li>
          <li>Alertes et détection des pannes</li>
        </ul>
      </section>
      <section className="login-form">
        <form onSubmit={submit}>
          <h2>{signup ? 'Créer un compte' : 'Connexion'}</h2>
          <label>Identifiant
            <input value={username} onChange={e => setUsername(e.target.value)} autoFocus required autoComplete="username" />
          </label>
          <label>Mot de passe
            <input type="password" value={password} onChange={e => setPassword(e.target.value)} required
              minLength={signup ? 6 : 1} autoComplete={signup ? 'new-password' : 'current-password'} />
          </label>
          {error && <div className="form-error">{error}</div>}
          <button className="btn primary wide" disabled={busy}>{signup ? 'Créer mon compte' : 'Se connecter'}</button>
          <button type="button" className="btn link" onClick={() => { setSignup(!signup); setError(''); }}>
            {signup ? 'J’ai déjà un compte' : 'Pas encore de compte ? S’inscrire'}
          </button>
          {!signup && <p className="hint">Comptes de démonstration : <code>admin / admin123</code> · <code>user / user123</code></p>}
        </form>
      </section>
    </div>
  );
}
