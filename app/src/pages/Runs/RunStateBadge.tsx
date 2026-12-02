import Nameplate, { type PlateTone } from '../../components/common/Nameplate';
import type { RunState } from '../../types/run';

const TONE: Record<RunState, PlateTone> = {
  QUEUED: 'idle',
  RUNNING: 'idle',
  SUCCEEDED: 'ok',
  FAILED: 'attack',
  CANCELLED: 'warn',
};

const LABEL: Record<RunState, string> = {
  QUEUED: 'Queued',
  RUNNING: 'Running',
  SUCCEEDED: 'Done',
  FAILED: 'Failed',
  CANCELLED: 'Cancelled',
};

export default function RunStateBadge({ state }: { state: RunState }) {
  return (
    <Nameplate tone={TONE[state]} className="gap-1.5 px-1.5 py-0 text-[12px]">
      {state === 'RUNNING' && <span className="pulse-dot h-1.5 w-1.5 rounded-full bg-warn" aria-hidden />}
      {LABEL[state]}
    </Nameplate>
  );
}
