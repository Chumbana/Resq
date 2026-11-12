import { useContext, useState } from 'react';
import { api, DEMO_MODE } from '../api';
import { Ctx } from '../ctx';
import { Seg } from '../ui';

export default function Auth({ onSession }) {
  const { toast } = useContext(Ctx);
  const [mode, setMode] = useState('login');
  const [f, setF] = useState({ name: '', email: '', password: '', role: 'user', org_name: '' });
  const [busy, setBusy] = useState(false);
  const set = (k) => (e) => setF({ ...f, [k]: e.target.value });
  const reg = mode === 'register';
  const ngoReg = reg && f.role === 'ngo';

  function setEmail(e) {
    setF({ ...f, email: e.target.value });
  }

  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    try {
      const body = reg
        ? {
            name: f.name.trim(),
            email: f.email.trim(),
            role: f.role.toLowerCase(),
            org_name: f.org_name.trim(),
            password: f.password,
          }
        : { email: f.email.trim(), password: f.password };
      onSession(await api(reg ? '/auth/register' : '/auth/login', 'POST', body));
    } catch (err) {
      toast(err.message);
    } finally {
      setBusy(false);
    }
  }
  const demo = (email, password) => setF({ ...f, email, password });

  return (
    <main className="auth-layout">
      <div className="hero auth-hero">
        <div className="auth-brand">
          <span className="auth-brand-mark" aria-hidden="true">
            <svg viewBox="0 0 40 40" focusable="false">
              <path d="M20 3 34 8v11c0 9-5.8 15-14 19C11.8 34 6 28 6 19V8l14-5Z" fill="none" stroke="currentColor" strokeWidth="2.5" />
              <path d="M12 20h16M20 12v16" stroke="currentColor" strokeWidth="3" strokeLinecap="round" />
              <circle cx="31" cy="9" r="3" fill="var(--o)" />
            </svg>
          </span>
          <div>
            <span className="auth-eyebrow">COMMUNITY RELIEF NETWORK</span>
            <h2>ResQ Network</h2>
          </div>
        </div>
        <p style={{ marginTop: 14, fontSize: 20, fontWeight: 700 }}>Together, we respond faster.</p>
        <p style={{ fontSize: 12, opacity: 0.85, marginTop: 6 }}>Connecting affected communities, relief organizations and emergency coordinators.</p>
        {DEMO_MODE && <p className="preview-note">FRONTEND PREVIEW · Backend is disconnected</p>}
      </div>
      <div className="tabs" style={{ margin: 0 }}>
        <button className={reg ? '' : 'on'} onClick={() => setMode('login')}>Sign in</button>
        <button className={reg ? 'on' : ''} onClick={() => setMode('register')}>Register</button>
      </div>
      <form onSubmit={submit}>
        {reg && (
          <>
            <label>Full name</label><input value={f.name} onChange={set('name')} required />
            <label>Account type</label>
            <Seg options={['user', 'ngo']} value={f.role} onChange={(role) => setF({ ...f, role, password: '' })} />
            {ngoReg && <><label>Organization (NGOs only)</label><input value={f.org_name} onChange={set('org_name')} /></>}
          </>
        )}
        <label>Email address</label>
        <input
          name="email"
          type="email"
          value={f.email}
          onChange={setEmail}
          required
          placeholder="Enter your email"
        />
        <label>Password</label>
        <input
          name="password"
          type="password"
          autoComplete={reg ? 'new-password' : 'current-password'}
          value={f.password}
          onChange={set('password')}
          required
          minLength={6}
          placeholder={reg ? 'At least 6 characters' : 'Enter your password'}
        />
        <button className="btn" style={{ marginTop: 14 }} disabled={busy}>{reg ? 'Create account' : 'Sign in'}</button>
      </form>
      {reg && (
        <p className="mute" style={{ textAlign: 'center' }}>
          Already registered?{' '}
          <button
            type="button"
            onClick={() => setMode('login')}
            style={{ border: 0, background: 'none', color: 'var(--t)', font: 'inherit', fontWeight: 600, cursor: 'pointer' }}
          >
            Log in
          </button>
        </p>
      )}
      {!reg && (
        <div className="mute" style={{ textAlign: 'center' }}>
          {DEMO_MODE ? 'Preview accounts: ' : 'Demo accounts: '}{' '}
          <a href="#user" onClick={(e) => { e.preventDefault(); demo('user@resq.com', 'demo123'); }}>User</a> ·{' '}
          <a href="#ngo" onClick={(e) => { e.preventDefault(); demo('ngo@resq.com', 'demo123'); }}>NGO</a> ·{' '}
          <a href="#admin" onClick={(e) => { e.preventDefault(); demo('admin@resq.com', 'demo123'); }}>Admin</a>
        </div>
      )}
    </main>
  );
}
