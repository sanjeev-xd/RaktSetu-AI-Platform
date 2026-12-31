import drop from '../assets/crimson-drop.svg';
import { useEffect, useRef, useState } from 'react';
import { Droplet } from 'lucide-react';
import axios from 'axios';
import { checkHealth, loginReadiness, confirmLoginReady, wakeViaSite } from '../services/loginReadiness';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { Logo } from '../components/Logo';
import { authService } from '../services/authService';
import { apiErrorMessage } from '../services/apiErrors';
import { api, USE_MOCKS } from '../services/api';
import { useStore, type Role } from '../store';

const roleForForm: Record<string, Role> = { Donor: 'donor', Hospital: 'hospital', 'Blood Bank': 'bank' };

function ConnectionStatus({ waiting, started }: {waiting: boolean; started: number}) {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const id = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, []);
  const elapsed = Math.max(0, Math.floor((now - started) / 1000));
  return <div className="flex items-center gap-3 rounded-xl bg-red-50 p-3 text-sm text-navy">
    <Droplet aria-hidden className="shrink-0 motion-safe:animate-pulse text-red" fill="currentColor" size={22}/>
    <div className="flex-1">
      <div role="status">{waiting ? 'Connecting to the server. Login will continue automatically.' : 'Getting the server ready. You can enter your details now.'}</div>
      <div className="mt-1 text-xs">{elapsed >= 10 ? 'Checking the connection' : 'Connecting'} · {elapsed}s elapsed · Allow up to 3 minutes.</div>
      <progress aria-label="Connection time elapsed in seconds" className="mt-2 block h-1 w-full accent-red" max={180} value={elapsed}/>
    </div>
  </div>;
}

