import { useState } from 'react';
import type { FormEvent } from 'react';
import { login, register } from '../api';
import type { Session } from '../api';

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
    <main className="entry">
      <section className="board">
        <img src="/logo-blanc.png" alt="" />
        <h1>ParkNet</h1>
        <p>Vos parkings et vos places, en temps réel</p>
      </section>
      <section className="ticket">
        <h2>{signup ? 'Créer un compte' : 'Connexion'}</h2>
        <form onSubmit={submit}>
          <label>Identifiant
            <input value={username} onChange={e => setUsername(e.target.value)} autoFocus required autoComplete="username" />
          </label>
          <label>Mot de passe
            <input type="password" value={password} onChange={e => setPassword(e.target.value)} required
              minLength={signup ? 6 : 1} autoComplete={signup ? 'new-password' : 'current-password'} />
          </label>
          {error && <p className="error" role="alert">{error}</p>}
          <button className="btn wide" disabled={busy}>{signup ? 'Créer mon compte' : 'Se connecter'}</button>
          <button type="button" className="link" onClick={() => { setSignup(!signup); setError(''); }}>
            {signup ? 'J’ai déjà un compte' : 'Pas encore de compte ? S’inscrire'}
          </button>
          {!signup && <p className="note">Comptes de démonstration : admin / admin123 et user / user123</p>}
        </form>
      </section>
    </main>
  );
}
