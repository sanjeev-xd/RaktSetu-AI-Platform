import {BadgeCheck, Clock} from 'lucide-react';
import {isAxiosError} from 'axios';
import {useEffect, useState, type FormEvent} from 'react';
import {Link} from 'react-router-dom';
import {useStore} from '../store';
import {USE_MOCKS} from '../services/api';
import {apiErrorMessage} from '../services/apiErrors';
import {authService} from '../services/authService';
import {organizationService, type OrganizationProfile, type OrganizationRole} from '../services/hospitalService';

const title = (role: OrganizationRole) => role === 'bank' ? 'Blood bank' : 'Hospital';

export function OrganizationSetup({role}: {role: OrganizationRole}) {
  const {organization, refreshOrganization} = useStore();
  const details = organization.details;
  if (organization.status === 'loading') return <p role="status" className="card">Loading your organization profile…</p>;
  return <section className="card space-y-2">
    <h2 className="text-xl font-semibold">{organization.status === 'missing' ? 'Set up your profile' :
      details?.verificationStatus === 'REJECTED' ? 'Verification declined' :
      organization.status === 'error' ? 'Could not load your profile' : 'Pending verification'}</h2>
    <p>{organization.status === 'missing' ? `Create your ${title(role).toLowerCase()} profile to request administrator review.` :
      details?.verificationStatus === 'REJECTED' ? details.rejectionReason || 'Update your profile and submit it for another review.' :
      organization.status === 'error' ? organization.error : 'An administrator must approve your profile before you can use operational features.'}</p>
    <div className="flex flex-wrap gap-2">
      <Link className="btn-p" to="/app/profile">{details ? 'View profile' : 'Set up profile'}</Link>
      {organization.status !== 'missing' && <button className="btn-s" onClick={() => void refreshOrganization()}>Refresh verification status</button>}
    </div>
  </section>;
}

function ProfileForm({role, profile, account}: {
  role: OrganizationRole;
  profile?: OrganizationProfile;
  account: {name: string; email: string; phone: string};
}) {
  const {applyOrganization, notify} = useStore();
  const [fields, setFields] = useState(() => ({
    name: profile?.name ?? account.name, registrationNumber: profile?.registrationNumber ?? '',
    address: profile?.address ?? '', city: profile?.city ?? '',
    latitude: profile ? String(profile.latitude) : '', longitude: profile ? String(profile.longitude) : '',
  }));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (saving) return;
    const name = fields.name.trim();
    const address = fields.address.trim();
    const city = fields.city.trim();
    const registrationNumber = fields.registrationNumber.trim();
    const latitude = Number(fields.latitude);
    const longitude = Number(fields.longitude);
    if (!name || !address || !city || !/^[A-Za-z0-9 ./-]{3,50}$/.test(registrationNumber) ||
        !fields.latitude || !fields.longitude || !Number.isFinite(latitude) || !Number.isFinite(longitude) ||
        Math.abs(latitude) > 90 || Math.abs(longitude) > 180) {
      setError('Enter the organization details, a valid registration or licence number, and coordinates within the allowed ranges.');
      return;
    }
    setError('');
    setSaving(true);
    try {
      const saved = await organizationService.save(role, {name, address, city, registrationNumber, latitude, longitude}, !!profile);
      setFields({name: saved.name, address: saved.address, city: saved.city, registrationNumber: saved.registrationNumber,
        latitude: String(saved.latitude), longitude: String(saved.longitude)});
      applyOrganization(saved);
      notify(saved.verificationStatus === 'REJECTED' ? 'Change your profile details before resubmitting.' :
        saved.verified ? 'Profile saved.' : 'Profile saved and submitted for verification.');
    } catch (failure) {
      setError(isAxiosError(failure) && failure.response?.status === 409
        ? 'This registration or licence number may already be in use. Verify the number or refresh your profile.'
        : apiErrorMessage(failure));
    } finally {
      setSaving(false);
    }
  }

  const textFields = [
    ['name', 'Organization name', 160], ['registrationNumber', 'Registration or licence number', 50],
    ['address', 'Address', 300], ['city', 'City', 100],
  ] as const;
  return <form className="card mt-4 space-y-3" onSubmit={submit}>
    <fieldset disabled={saving} className="grid gap-3 sm:grid-cols-2">
      <legend className="mb-3 font-semibold">Organization details</legend>
      {textFields.map(([key, label, max]) => <label className="text-sm" key={key}>{label}
        <input className="inp mt-1" name={key} maxLength={max} required value={fields[key]}
          onChange={event => setFields(current => ({...current, [key]: event.target.value}))}/>
      </label>)}
      <p className="text-sm text-navy/70 sm:col-span-2">Enter the organization's coordinates in decimal degrees. They are used for distance-based matching.</p>
      {([['latitude', 'Latitude', 90], ['longitude', 'Longitude', 180]] as const).map(([key, label, limit]) =>
        <label className="text-sm" key={key}>{label}
          <input className="inp mt-1" name={key} type="number" min={-limit} max={limit} step="any" required
            value={fields[key]} onChange={event => setFields(current => ({...current, [key]: event.target.value}))}/>
        </label>)}
    </fieldset>
    {error && <p role="alert" className="text-red">{error}</p>}
    <button type="submit" className="btn-p" disabled={saving}>
      {saving ? 'Saving…' : profile ? 'Save profile' : 'Create profile'}
    </button>
  </form>;
}

