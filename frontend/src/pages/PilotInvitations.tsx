import { useState } from 'react';
import { api } from '../services/api';

type Invite = { id: string; code: string; expiresAt: string };

export function PilotInvitations() {
  const [role, setRole] = useState('DONOR');
  const [busy, setBusy] = useState(false);
  const [issued, setIssued] = useState<Invite>();
  const [message, setMessage] = useState('');
  const [id, setId] = useState('');
  const [contactsChecked, setContactsChecked] = useState(false);
  const [organizationApproved, setOrganizationApproved] = useState(false);

  function resetReview() {
    setContactsChecked(false);
    setOrganizationApproved(false);
  }

  async function issue(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const fields = new FormData(form);
    setBusy(true);
    setMessage('');
    try {
      const result = await api.post<Invite>('/admin/invitations', {
        email: fields.get('email'), phone: fields.get('phone'), role,
        contactsChecked: fields.has('contacts'), organizationApproved: fields.has('organization'),
      });
      setIssued(result.data);
      setId(result.data.id);
      form.reset();
      resetReview();
    } catch {
      setMessage('Could not confirm issuance. Check the contact details and review status before retrying.');
    } finally { setBusy(false); }
  }

  async function revoke(event: React.FormEvent) {
    event.preventDefault();
    setBusy(true);
    try {
      await api.delete('/admin/invitations/' + encodeURIComponent(id.trim()));
      if (id.trim() === issued?.id) setIssued(undefined);
      setId('');
      setMessage('Invitation revoked.');
    } catch { setMessage('Could not revoke this invitation. Check its ID and status.'); }
    finally { setBusy(false); }
  }

  return <section className="card mb-6 max-w-2xl space-y-4">
    <h2 className="text-xl font-semibold">Private pilot invitations</h2>
    {issued ? <div className="space-y-2">
      <p>Send this one-time code privately to the verified email. It expires {new Date(issued.expiresAt).toLocaleString()}.</p>
      <code className="block break-all">{issued.code}</code>
      <p>Save this ID for revocation <code>{issued.id}</code></p>
      <button className="underline" onClick={() => setIssued(undefined)}>Dismiss code permanently</button>
    </div> : <form onSubmit={issue} className="grid gap-3" autoComplete="off">
      <label>Role<select className="inp" value={role} onChange={event => {resetReview(); setRole(event.target.value);}}>
        <option value="DONOR">Donor</option><option value="HOSPITAL">Hospital</option><option value="BLOOD_BANK">Blood bank</option>
      </select></label>
      <fieldset key={role} className="grid gap-3">
        <label>Email<input className="inp" name="email" type="email" onChange={resetReview} required maxLength={254}/></label>
        <label>Phone with country code<input className="inp" name="phone" type="tel" onChange={resetReview} required pattern="[+][1-9][0-9]{7,14}"/></label>
        <label><input name="contacts" type="checkbox" checked={contactsChecked} onChange={e => setContactsChecked(e.target.checked)} required/> I independently confirmed both contact details.</label>
        {role !== 'DONOR' && <label><input name="organization" type="checkbox" checked={organizationApproved} onChange={e => setOrganizationApproved(e.target.checked)} required/> I verified the organization and approved its representative.</label>}
      </fieldset>
      <button className="rounded bg-navy p-2 text-white" disabled={busy}>Issue 24-hour invitation</button>
    </form>}
    <form className="grid gap-2" onSubmit={revoke}>
      <label>Invitation ID<input className="inp" value={id} onChange={event => setId(event.target.value)} required maxLength={36}/></label>
      <button className="text-red" disabled={busy}>Revoke unused invitation</button>
    </form>
    <p role="status">{message}</p>
  </section>;
}
