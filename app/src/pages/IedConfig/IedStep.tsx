import { Server as IconServer } from 'lucide-react';
import WizardLayout from '../../components/layout/WizardLayout';
import { ErrorList, TextField } from '../../components/common/Fields';
import { useRunDraft } from '../../context/runDraftContext';
import { errorAt, errorsFor, updateIed } from '../../run/runDraft';
import type { SetupIED } from '../../types/run';
import IedTabs from './IedTabs';

const FIELDS: { key: keyof SetupIED; label: string; hint?: string }[] = [
  { key: 'iedName', label: 'IED name', hint: 'Also the iedId column of a multi-IED dataset' },
  { key: 'gocbRef', label: 'GoCB reference', hint: 'e.g. LD/LLN0$GO$gcblA' },
  { key: 'datSet', label: 'Data set', hint: 'e.g. LD/LLN0$IntLockA' },
  { key: 'minTime', label: 'Min time (ms)', hint: 'Fastest retransmission interval' },
  { key: 'maxTime', label: 'Max time (ms)', hint: 'Heartbeat interval when nothing changes' },
  { key: 'timestamp', label: 'Initial timestamp (s)' },
  { key: 'stNum', label: 'Initial stNum' },
  { key: 'sqNum', label: 'Initial sqNum' },
];

export default function IedStep() {
  const { draft, update, errors, selectedIed } = useRunDraft();
  const index = Math.max(0, draft.ieds.findIndex(i => i.key === selectedIed));
  const ied = draft.ieds[index];
  const prefix = `ieds[${index}].`;
  const set = (key: keyof SetupIED, value: string) =>
    update(d => updateIed(d, ied.key, i => ({ ...i, setupIED: { ...i.setupIED, [key]: value } })));

  return (
    <WizardLayout step="ied" icon={<IconServer className="w-5 h-5" />} title="IED Configuration"
      subtitle="The protection IEDs that publish GOOSE messages. Each IED is one GOOSE stream with its own identity.">
      <IedTabs editable />
      {draft.ieds.length > 1 && (
        <p className="text-sm text-gray-600 mb-3">
          Each IED is generated on its own, with its own seed, and the datasets are merged by GOOSE
          timestamp with an <code>iedId</code> column. Consistency features (stDiff, sqDiff, timestampDiff…)
          compare each message with the previous one of the same IED. Faults are not yet synchronised across IEDs.
        </p>
      )}
      <ErrorList errors={[
        ...errorsFor(errors, `${prefix}setupIED`),
        ...errors.filter(e => e.field === `ieds[${index}]` || e.field === 'ieds'),
      ]} />
      <div className="border border-blue-500 rounded-md p-4 sm:p-6 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
        {FIELDS.map(f => (
          <TextField key={f.key} label={f.label} hint={f.hint} value={ied.setupIED[f.key]}
            error={errorAt(errors, `${prefix}setupIED.${f.key}`)} onChange={v => set(f.key, v)} />
        ))}
      </div>
    </WizardLayout>
  );
}