function LiveOrgProfile() {
  const {role: appRole, organization, refreshOrganization} = useStore();
  const role = appRole === 'bank' ? 'bank' : 'hospital';
  const profile = organization.details;
  const [account, setAccount] = useState<Awaited<ReturnType<typeof authService.account>>>();
  const [error, setError] = useState('');
  useEffect(() => {
    if (USE_MOCKS) return;
    let active = true;
    authService.account().then(data => {if (active) setAccount(data);})
      .catch(failure => {if (active) setError(apiErrorMessage(failure));});
    return () => {active = false;};
  }, [role]);

  return <div className="max-w-xl space-y-3">
    <h1 className="text-3xl font-semibold">{title(role)} profile</h1>
    {organization.status === 'loading' ? <p role="status">Loading your organization profile…</p> :
      organization.status === 'error' ? <><p role="alert">{organization.error}</p><button className="btn-s" onClick={() => void refreshOrganization()}>Retry</button></> :
      <section className="card space-y-2">
        <p className="font-semibold">{profile ? {APPROVED: 'Verified', PENDING: 'Pending verification', REJECTED: 'Verification declined'}[profile.verificationStatus] : 'Profile setup required'}</p>
        <p>{!profile ? 'Fill out the organization details to request verification.' :
          profile.verificationStatus === 'REJECTED' ? profile.rejectionReason || 'Update your details and submit again.' :
          profile.verified ? 'Changes to organization details require another review.' :
          'Your profile is submitted. An administrator must approve it before operational features become available.'}</p>
        {profile && <button className="btn-s" onClick={() => void refreshOrganization()}>Refresh verification status</button>}
      </section>}
    {error && <p role="alert">{error}</p>}
    {!account && !error && <p role="status">Loading your registration details…</p>}
    {account && <section className="card"><h2 className="font-semibold">Account contact</h2>
      <p>{account.email}</p><p>{account.phone}</p></section>}
    {account && (organization.status === 'missing' || organization.status === 'ready') &&
      <ProfileForm key={profile?.id ?? role} role={role} profile={profile} account={account}/>}
  </div>;
}

function DemoOrgProfile() {
  const {role, verified, notify} = useStore();
  const bank = role === 'bank';
  const [fields, setFields] = useState({
    Name: bank ? 'City Care Blood Bank' : 'City Care Hospital',
    Address: '12 Hospital Road', City: 'Pune', Phone: '+91 20•••• 5500',
    Email: 'contact@example.org', 'Registration / licence no.': 'DEMO-LIC-0001',
  });
  const approved = bank ? verified.bank : verified.hospital;
  return <div className="max-w-xl">
    <h1 className="flex flex-wrap items-center gap-2 text-3xl font-semibold">
      {bank ? 'Blood bank' : 'Hospital'} profile
      {approved ? <span className="flex items-center gap-1 text-sm text-green-700"><BadgeCheck size={14}/>Verified</span> :
        <span className="flex items-center gap-1 text-sm text-amber-700"><Clock size={14}/>Pending verification</span>}
    </h1>
    <div className="card mt-4 grid gap-3 sm:grid-cols-2">
      {Object.entries(fields).map(([key, value]) => <label key={key} className="text-sm">{key}
        <input className="inp mt-1" value={value} onChange={event => setFields({...fields, [key]: event.target.value})}/>
      </label>)}
      <button className="btn-p sm:col-span-2" onClick={() => notify('Profile saved')}>Save changes</button>
    </div>
  </div>;
}

export default function OrgProfile() { return USE_MOCKS ? <DemoOrgProfile/> : <LiveOrgProfile/>; }
