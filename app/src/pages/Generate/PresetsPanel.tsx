import { useCallback, useContext, useEffect, useState } from 'react';
import { FieldGroup } from '../../components/common/Fields';
import AuthContext from '../../context/authContext';
import { useRunDraft } from '../../context/runDraftContext';
import { normalizeDraft } from '../../run/runDraft';
import { deletePreset, listPresets, savePreset, type Preset } from '../../services/presetService';

/** Personal library of wizard configurations, stored in Firebase. Hidden when Firebase is off. */
export default function PresetsPanel() {
  const auth = useContext(AuthContext);
  const { draft, replace } = useRunDraft();
  const [presets, setPresets] = useState<Preset[]>([]);
  const [status, setStatus] = useState<string | null>(null);
  const uid = auth?.user?.uid;

  const refresh = useCallback(() => {
    if (!uid) return;
    listPresets(uid).then(setPresets).catch(e => setStatus(`Could not load presets: ${e.message}`));
  }, [uid]);

  useEffect(() => { refresh(); }, [refresh]);

  if (!auth?.authEnabled || !uid) return null;

  return (
    <FieldGroup title="My presets" description="Saved configurations of every step, kept in your account.">
      <div className="mb-3 flex flex-wrap items-center gap-3">
        <button type="button" className="btn btn-ghost btn-sm"
          onClick={async () => {
            const name = draft.name.trim() || `Preset ${new Date().toLocaleString()}`;
            await savePreset(uid, name, draft);
            setStatus(`Saved “${name}”.`);
            refresh();
          }}>
          Save current configuration
        </button>
        {status && <span role="status" className="text-sm text-ink-2">{status}</span>}
      </div>
      {presets.length === 0 ? (
        <p className="text-sm text-muted">No presets saved yet.</p>
      ) : (
        <ul className="divide-y divide-line">
          {presets.map(p => (
            <li key={p.id} className="flex flex-wrap items-center justify-between gap-2 py-2 text-sm">
              <span><b>{p.name}</b> <span className="figures text-[12px] text-muted">· {new Date(p.savedAt).toLocaleString()}</span></span>
              <span className="flex gap-4">
                <button type="button" className="link" onClick={() => {
                  replace(normalizeDraft(p.draft));
                  setStatus(`Loaded “${p.name}”.`);
                }}>Load</button>
                <button type="button" className="text-attack-deep underline underline-offset-[3px]" onClick={async () => {
                  await deletePreset(uid, p.id);
                  refresh();
                }}>Delete</button>
              </span>
            </li>
          ))}
        </ul>
      )}
    </FieldGroup>
  );
}
