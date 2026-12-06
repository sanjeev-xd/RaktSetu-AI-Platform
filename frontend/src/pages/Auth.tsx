import { useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { Logo } from '../App';
import { authService } from '../services/authService';
import { apiErrorMessage } from '../services/apiErrors';
import { hospitalService } from '../services/hospitalService';
import { USE_MOCKS } from '../services/api';
import { useStore, type Role } from '../store';

const roleForForm: Record<string, Role> = { Donor: 'donor', Hospital: 'hospital', 'Blood Bank': 'bank' };

export default function Auth({ mode }: { mode: 'login' | 'register' }) {
  const nav = useNavigate();
  const location = useLocation();
  const { notify, setRole: setAppRole, setProfile, refreshRequests } = useStore();
  const [role, setRole] = useState('Donor');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [name, setName] = useState('');
  const [bloodGroup, setBloodGroup] = useState('O+');
  const [city, setCity] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState('');
  const [loading, setLoading] = useState(false);
  const registering = mode === 'register';
  const sessionExpired = new URLSearchParams(location.search).get('session') === 'expired';

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (loading) return;
    const validation: Record<string, string> = {};
    if (registering && name.trim().length < 2) validation.name = 'Enter a name (at least 2 characters).';
    if (registering && !/^\+?[0-9() -]{7,20}$/.test(phone.trim())) validation.phone = 'Enter a valid phone number.';
    if (!/^\S+@\S+\.\S+$/.test(email)) validation.email = 'Enter a valid email address.';
    if (registering && (password.length < 12 || password.length > 72)) validation.password = 'Password must be 12–72 characters.';
    else if (!registering && password.length < 1) validation.password = 'Enter your password.';
    setErrors(validation);
    setFormError('');
    if (Object.keys(validation).length) return;

    setLoading(true);
    try {
      if (registering) {
        await authService.register({ name: name.trim(), email: email.trim(), phone: phone.trim(), password, role: roleForForm[role] });
        notify('Account created. You can now sign in.');
        nav('/login');
        return;
      }

      const signedIn = await authService.login(email.trim(), password);
      setAppRole(signedIn.role);
      if (signedIn.role === 'hospital') {
        try {
          const profile = await hospitalService.profile();
          setProfile({ name: profile.hospitalName, bg: '', city: profile.city, verified: profile.verified, address: profile.address, registrationNumber: profile.registrationNumber });
          notify(profile.verified ? 'Signed in' : 'Signed in. Your hospital profile is awaiting verification.');
        } catch (error) {
          setProfile(null);
          notify(`Signed in, but hospital profile could not be loaded: ${apiErrorMessage(error)}`);
        }
        try {
          await refreshRequests();
        } catch (error) {
          notify(`Hospital request history could not be loaded: ${apiErrorMessage(error)}`);
        }
      } else {
        notify('Signed in');
      }
      nav('/app');
    } catch (error) {
      setFormError(apiErrorMessage(error));
    } finally {
      setLoading(false);
    }
  };

  return <div className="grid min-h-screen md:grid-cols-2">
    <div className="hidden flex-col justify-between bg-navy p-10 text-white md:flex"><span className="text-white"><Logo /></span><div><h1 className="text-4xl font-semibold">Because when every drop matters, the right connection can make the difference.</h1><p className="mt-4 text-white/70">Hospitals, blood banks and donors on one coordinated network.</p></div><p className="text-xs text-white/50">Operational matching assistance only. Not a substitute for clinical testing.</p></div>
    <form onSubmit={submit} noValidate className="mx-auto flex w-full max-w-sm flex-col justify-center gap-4 p-6">
      <h2 className="text-3xl font-semibold">{registering ? 'Create your account' : 'Welcome back'}</h2>
      {sessionExpired && <p role="alert" className="rounded-lg bg-amber-50 p-3 text-sm text-amber-800">Your session expired or is invalid. Please sign in again.</p>}
      {registering && <div role="radiogroup" aria-label="Account type" className="grid grid-cols-3 gap-2">{['Donor', 'Hospital', 'Blood Bank'].map((item) => <button type="button" role="radio" aria-checked={role === item} key={item} onClick={() => setRole(item)} className={`rounded-lg border p-2 text-sm ${role === item ? 'border-red bg-red-50 text-red' : 'border-navy/20'}`}>{item}</button>)}</div>}
      {registering && <>
        <label className="text-sm">{role === 'Donor' ? 'Full name' : 'Organisation name'}<input className="inp mt-1" value={name} onChange={(event) => setName(event.target.value)} aria-invalid={!!errors.name} />{errors.name && <span role="alert" className="text-xs text-red">{errors.name}</span>}</label>
        {role === 'Donor' && <label className="text-sm">Blood group<select className="inp mt-1" value={bloodGroup} onChange={(event) => setBloodGroup(event.target.value)}>{['O+', 'O-', 'A+', 'A-', 'B+', 'B-', 'AB+', 'AB-'].map((group) => <option key={group}>{group}</option>)}</select></label>}
        <label className="text-sm">Phone<input className="inp mt-1" type="tel" value={phone} onChange={(event) => setPhone(event.target.value)} aria-invalid={!!errors.phone} />{errors.phone && <span role="alert" className="text-xs text-red">{errors.phone}</span>}</label>
        <label className="text-sm">City<input className="inp mt-1" value={city} onChange={(event) => setCity(event.target.value)} /></label>
      </>}
      <label className="text-sm">Email<input className="inp mt-1" type="email" value={email} onChange={(event) => setEmail(event.target.value)} aria-invalid={!!errors.email} />{errors.email && <span role="alert" className="text-xs text-red">{errors.email}</span>}</label>
      <label className="text-sm">Password<input className="inp mt-1" type="password" autoComplete={registering ? 'new-password' : 'current-password'} value={password} onChange={(event) => setPassword(event.target.value)} aria-invalid={!!errors.password} />{errors.password && <span role="alert" className="text-xs text-red">{errors.password}</span>}</label>
      {!registering && !USE_MOCKS && <Link className="text-sm text-red" to="/recover-account">Recover a deactivated account</Link>}
      {formError && <p role="alert" className="rounded-lg bg-red-50 p-3 text-sm text-red">{formError}</p>}
      {!registering && USE_MOCKS && <p className="text-xs text-navy/60">Demo mode is enabled; real API authentication is disabled.</p>}
      <button className="btn-p disabled:cursor-not-allowed disabled:opacity-60" disabled={loading}>{loading ? 'Please wait…' : registering ? 'Create account' : 'Log in'}</button>
      <p className="text-sm">{registering ? <>Have an account? <Link className="text-red" to="/login">Log in</Link></> : <>New here? <Link className="text-red" to="/register">Create an account</Link></>}</p>
    </form>
  </div>;
}
