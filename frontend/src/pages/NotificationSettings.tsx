import { useEffect, useState } from 'react';
import { isAxiosError } from 'axios';
import { api } from '../services/api';
import { apiErrorMessage } from '../services/apiErrors';

type Preference = {category: string; channel: 'IN_APP'; enabled: boolean; mandatory: boolean; label: string; description: string};
type Snapshot = {revision: number; preferences: Preference[]};
const endpoint = '/users/me/notification-preferences';

export function NotificationSettings({showAccountPlaceholder = true}: {showAccountPlaceholder?: boolean} = {}) {
  const [snapshot, setSnapshot] = useState<Snapshot>();
  const [draft, setDraft] = useState<Record<string, boolean>>({});
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');

  async function load() {
    setLoading(true);
    setError('');
    setSnapshot(undefined);
    setDraft({});
    try { setSnapshot((await api.get<Snapshot>(endpoint)).data); }
    catch (failure) { setError(apiErrorMessage(failure)); }
    finally { setLoading(false); }
  }

  useEffect(() => { void load(); }, []);
  const changes = (snapshot?.preferences ?? [])
    .filter(row => !row.mandatory && draft[row.category] !== undefined && draft[row.category] !== row.enabled)
    .map(row => ({category: row.category, channel: row.channel, enabled: draft[row.category]}));

  useEffect(() => {
    if (!changes.length) return;
    const warn = (event: BeforeUnloadEvent) => { event.preventDefault(); event.returnValue = ''; };
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [changes.length]);

  async function save() {
    if (!snapshot || !changes.length || saving) return;
    setSaving(true);
    setError('');
    setNotice('');
    try {
      const { data } = await api.put<Snapshot>(endpoint, {expectedRevision: snapshot.revision, changes});
      setSnapshot(data);
      setDraft({});
      setNotice('Notification preferences saved.');
    } catch (failure) {
      if (isAxiosError(failure) && failure.response?.status === 409) {
        setNotice('Preferences changed in another session. Your unsaved edits were discarded. Review the latest preferences.');
        await load();
      } else {
        setError(apiErrorMessage(failure));
      }
    } finally { setSaving(false); }
  }

  return <div className="max-w-2xl space-y-4">
    <h1 className="text-3xl font-semibold">Settings</h1>
    <section className="card space-y-4" aria-labelledby="notification-settings-title" aria-busy={loading || saving}>
      <h2 id="notification-settings-title" className="text-xl font-semibold">In-app notification preferences</h2>
      {loading && <p role="status">Loading notification preferences…</p>}
      {saving && !loading && <p role="status">Saving changes…</p>}
      {error && <p role="alert" className="text-red">{error}</p>}
      {notice && <p role="status">{notice}</p>}
      {!loading && !snapshot && <button type="button" className="btn-s" onClick={() => void load()}>Retry</button>}
      {snapshot && <>
        <ul className="divide-y">
          {snapshot.preferences.map(row => <li key={row.category} className="flex flex-wrap items-center justify-between gap-3 py-3">
            <div className="min-w-0 flex-1">
              <p id={'label-' + row.category} className="font-medium">{row.label}</p>
              <p id={'description-' + row.category} className="text-sm text-navy/70">{row.description}</p>
            </div>
            {row.mandatory ? <span className="text-sm font-medium">Always enabled</span> :
              <button type="button" role="switch" className="btn-s min-w-16"
                aria-labelledby={'label-' + row.category} aria-describedby={'description-' + row.category}
                aria-checked={draft[row.category] ?? row.enabled} disabled={saving}
                onClick={() => { setNotice(''); setDraft(value => ({...value, [row.category]: !(value[row.category] ?? row.enabled)})); }}>
                {(draft[row.category] ?? row.enabled) ? 'On' : 'Off'}
              </button>}
          </li>)}
        </ul>
        <div className="flex flex-wrap items-center gap-2">
          <button type="button" className="btn-p" disabled={saving || !changes.length} onClick={() => void save()}>Save changes</button>
          <button type="button" className="btn-s" disabled={saving || !changes.length} onClick={() => { setDraft({}); setError(''); }}>Discard changes</button>
          {changes.length > 0 && <span className="text-sm text-navy/70">Unsaved changes</span>}
        </div>
      </>}
    </section>
    {showAccountPlaceholder && <section className="card"><h2 className="font-semibold">Account settings</h2><p className="mt-1 text-sm text-navy/70">Account deletion is currently unavailable.</p></section>}
  </div>;
}