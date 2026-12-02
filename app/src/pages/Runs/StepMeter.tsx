import type { RunStatus } from '../../types/run';

/** One cell per step of the run: done cells filled, the running one pulsing. */
export default function StepMeter({ run, className = '' }: { run: RunStatus; className?: string }) {
  const count = Math.max(run.stepCount, 1);
  const finished = run.state === 'SUCCEEDED';
  const done = finished ? count : Math.max(run.stepIndex - 1, 0);
  return (
    <div className={`flex gap-[3px] ${className}`} role="img"
      aria-label={finished ? `${count} of ${count} steps done` : `Step ${Math.max(run.stepIndex, 0)} of ${count}`}>
      {Array.from({ length: count }, (_, i) => {
        const current = run.state === 'RUNNING' && i === done;
        const failed = run.state === 'FAILED' && i === done;
        return (
          <span key={i} className={`h-2 flex-1 rounded-[1px] ${
            i < done ? (finished ? 'bg-ok' : 'bg-laminate')
              : current ? 'pulse-dot bg-laminate'
                : failed ? 'bg-attack'
                  : 'bg-line'}`} />
        );
      })}
    </div>
  );
}
