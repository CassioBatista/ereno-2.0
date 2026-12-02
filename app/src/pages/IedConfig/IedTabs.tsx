import { Plus as IconPlus, X as IconX } from 'lucide-react';
import { useRunDraft } from '../../context/runDraftContext';
import { addIed, errorsFor, iedLabel, MAX_IEDS, removeIed } from '../../run/runDraft';

// Tab bar over the run's IEDs, shared by the IED and GOOSE steps (the
// selection is kept in the draft context, so both steps show the same IED).
// Tabs with validation errors are marked red.

type Props = {
  /** Show the add/remove controls (IED step only). */
  editable?: boolean;
};

export default function IedTabs({ editable = false }: Props) {
  const { draft, update, errors, selectedIed, selectIed } = useRunDraft();
  const several = draft.ieds.length > 1;
  if (!several && !editable) return null;

  const add = () => {
    const next = addIed(draft);
    if (next === draft) return;
    update(() => next);
    selectIed(next.ieds[next.ieds.length - 1].key);
  };

  return (
    <div className="flex flex-wrap items-center gap-2 mb-3" role="tablist" aria-label="IEDs">
      {draft.ieds.map((ied, i) => {
        const active = ied.key === selectedIed;
        const hasErrors = errorsFor(errors, `ieds[${i}]`).length > 0;
        return (
          <div key={ied.key} className={`flex items-center rounded border text-sm ${
            active ? 'border-blue-500 bg-blue-500 text-white' : 'border-gray-300 bg-white text-gray-800'
          } ${hasErrors && !active ? 'border-red-500 text-red-700' : ''}`}>
            <button type="button" role="tab" aria-selected={active} onClick={() => selectIed(ied.key)}
              className="px-3 py-1 font-medium">
              {iedLabel(ied, i)}
              {hasErrors && <span className="ml-1" aria-label="has errors">•</span>}
            </button>
            {editable && several && (
              <button type="button" aria-label={`Remove ${iedLabel(ied, i)}`}
                onClick={() => update(d => removeIed(d, ied.key))}
                className={`pr-2 ${active ? 'text-blue-100 hover:text-white' : 'text-gray-400 hover:text-red-600'}`}>
                <IconX className="w-4 h-4" />
              </button>
            )}
          </div>
        );
      })}
      {editable && (
        <button type="button" onClick={add} disabled={draft.ieds.length >= MAX_IEDS}
          className="flex items-center gap-1 rounded border border-dashed border-blue-500 px-3 py-1 text-sm font-medium text-blue-600 hover:bg-blue-50 disabled:opacity-50">
          <IconPlus className="w-4 h-4" /> Add IED
        </button>
      )}
    </div>
  );
}
