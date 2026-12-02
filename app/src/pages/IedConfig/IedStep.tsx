import WizardLayout from '../../components/layout/WizardLayout';
import { Callout, ErrorList, FieldGroup, TextField } from '../../components/common/Fields';
import { useRunDraft } from '../../context/runDraftContext';
import { errorAt, errorsFor, updateIed } from '../../run/runDraft';
import type { SetupIED } from '../../types/run';
import IedTabs from './IedTabs';
import IedPlate from './IedPlate';

type Field = { key: keyof SetupIED; label: string; hint?: string; mono?: boolean };

const IDENTITY: Field[] = [
  { key: 'iedName', label: 'IED name', hint: 'Also the iedId column of a multi-IED dataset' },
  { key: 'gocbRef', label: 'GoCB reference', hint: 'e.g. LD/LLN0$GO$gcblA', mono: true },
  { key: 'datSet', label: 'Data set', hint: 'e.g. LD/LLN0$IntLockA', mono: true },
];
const TIMING: Field[] = [
  { key: 'minTime', label: 'Min time (ms)', hint: 'Fastest retransmission interval', mono: true },
  { key: 'maxTime', label: 'Max time (ms)', hint: 'Heartbeat interval when nothing changes', mono: true },
];
const COUNTERS: Field[] = [
  { key: 'timestamp', label: 'Initial timestamp (s)', mono: true },
  { key: 'stNum', label: 'Initial stNum', mono: true },
  { key: 'sqNum', label: 'Initial sqNum', mono: true },
];

export default function IedStep() {
  const { draft, update, errors, selectedIed } = useRunDraft();
  const index = Math.max(0, draft.ieds.findIndex(i => i.key === selectedIed));
  const ied = draft.ieds[index];
  const prefix = `ieds[${index}].`;
  const set = (key: keyof SetupIED, value: string) =>
    update(d => updateIed(d, ied.key, i => ({ ...i, setupIED: { ...i.setupIED, [key]: value } })));
  const field = (f: Field) => (
    <TextField key={f.key} label={f.label} hint={f.hint} mono={f.mono} value={ied.setupIED[f.key]}
      error={errorAt(errors, `${prefix}setupIED.${f.key}`)} onChange={v => set(f.key, v)} />
  );

  return (
    <WizardLayout step="ied" title="IED Configuration"
      subtitle="The protection IEDs that publish GOOSE. Each IED is one GOOSE stream with its own identity.">
      <IedTabs editable />
      <IedPlate ied={ied} index={index} count={draft.ieds.length} hasErrors={errorsFor(errors, `ieds[${index}]`).length > 0} />
      <ErrorList errors={[
        ...errorsFor(errors, `${prefix}setupIED`),
        ...errors.filter(e => e.field === `ieds[${index}]` || e.field === 'ieds'),
      ]} />
      <FieldGroup title="Identity">
        <div className="grid grid-cols-1 gap-4 md:grid-cols-[1fr_1.4fr_1.4fr]">{IDENTITY.map(field)}</div>
      </FieldGroup>
      <div className="grid grid-cols-1 gap-4 2xl:grid-cols-[2fr_3fr]">
        <FieldGroup title="Timing">
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">{TIMING.map(field)}</div>
        </FieldGroup>
        <FieldGroup title="Initial counters">
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">{COUNTERS.map(field)}</div>
        </FieldGroup>
      </div>
      {draft.ieds.length > 1 && (
        <Callout>
          Each IED is generated on its own, with its own seed, and the datasets are merged by GOOSE timestamp with
          an <code>iedId</code> column. Consistency features (stDiff, sqDiff, timestampDiff…) compare each message with
          the previous one of the same IED. Faults are not yet synchronised across IEDs.
        </Callout>
      )}
    </WizardLayout>
  );
}
