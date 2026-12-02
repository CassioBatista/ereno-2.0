import { useState, type ReactNode } from 'react';
import { errorsFor } from '../../run/runDraft';
import { planRun, type RunSheetPlan } from '../../run/runSheet';
import { formatCount } from '../../run/format';
import type { FieldError, RunDraft } from '../../types/run';
import Nameplate from './Nameplate';

// The run's content drawn as panel plates: one lane per IED of benign (blue)
// and attack (red) plates, and the segment list in tabular figures. Shared by
// the wizard's run sheet and the run page.

/** Briefly highlights its children whenever `value` changes. */
export function Readout({ value, children }: { value: string | number; children: ReactNode }) {
  const [seen, setSeen] = useState({ value, tick: 0 });
  if (seen.value !== value) setSeen({ value, tick: seen.tick + 1 });
  return <span key={seen.tick} className={seen.tick > 0 ? 'readout' : undefined}>{children}</span>;
}

/** The single error mark: a red pip, paired with the .has-error outline on its owner. */
export function ErrorPip({ className = '' }: { className?: string }) {
  return <span className={`inline-block h-1.5 w-1.5 shrink-0 rounded-full bg-attack ${className}`} role="img" aria-label="has errors" />;
}

export function SegmentLanes({ draft, plan = planRun(draft), errors = [] }: {
  draft: RunDraft;
  plan?: RunSheetPlan;
  errors?: FieldError[];
}) {
  const several = draft.ieds.length > 1;
  const widest = Math.max(1, ...plan.lanes.map(l => l.messages));
  return (
    <section aria-label="Segments per IED" className="flex flex-col gap-3.5">
      {plan.lanes.map((lane, i) => {
        const broken = errorsFor(errors, `ieds[${i}]`).length > 0;
        return (
          <div key={lane.iedKey}>
            <div className="mb-1.5 flex items-center justify-between gap-2">
              <span className="flex min-w-0 items-center gap-2">
                <Nameplate className={`max-w-full truncate ${broken ? 'has-error' : ''}`}
                  title={broken ? 'This IED has fields to fix' : undefined}>{lane.name}</Nameplate>
                {broken && <ErrorPip />}
              </span>
              <span className="figures text-[12px] text-muted"><Readout value={lane.messages}>{formatCount(lane.messages)}</Readout></span>
            </div>
            {lane.segments.length === 0 ? (
              <div className="grid h-8 place-items-center rounded-[2px] border border-dashed border-line-strong text-xs text-muted">
                No segments
              </div>
            ) : (
              <div className="flex h-8 gap-[3px]" style={{ width: `${Math.max(18, (lane.messages / widest) * 100)}%` }}>
                {lane.segments.map((s, k) => (
                  <div key={`${s.code}-${k}`} title={`${s.label} · ${formatCount(s.messages)} messages`}
                    className={`plate ${s.kind === 'attack' ? 'plate-attack' : 'plate-benign'} flex min-w-[34px] items-center justify-between gap-2 overflow-hidden px-1.5`}
                    style={{ flex: `${Math.max(s.messages, 1)} 1 0` }}>
                    <span className="eng truncate text-[12px] font-semibold">{s.code}</span>
                    <span className="figures truncate text-[11px] opacity-85">{formatCount(s.messages)}</span>
                  </div>
                ))}
              </div>
            )}
            {several && !lane.segments.some(s => s.kind === 'attack') && (
              <p className="mt-1 text-xs text-muted">No attack targets this IED; it keeps benign traffic only.</p>
            )}
          </div>
        );
      })}
    </section>
  );
}

export function SegmentTable({ draft, plan = planRun(draft) }: { draft: RunDraft; plan?: RunSheetPlan }) {
  return (
    <table className="w-full text-[13px]">
      <caption className="sr-only">Planned segments</caption>
      <thead>
        <tr className="border-b border-line text-left text-[11.5px] text-muted">
          <th scope="col" className="eng pb-1.5 font-medium">IED</th>
          <th scope="col" className="eng pb-1.5 font-medium">Segment</th>
          <th scope="col" className="eng pb-1.5 text-right font-medium">Messages</th>
        </tr>
      </thead>
      <tbody>
        {plan.lanes.flatMap(lane => lane.segments.map((s, i) => (
          <tr key={`${lane.iedKey}-${s.code}-${i}`} className="border-b border-line/70">
            <td className="figures py-1.5 pr-2 text-[12px]">{lane.name}</td>
            <td className="py-1.5 pr-2">
              <span className={`figures mr-1.5 text-[12px] font-medium ${s.kind === 'attack' ? 'text-attack-deep' : 'text-benign'}`}>{s.code}</span>
              {s.kind === 'benign' ? `${draft.benign.faultProbability}% fault` : s.label}
            </td>
            <td className="figures py-1.5 text-right text-[12px]">{formatCount(s.messages)}</td>
          </tr>
        )))}
        {plan.messages === 0 && (
          <tr><td colSpan={3} className="py-2 text-muted">No segments yet: include the benign segment or add an attack.</td></tr>
        )}
      </tbody>
      <tfoot>
        <tr>
          <th scope="row" colSpan={2} className="pt-2 text-left font-semibold">Planned messages</th>
          <td className="figures pt-2 text-right text-[13px] font-medium"><Readout value={plan.messages}>{formatCount(plan.messages)}</Readout></td>
        </tr>
      </tfoot>
    </table>
  );
}
