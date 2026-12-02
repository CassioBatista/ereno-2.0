import { Plus as IconPlus, X as IconX } from 'lucide-react';
import { useRunDraft } from '../../context/runDraftContext';
import { addIed, errorsFor, iedLabel, MAX_IEDS, removeIed } from '../../run/runDraft';
import { ErrorPip } from '../../components/common/RunPlan';

// Tab bar over the run's IEDs, shared by the IED and GOOSE steps (the
// selection is kept in the draft context, so both steps show the same IED).
// The selected IED is the black plate; tabs with validation errors are red.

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
    <div className="flex flex-wrap items-center gap-2" role="tablist" aria-label="IEDs">
      {draft.ieds.map((ied, i) => {
        const active = ied.key === selectedIed;
        const hasErrors = errorsFor(errors, `ieds[${i}]`).length > 0;
        const label = iedLabel(ied, i);
        return (
          <div key={ied.key} className={`flex items-stretch rounded-[2px] border text-sm transition-colors duration-150 ${
            active ? 'plate border-laminate' : 'border-line-strong bg-sheet text-ink hover:bg-field'} ${hasErrors ? 'has-error' : ''}`}>
            <button type="button" role="tab" aria-selected={active} onClick={() => selectIed(ied.key)}
              className="eng flex items-center gap-1.5 px-3 py-1.5 text-[14px] font-semibold tracking-[0.1em]">
              {label}
              {hasErrors && <ErrorPip />}
            </button>
            {editable && several && (
              <button type="button" aria-label={`Remove ${label}`} onClick={() => update(d => removeIed(d, ied.key))}
                className={`grid place-items-center border-l px-1.5 ${active
                  ? 'border-laminate-line text-engrave-dim hover:text-engrave'
                  : 'border-line text-muted hover:text-attack'}`}>
                <IconX className="h-3.5 w-3.5" aria-hidden />
              </button>
            )}
          </div>
        );
      })}
      {editable && (
        <button type="button" onClick={add} disabled={draft.ieds.length >= MAX_IEDS}
          title={draft.ieds.length >= MAX_IEDS ? `At most ${MAX_IEDS} IEDs per run` : undefined}
          className="flex items-center gap-1 rounded-[2px] border border-dashed border-benign px-3 py-1.5 text-sm font-semibold text-benign hover:bg-benign-tint disabled:cursor-not-allowed disabled:opacity-50">
          <IconPlus className="h-4 w-4" aria-hidden /> Add IED
        </button>
      )}
    </div>
  );
}