export default function Auth({ mode }: { mode: 'login' | 'register' }) {
  const nav = useNavigate();
  const location = useLocation();
  const { notify, setRole: setAppRole } = useStore();
  const [role, setRole] = useState('Donor');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [name, setName] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState('');
  const [loading, setLoading] = useState(false);
  const registering = mode === 'register';
  const pilot = import.meta.env?.MODE === 'pilot';
  const [sentTo, setSentTo] = useState('');
  const [code, setCode] = useState('');
  const [accepted, setAccepted] = useState(false);
  const [privacyAccepted, setPrivacyAccepted] = useState(false);
  const sessionExpired = new URLSearchParams(location.search).get('session') === 'expired';

  const service = useRef<ReturnType<typeof loginReadiness> | null>(null);
  const [recovery, setRecovery] = useState('');
  const [connecting, setConnecting] = useState(false);
  const [waiting, setWaiting] = useState(false);
  const [started, setStarted] = useState(0);
  const diagnostic = useRef({ direct: 'TIMEOUT', wake: 'IDLE' });

  useEffect(() => {
    if (!pilot || registering || USE_MOCKS) return;
    const gate = loginReadiness(signal =>
      checkHealth(api.defaults.baseURL!, signal, code => { diagnostic.current.direct = code; }),
    undefined, signal => {
      diagnostic.current.wake = 'TIMEOUT';
      return wakeViaSite(window.location.origin, signal, code => { diagnostic.current.wake = code; });
    }, () => {
      setStarted(Date.now());
      diagnostic.current = {direct: 'TIMEOUT', wake: 'IDLE'};
    });
    service.current = gate;
    const timer = window.setTimeout(() => setConnecting(true), 1200);
    void gate.ready().finally(() => {
      window.clearTimeout(timer);
      if (service.current === gate) setConnecting(false);
    });
    return () => {
      service.current = null;
      window.clearTimeout(timer);
      gate.dispose();
    };
  }, [pilot, registering]);

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (loading) return;
    const validation: Record<string, string> = {};
    if (pilot && registering) {
      if (!privacyAccepted) {
        setFormError('Review the pilot privacy notice before joining.');
        return;
      }
      if (sentTo !== email.trim() || !/^[0-9]{8}$/.test(code.trim()) || !accepted) {
        setFormError('Enter your email verification code and accept the terms.');
        return;
      }
      if (!/^\+[1-9]\d{7,14}$/.test(phone.trim())) validation.phone = 'Use your number with country code, e.g. +15550100000.';
      if (new TextEncoder().encode(password).length > 72) validation.password = 'Password exceeds 72 UTF-8 bytes.';
    }
    if (registering && name.trim().length < 2) validation.name = 'Enter a name (at least 2 characters).';
    if (registering && !/^\+?[0-9() -]{7,20}$/.test(phone.trim())) validation.phone = 'Enter a valid phone number.';
    if (!/^\S+@\S+\.\S+$/.test(email)) validation.email = 'Enter a valid email address.';
    if (registering && (password.length < 12 || password.length > 72)) validation.password = 'Password must be 12–72 characters.';
    else if (!registering && password.length < 1) validation.password = 'Enter your password.';
    setErrors(validation);
    setRecovery('');
    setFormError('');
    if (Object.keys(validation).length) return;

    setLoading(true);
    try {
      if (registering) {
        await authService.register({ name: name.trim(), email: email.trim(), phone: phone.trim(), password, role: roleForForm[role] },
          pilot ? { code: code.trim(), accepted, privacyAccepted, noticeVersion: 'pilot-privacy-v1' } : undefined);
        notify('Account created. You can now sign in.');
        nav('/login');
        return;
      }

      const gate = service.current;
      if (gate) {
        setWaiting(true);
        const ready = await confirmLoginReady(gate);
        setWaiting(false);
        if (service.current !== gate) return;
        if (!ready) {
          const {direct, wake} = diagnostic.current;
          setFormError(navigator.onLine
            ? `Could not connect. No password was sent. Try again. (API: ${direct}, wake: ${wake})`
            : 'You are offline. Reconnect before signing in.');
          return;
        }
      }
      const signedIn = await authService.login(email.trim(), password);
      setAppRole(signedIn.role);
      notify('Signed in');
      const target = location.state?.participantPath;
      if (pilot && ['/find-blood', '/blood-assistance', '/blood-assistance/track'].includes(target)) {
        nav(target, { replace: true });
      } else nav('/app');
    } catch (error) {
      const gate = service.current;
      gate?.invalidate();
      if (!registering && gate && axios.isAxiosError(error) &&
          (!error.response || [502, 503, 504].includes(error.response.status))) {
        setRecovery('Connection interrupted. Checking the server without resending your password…');
        const recovered = await gate.ready();
        if (service.current !== gate) return;
        setRecovery(recovered
          ? 'The server is responding again. Select Log in to retry.'
          : 'Connection still unavailable. Check your network and try again.');
        return;
      }
      setFormError(apiErrorMessage(error));
    } finally {
      setLoading(false);
    }
  };

  return <div className="auth-layout grid min-h-screen md:grid-cols-2">
    <div className="auth-poster hidden md:flex">
      <Link to="/"><Logo /></Link>
      <img src={drop} alt="" width="640" height="520"/>
      <div><h1>Every connection<br/>starts with you.</h1>
        <p className="mt-4">Hospitals, blood banks and donors on one coordinated network.</p>
        <p className="mt-6 text-xs">Operational matching assistance only. Not a substitute for clinical testing.</p>
      </div>
    </div>
    <form onSubmit={submit} noValidate className="mx-auto flex w-full max-w-lg flex-col justify-center gap-4 p-6">
      <Link to="/" className="mb-4 md:hidden"><Logo/></Link>
      <h2 className="text-3xl font-semibold">{registering ? 'Create your account' : 'Welcome back'}</h2>
      <nav className="auth-tabs" aria-label="Account access"><Link aria-current={!registering ? "page" : undefined} to="/login">Log in</Link><Link aria-current={registering ? "page" : undefined} to="/register">Sign up</Link></nav>
      {sessionExpired && <p role="alert" className="rounded-lg bg-amber-50 p-3 text-sm text-amber-800">Your session expired or is invalid. Please sign in again.</p>}
      {registering && <div role="radiogroup" aria-label="Account type" className="grid grid-cols-3 gap-2">{['Donor', 'Hospital', 'Blood Bank'].map((item) => <button type="button" role="radio" aria-checked={role === item} key={item} onClick={() => setRole(item)} className={`rounded-lg border p-2 text-sm ${role === item ? 'border-red bg-red-50 text-red' : 'border-navy/20'}`}>{item}</button>)}</div>}
      {registering && <>
        {pilot && <>
          {role !== 'Donor' && <p className="text-sm">After signup, submit your {role === 'Hospital' ? 'hospital registration certificate number' : 'blood bank licence number'} in your profile. An administrator must verify the official document before approval.</p>}
          <label className="text-sm"><input type="checkbox" checked={accepted}
            onChange={event => setAccepted(event.target.checked)} /> I understand this service cannot handle emergencies. I am using my own contact details.</label>
          <details className="text-sm">
            <summary>How RaktSetu uses your account data</summary>
            <p>We store your name, email, phone, role, password hash and acceptance time to manage your account
              and restrict access. Authorized administrators can review accounts. The service runs on Render
              and stores records in Neon PostgreSQL. Brevo processes your email address to send verification codes. Only join if you agree. Do not enter patient information.</p>
            <p>Use Account settings to request deletion.
              Security and audit records may remain after account closure. Joining does not authorize
              sharing donor contact details or training AI on your records.</p>
          </details>
          <details className="text-sm">
            <summary>Profile information and account recovery</summary>
            <p className="mt-2">Donor profiles include blood group, date of birth, city, availability and any address you provide.
              RaktSetu uses these details to review profiles and match requests. Hospitals can see your contact details after you accept their request.</p>
            <p className="mt-2">Hospitals and blood banks provide registration or licence details for administrator review.
              Their address and coordinates help match nearby requests.</p>
            <p className="mt-2">You can request account deletion in Settings. Donors have 30 days to recover an account after requesting deletion.
              For organizations, the 30 days start after an administrator approves the request.
              After that, recovery closes and records remain on hold. Deletion is not automatic.</p>
          </details>
          <label className="text-sm"><input type="checkbox" checked={privacyAccepted}
            onChange={event => setPrivacyAccepted(event.target.checked)} /> I agree to the account data use described above.</label>
        </>}
        <label className="text-sm">{role === 'Donor' ? 'Full name' : 'Organisation name'}<input className="inp mt-1" value={name} onChange={(event) => setName(event.target.value)} aria-invalid={!!errors.name} />{errors.name && <span role="alert" className="text-xs text-red">{errors.name}</span>}</label>
        <label className="text-sm">Phone<input className="inp mt-1" type="tel" value={phone} onChange={(event) => setPhone(event.target.value)} aria-invalid={!!errors.phone} />{errors.phone && <span role="alert" className="text-xs text-red">{errors.phone}</span>}</label>
      </>}
      <label className="text-sm">Email<input className="inp mt-1" type="email" readOnly={waiting} value={email} onChange={(event) => setEmail(event.target.value)} aria-invalid={!!errors.email} />{errors.email && <span role="alert" className="text-xs text-red">{errors.email}</span>}</label>
      {pilot && registering && <div className="space-y-2">
        <button type="button" className="btn-s" disabled={loading || !privacyAccepted || !email.trim()}
          onClick={async () => {
            setLoading(true); setFormError(''); setCode('');
            try {
              await api.post('/auth/email-code', {email:email.trim(),privacyAccepted});
              setSentTo(email.trim());
            } catch (error) { setFormError(apiErrorMessage(error)); }
            finally { setLoading(false); }
          }}>{sentTo === email.trim() && sentTo ? 'Resend code' : 'Send email code'}</button>
        {sentTo && sentTo === email.trim() && <label className="block text-sm">Email verification code
          <input className="inp mt-1" inputMode="numeric" autoComplete="one-time-code" maxLength={8}
            value={code} onChange={event => setCode(event.target.value)} />
          <span role="status">Check your inbox. Your 8-digit code expires in 10 minutes. Wait a minute before resending.</span>
        </label>}
      </div>}
      <label className="text-sm">Password<input className="inp mt-1" type="password" readOnly={waiting} placeholder={registering ? "Create a password" : "Enter your password"} autoComplete={registering ? 'new-password' : 'current-password'} value={password} onChange={(event) => setPassword(event.target.value)} aria-invalid={!!errors.password} />{errors.password && <span role="alert" className="text-xs text-red">{errors.password}</span>}</label>
      {!registering && !USE_MOCKS && <Link className="text-sm text-red" to="/recover-account">Recover a deactivated account</Link>}
      {!registering && (connecting || waiting) && <ConnectionStatus waiting={waiting} started={started}/>}
      {!registering && recovery && <p role="status" className="rounded-xl bg-amber-50 p-3 text-sm text-navy">{recovery}</p>}
      {formError && <p role="alert" className="rounded-lg bg-red-50 p-3 text-sm text-red">{formError}</p>}
      {!registering && USE_MOCKS && <p className="text-xs text-navy/60">Demo mode is enabled; real API authentication is disabled.</p>}
      <button className="btn-p disabled:cursor-not-allowed disabled:opacity-60" disabled={loading}>{waiting ? 'Connecting…' : loading ? 'Please wait…' : registering ? 'Create account' : 'Log in'}</button>
      <p className="text-sm">{registering ? <>Have an account? <Link className="text-red" to="/login">Log in</Link></> : <>New here? <Link className="text-red" to="/register">Create an account</Link></>}</p>
    </form>
  </div>;
}
