import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Play as IconPlay, RotateCcw as IconReset } from 'lucide-react';
import WizardLayout from '../../components/layout/WizardLayout';
import { Callout, CheckboxField, ErrorList, FieldGroup, NumberField, SelectField, TextField } from '../../components/common/Fields';
import { useRunDraft } from '../../context/runDraftContext';
import { api, ApiError } from '../../services/api';
import { buildRunSpec, errorAt, stepForField } from '../../run/runDraft';
import type { DatasetStructure, OutputFormat } from '../../types/run';
import PresetsPanel from './PresetsPanel';

export default function GenerateStep() {
  const { draft, update, errors, setErrors, reset } = useRunDraft();
  const navigate = useNavigate();
  const [submitting, setSubmitting] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const ds = draft.datasetStructure;
  const setDs = <K extends keyof DatasetStructure>(key: K, value: DatasetStructure[K]) =>
    update(d => ({ ...d, datasetStructure: { ...d.datasetStructure, [key]: value } }));

  const generate = async () => {
    setSubmitting(true);
    setMessage(null);
    try {
      const run = await api.createRun(buildRunSpec(draft));
      setErrors([]);
      navigate(`/runs/${run.id}`);
    } catch (e) {
      if (e instanceof ApiError && e.fieldErrors.length > 0) {
        setErrors(e.fieldErrors);
        setMessage('Some fields need fixing. The steps that hold them are marked red in the sidebar, and the run sheet links to each one.');
      } else {
        setMessage(e instanceof Error ? e.message : String(e));
      }
    } finally {
      setSubmitting(false);
    }
  };

  const ownErrors = errors.filter(e => stepForField(e.field) === 'generate');

  return (
    <WizardLayout step="generate" title="Generate Dataset"
      subtitle="Dataset layout and output. The backend generates the benign traffic, then the attack segments, and keeps every file of the run."
      primaryAction={
        <button type="button" className="btn btn-primary min-h-10 px-5 text-[15px]" onClick={generate} disabled={submitting}>
          <IconPlay className="h-4 w-4" aria-hidden /> {submitting ? 'Submitting…' : 'Generate dataset'}
        </button>
      }>
      {message && <Callout tone="error">{message}</Callout>}
      <ErrorList errors={ownErrors} />

      <FieldGroup title="Output">
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 2xl:grid-cols-[2fr_1fr_1fr]">
          <TextField label="Dataset name" value={draft.name} placeholder="e.g. replay_vs_grayhole"
            error={errorAt(errors, 'name')} onChange={v => update(d => ({ ...d, name: v }))} />
          <NumberField label="Random seed" step={1} value={draft.randomSeed}
            hint="Same configuration + same seed = same dataset"
            error={errorAt(errors, 'randomSeed')} onChange={v => update(d => ({ ...d, randomSeed: v }))} />
          <SelectField<OutputFormat> label="Output format" value={draft.format}
            error={errorAt(errors, 'output.format')}
            options={[{ value: 'csv', label: 'CSV' }, { value: 'arff', label: 'ARFF (Weka)' }]}
            onChange={v => update(d => ({ ...d, format: v }))} />
        </div>
      </FieldGroup>

      <FieldGroup title="Segments" description="How the dataset is cut into labelled segments.">
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <NumberField label="Messages per attack segment" step={1} min={1} value={ds.messagesPerSegment}
            error={errorAt(errors, 'datasetStructure.messagesPerSegment')}
            onChange={v => setDs('messagesPerSegment', v)} />
          <NumberField label="Benign segment size" step={1} min={0} value={ds.benignMessagesPerSegment}
            hint="0 = same as an attack segment"
            error={errorAt(errors, 'datasetStructure.benignMessagesPerSegment')}
            onChange={v => setDs('benignMessagesPerSegment', v)} />
        </div>
        <div className="mt-4 flex flex-wrap gap-x-10 gap-y-3">
          <CheckboxField label="Include benign segment" checked={ds.includeBenignSegment}
            onChange={v => setDs('includeBenignSegment', v)} />
          <CheckboxField label="Shuffle segments" checked={ds.shuffleSegments}
            onChange={v => setDs('shuffleSegments', v)} />
          <CheckboxField label="Binary labels" hint="normal / attack" checked={ds.binaryClassification}
            onChange={v => setDs('binaryClassification', v)} />
        </div>
      </FieldGroup>

      <PresetsPanel />

      <div>
        <button type="button" className="btn btn-ghost btn-sm" onClick={() => {
          if (confirmReset()) reset();
        }}>
          <IconReset className="h-3.5 w-3.5" aria-hidden /> Reset every step to defaults
        </button>
      </div>
    </WizardLayout>
  );
}

function confirmReset(): boolean {
  // Inline confirmation keeps the flow simple; reset only touches this browser's draft.
  return window.confirm('Reset every step to the default values?');
}
