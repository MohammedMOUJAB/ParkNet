import { useState } from 'react';
import type { FormEvent } from 'react';
import { login, register } from '../api';
import type { Session } from '../api';
import { Car } from '../anim';

export function Login({ onLogin }: { onLogin: (s: Session) => void }) {
  const [signup, setSignup] = useState(false);
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  function switchMode() {
    setSignup(!signup);
    setPassword(''); setConfirm(''); setError('');
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (signup && password !== confirm) { setError('Les deux mots de passe ne sont pas identiques'); return; }
    setBusy(true); setError('');
    try {
      onLogin(await (signup ? register : login)(username.trim(), password));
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
            <input value={username} onChange={e => setUsername(e.target.value)} autoFocus required
              pattern={signup ? '[A-Za-z0-9._\\-]{3,30}' : undefined}
              title={signup ? '3 à 30 caractères : lettres, chiffres, point, tiret ou souligné' : undefined}
              autoComplete="username" />
          </label>
          <label>Mot de passe
            <input type="password" value={password} onChange={e => setPassword(e.target.value)} required
              minLength={signup ? 6 : undefined} autoComplete={signup ? 'new-password' : 'current-password'} />
          </label>
          {signup && (
            <label>Confirmer le mot de passe
              <input type="password" value={confirm} onChange={e => setConfirm(e.target.value)} required
                minLength={6} autoComplete="new-password" />
            </label>
          )}
          {error && <div className="form-error" role="alert">{error}</div>}
          <button className="btn primary wide" disabled={busy}>
            {busy ? (signup ? 'Création…' : 'Connexion…') : signup ? 'Créer mon compte' : 'Se connecter'}
          </button>
          <p className="switch">
            {signup ? 'Vous avez déjà un compte ?' : 'Pas encore de compte ?'}{' '}
            <button type="button" className="btn link" onClick={switchMode}>
              {signup ? 'Se connecter' : 'Créer un compte'}
            </button>
          </p>
          {signup
            ? <p className="hint">Identifiant de 3 à 30 caractères, mot de passe d’au moins 6 caractères.</p>
            : <p className="hint">Comptes de démonstration : <code>admin / admin123</code> · <code>user / user123</code></p>}
        </form>
      </section>
    </div>
  );
}
