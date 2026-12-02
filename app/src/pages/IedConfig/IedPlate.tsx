import { iedLabel } from '../../run/runDraft';
import { ErrorPip } from '../../components/common/RunPlan';
import type { DraftIed } from '../../types/run';

// The selected IED's nameplate: its name engraved large, with the identity a
// subscriber uses to tell its GOOSE stream apart from the others.

export default function IedPlate({ ied, index, count, hasErrors = false }: {
  ied: DraftIed;
  index: number;
  count: number;
  hasErrors?: boolean;
}) {
  const ids: [string, string][] = [
    ['APPID', ied.gooseFlow.gooseAppid],
    ['Destination MAC', ied.gooseFlow.ethDst],
    ['goID', ied.gooseFlow.goID],
  ];
  return (
    <div className={`plate flex flex-wrap items-center gap-x-8 gap-y-3 px-5 py-4 ${hasErrors ? 'has-error' : ''}`}>
      <div className="flex items-center gap-4">
        {hasErrors ? <ErrorPip className="h-2 w-2" /> : <span className="h-2 w-2 rounded-full bg-laminate-line" aria-hidden />}
        <div>
          <span className="eng block text-[30px] font-bold leading-none tracking-[0.12em]">{iedLabel(ied, index)}</span>
          <span className="figures mt-1 block text-[11px] text-engrave-dim">stream {index + 1} of {count}</span>
        </div>
      </div>
      <dl className="flex flex-wrap gap-x-7 gap-y-2">
        {ids.map(([k, v]) => (
          <div key={k}>
            <dt className="eng text-[11px] font-medium tracking-[0.14em] text-engrave-dim">{k}</dt>
            <dd className="figures text-[13px]">{v.trim() || '—'}</dd>
          </div>
        ))}
      </dl>
      <span className="ml-auto hidden h-2 w-2 rounded-full bg-laminate-line sm:block" aria-hidden />
    </div>
  );
}
