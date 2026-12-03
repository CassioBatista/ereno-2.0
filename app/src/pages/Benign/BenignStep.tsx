import WizardLayout from '../../components/layout/WizardLayout';
import { ErrorList, FieldGroup, NumberField, SelectField } from '../../components/common/Fields';
import { useRunDraft } from '../../context/runDraftContext';
import { errorAt, errorsFor } from '../../run/runDraft';
import ReactionSettings from './ReactionSettings';
import type { Benign, EventSchedule, SvStrategy } from '../../types/run';

export default function BenignStep() {
  const { draft, update, errors, catalog } = useRunDraft();
  const b = draft.benign;
  const set = <K extends keyof Benign>(key: K, value: Benign[K]) =>
    update(d => ({ ...d, benign: { ...d.benign, [key]: value } }));

  const resolutions = catalog?.electricalSources.length ? catalog.electricalSources : [b.electricalSources];

  return (
    <WizardLayout step="benign" title="Benign Traffic"
      subtitle="Legitimate GOOSE traffic and the Sampled Values (SV) stream it is correlated with. Attacks are generated on top of it.">
      <ErrorList errors={errorsFor(errors, 'benign')} />
      <FieldGroup title="GOOSE traffic" description="The pool of legitimate messages every segment is cut from.">
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <NumberField label="GOOSE messages" step={1} min={1} value={b.numberOfMessages}
            hint="Benign GOOSE messages to simulate"
            error={errorAt(errors, 'benign.numberOfMessages')} onChange={v => set('numberOfMessages', v)} />
          <NumberField label="Fault probability (%)" step={1} min={0} max={100} value={b.faultProbability}
            hint="Chance of an electrical fault (status change)"
            error={errorAt(errors, 'benign.faultProbability')} onChange={v => set('faultProbability', v)} />
          <SelectField<EventSchedule> label="Fault schedule" value={b.eventSchedule}
            error={errorAt(errors, 'benign.eventSchedule')}
            hint={b.eventSchedule === 'shared'
              ? 'One substation schedule: every IED changes state on the same faults, and the SV shows a fault only then'
              : 'Each IED draws its own faults; the SV repeats a fault every second (legacy output)'}
            options={[
              { value: 'independent', label: 'Independent per IED (legacy)' },
              { value: 'shared', label: 'Shared by the substation' },
            ]}
            onChange={v => set('eventSchedule', v)} />
        </div>
      </FieldGroup>
      {b.eventSchedule === 'shared' && <ReactionSettings errors={errors} />}
      <FieldGroup title="Sampled Values" description="The electrical simulation the GOOSE events follow.">
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 2xl:grid-cols-3">
          <SelectField<string> label="Electrical sources" value={b.electricalSources}
            hint="Simulation resolution under electrical-sources/"
            error={errorAt(errors, 'benign.electricalSources')}
            options={resolutions.map(r => ({ value: r, label: r }))}
            onChange={v => set('electricalSources', v)} />
          <SelectField<SvStrategy> label="SV strategy" value={b.svStrategy}
            error={errorAt(errors, 'benign.svStrategy')}
            hint={b.svStrategy === 'DECIMATED'
              ? 'Keeps N SV samples per GOOSE (smaller, faster)'
              : 'Keeps every SV sample (4763 per GOOSE, very large)'}
            options={[
              { value: 'DECIMATED', label: 'Decimated' },
              { value: 'UPSTREAM_FAITHFUL', label: 'Upstream faithful' },
            ]}
            onChange={v => set('svStrategy', v)} />
          {b.svStrategy === 'DECIMATED' && (
            <NumberField label="SV samples per GOOSE" step={1} min={80} value={b.svSamplesPerGoose}
              hint="At least 80, needed for the cycle-window features"
              error={errorAt(errors, 'benign.svSamplesPerGoose')} onChange={v => set('svSamplesPerGoose', v)} />
          )}
        </div>
      </FieldGroup>
    </WizardLayout>
  );
}
