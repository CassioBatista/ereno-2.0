import { Callout, FieldGroup, NumberField, SelectField } from '../../components/common/Fields';
import { useRunDraft } from '../../context/runDraftContext';
import { errorAt, updateIed } from '../../run/runDraft';
import type { FieldError, ReactionParam } from '../../types/run';

// Shared fault schedule: what each IED's one GOOSE boolean stands for and how
// it reacts to a fault, plus the substation timings every IED shares. Values
// are [min, max] drawn uniformly per fault; only edits are stored, the rest
// come from the backend catalog (ReactionModel, with sources).

function ParamFields({ param, value, onChange, error }: {
  param: ReactionParam;
  value: number[] | undefined;
  onChange: (v: number[]) => void;
  error?: string;
}) {
  const [lo, hi] = value && value.length ? [value[0], value[value.length - 1]] : [param.defaults[0], param.defaults[1]];
  const unit = param.unit === 'probability' ? '' : ` (${param.unit})`;
  const step = param.unit === 'probability' ? 0.01 : 'any';
  if (!param.range) {
    return (
      <NumberField label={`${param.label}${unit}`} value={lo} step={step} min={param.lower} max={param.upper}
        hint={param.source} error={error} onChange={v => onChange([v])} />
    );
  }
  return (
    <div className="flex min-w-0 flex-col">
      <div className="grid grid-cols-2 gap-2">
        <NumberField label={`${param.label}, min${unit}`} value={lo} step={step} min={param.lower} max={param.upper}
          error={error} onChange={v => onChange([v, hi])} />
        <NumberField label="max" value={hi} step={step} min={param.lower} max={param.upper}
          onChange={v => onChange([lo, v])} />
      </div>
      {!error && <span className="mt-1 text-xs text-muted">{param.source}</span>}
    </div>
  );
}

export default function ReactionSettings({ errors }: { errors: FieldError[] }) {
  const { draft, update, catalog } = useRunDraft();
  const roles = catalog?.reactionRoles ?? [];
  const substation = catalog?.substationParams ?? [];

  if (!roles.length) {
    return (
      <Callout tone="warn">
        This backend does not list IED reaction roles yet; every IED will react like the original ERENO IED.
      </Callout>
    );
  }

  return (
    <>
      <FieldGroup title="Substation"
        description="Timings every IED shares. Each fault draws its values uniformly from [min, max]; the breaker opens when the SV shows the fault cleared.">
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 2xl:grid-cols-3">
          {substation.map(p => (
            <ParamFields key={p.key} param={p} value={draft.benign.substation[p.key]}
              error={errorAt(errors, `benign.substation.${p.key}`)}
              onChange={v => update(d => ({
                ...d, benign: { ...d.benign, substation: { ...d.benign.substation, [p.key]: v } },
              }))} />
          ))}
        </div>
      </FieldGroup>
      <FieldGroup title="IED reactions"
        description="Each IED publishes one boolean (cbStatus); its role says which signal that is and when it changes on a fault.">
        <div className="flex flex-col gap-5">
          {draft.ieds.map((ied, i) => {
            const role = roles.find(r => r.id === ied.reaction.role);
            const path = `ieds[${i}].reaction`; // the UI always sends the ieds[] shape
            return (
              <div key={ied.key} className="border-t border-line pt-4 first:border-t-0 first:pt-0">
                <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 2xl:grid-cols-3">
                  <SelectField<string> label={ied.setupIED.iedName.trim() || `IED ${i + 1}`} value={ied.reaction.role}
                    error={errorAt(errors, `${path}.role`)}
                    hint={role ? `${role.signal}: ${role.description}` : undefined}
                    options={roles.map(r => ({ value: r.id, label: r.label }))}
                    onChange={v => update(d => updateIed(d, ied.key, x => ({ ...x, reaction: { role: v, params: {} } })))} />
                  {role?.params.map(p => (
                    <ParamFields key={p.key} param={p} value={ied.reaction.params[p.key]}
                      error={errorAt(errors, `${path}.params.${p.key}`)}
                      onChange={v => update(d => updateIed(d, ied.key, x => ({
                        ...x, reaction: { ...x.reaction, params: { ...x.reaction.params, [p.key]: v } },
                      })))} />
                  ))}
                </div>
              </div>
            );
          })}
        </div>
      </FieldGroup>
    </>
  );
}
