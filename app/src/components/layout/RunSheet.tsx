import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { useRunDraft } from '../../context/runDraftContext';
import { MAX_IEDS, stepForField } from '../../run/runDraft';
import { planRun } from '../../run/runSheet';
import { formatCount } from '../../run/format';
import { Readout, SegmentLanes, SegmentTable } from '../common/RunPlan';
import { STEPS } from './steps';

// The run sheet: what the dataset will contain, redrawn on every edit. Open
// errors come first, since they block generation; then the run's identity,
// the lanes of plates and the segment list summing to the planned total.

export default function RunSheet() {
  const { draft, errors, selectIed } = useRunDraft();
  const plan = planRun(draft);
  const several = draft.ieds.length > 1;
  const b = draft.benign;
  const ds = draft.datasetStructure;

  return (
    <div className="flex flex-col gap-5">
      <div>
        <h2 className="eng text-[20px] font-bold tracking-[0.1em]">Run sheet</h2>
        <p className={`text-[14px] ${draft.name.trim() ? 'text-ink-2' : 'text-muted'}`}>
          {draft.name.trim() || 'Untitled run (name it in Generate)'}
        </p>
      </div>

      {errors.length > 0 && (
        <section aria-label="Open errors" className="rounded-[3px] border border-attack bg-attack-tint p-3">
          <h3 className="eng text-[13px] font-semibold text-attack-deep">
            {errors.length} {errors.length === 1 ? 'field needs' : 'fields need'} fixing
          </h3>
          <ul className="mt-1.5 space-y-1 text-[13px] text-attack-deep">
            {errors.slice(0, 8).map(e => {
              const step = STEPS.find(s => s.id === stepForField(e.field)) ?? STEPS[4];
              const iedIndex = e.field.match(/^ieds\[(\d+)\]/)?.[1];
              const ied = iedIndex === undefined ? undefined : draft.ieds[Number(iedIndex)];
              return (
                <li key={e.field + e.message}>
                  <Link to={step.path} onClick={() => ied && selectIed(ied.key)}
                    className="font-semibold underline underline-offset-2">
                    {step.label}{ied ? ` · ${plan.lanes[Number(iedIndex)]?.name}` : ''}
                  </Link>
                  {' · '}{e.message}
                </li>
              );
            })}
            {errors.length > 8 && <li>and {errors.length - 8} more</li>}
          </ul>
        </section>
      )}

      <dl className="grid grid-cols-2 gap-x-4 gap-y-2.5">
        <Meta label="Seed"><Readout value={draft.randomSeed}>{Number.isFinite(draft.randomSeed) ? draft.randomSeed : '—'}</Readout></Meta>
        <Meta label="Format"><Readout value={draft.format}>{draft.format.toUpperCase()}</Readout></Meta>
        <Meta label="IEDs"><Readout value={draft.ieds.length}>{draft.ieds.length} of {MAX_IEDS}</Readout></Meta>
        <Meta label="Labels"><Readout value={String(ds.binaryClassification)}>{ds.binaryClassification ? 'normal / attack' : 'one per class'}</Readout></Meta>
      </dl>

      <SegmentLanes draft={draft} plan={plan} errors={errors} />
      <SegmentTable draft={draft} plan={plan} />

      <div className="space-y-1.5 text-[12.5px] text-muted">
        <p>
          Benign pool: <span className="figures text-ink-2">{formatCount(b.numberOfMessages)}</span> GOOSE from{' '}
          <span className="figures text-ink-2">{b.electricalSources}</span>,{' '}
          {b.svStrategy === 'DECIMATED' ? `${b.svSamplesPerGoose} SV samples per GOOSE` : 'every SV sample'}.
        </p>
        <p>
          {several
            ? 'Each IED is generated with its own seed, then merged by GOOSE timestamp with an iedId column before class.'
            : ds.shuffleSegments ? 'Segments are shuffled with the run seed.' : 'Segments are written in this order.'}
        </p>
      </div>
    </div>
  );
}

function Meta({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div>
      <dt className="eng text-[11px] font-medium tracking-[0.12em] text-muted">{label}</dt>
      <dd className="figures text-[13px]">{children}</dd>
    </div>
  );
}
