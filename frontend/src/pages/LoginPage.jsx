import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api } from '../api';
import { useAuth } from '../auth';

export default function LoginPage() {
  const { login } = useAuth();
  const navigate = useNavigate();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [pending, setPending] = useState(false);
  const [resetMode, setResetMode] = useState(false);
  const [resetMessage, setResetMessage] = useState('');

  const submit = async (e) => {
    e.preventDefault();
    setError('');
    setPending(true);
    try {
      await login(email.trim(), password);
      navigate('/');
    } catch (err) {
      setError(err.message);
    } finally {
      setPending(false);
    }
  };

  const reset = async (e) => {
    e.preventDefault();
    setError('');
    setResetMessage('');
    try {
      const newPassword = `reset-${Math.random().toString(36).slice(2, 10)}`;
      await api.resetPassword(email.trim(), newPassword);
      setResetMessage(`Password reset (demo — no email sent). Your new password: ${newPassword}`);
    } catch (e2) {
      setError(e2.message);
    }
  };

  return (
    <main className="auth-page">
      {!resetMode ? (
        <form className="auth-card" onSubmit={submit}>
          <h2>Welcome back</h2>
          <label>Email</label>
          <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required autoFocus />
          <label>Password</label>
          <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required />
          {error && <p className="error">{error}</p>}
          <button type="submit" disabled={pending}>{pending ? 'Signing in…' : 'Log in'}</button>
          <p className="muted">
            <button type="button" className="link-btn" onClick={() => setResetMode(true)}>Forgot password?</button>
            {' · '}New here? <Link to="/register">Create an account</Link>
          </p>
          <div className="demo-hint">
            <p className="muted">Demo accounts</p>
            <p>buyer@demo.com / buyer123</p>
            <p>seller@demo.com / seller123</p>
            <p>admin@demo.com / admin123</p>
          </div>
        </form>
      ) : (
        <form className="auth-card" onSubmit={reset}>
          <h2>Reset password</h2>
          <p className="muted">Demo environment: the new password is shown right here instead of being emailed.</p>
          <label>Account email</label>
          <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required autoFocus />
          {error && <p className="error">{error}</p>}
          {resetMessage && <p className="success-note">{resetMessage}</p>}
          <button type="submit">Reset my password</button>
          <p className="muted"><button type="button" className="link-btn" onClick={() => { setResetMode(false); setResetMessage(''); }}>Back to login</button></p>
        </form>
      )}
    </main>
  );
}
