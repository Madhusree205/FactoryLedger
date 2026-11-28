import React, { useState } from 'react';
import { api, setSession } from '../api.js';
import { Field } from '../ui.jsx';

export default function Login({ onLogin }) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function submit(e) {
    e.preventDefault();
    setBusy(true); setError('');
    try {
      const r = await api.post('/auth/login', { username, password });
      setSession(r.token, r.user);
      onLogin(r.user);
    } catch (err) {
      setError(err.message === 'Failed to fetch' ? 'Cannot reach the server. Check your connection.' : err.message);
    } finally { setBusy(false); }
  }

  return (
    <div className="login-page">
      <div className="login-card">
        <div className="login-brand">
          <div className="login-logo">FL</div>
          <h1 className="login-title">FactoryLedger</h1>
          <p className="login-sub">Order to accounts</p>
        </div>
        <form onSubmit={submit}>
          <Field label="Username">
            <input value={username} onChange={(e) => setUsername(e.target.value)} autoCapitalize="none" autoComplete="username" autoFocus required />
          </Field>
          <Field label="Password">
            <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" required />
          </Field>
          {error && <div className="notice bad" role="alert" style={{ marginTop: '.75rem' }}>{error}</div>}
          <button className="primary big" disabled={busy} style={{ marginTop: '1.25rem' }}>
            {busy ? 'Signing in...' : 'Sign in'}
          </button>
        </form>
      </div>
    </div>
  );
}
