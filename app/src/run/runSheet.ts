import type { RunDraft } from '../types/run';
import { iedLabel } from './runDraft';

// What the run will contain, read from the draft alone: one lane per IED with
// its benign segment and the attack segments that target it. Sizes are the
// planned ones from datasetStructure (the core may add or drop a message at a
// segment's edge).

export interface SheetSegment {
  kind: 'benign' | 'attack';
  /** Stable handle: "benign" or the attack's uc code (uc01…uc11). */
  code: string;
  label: string;
  messages: number;
  /** Index in draft.attacks, for attack segments. */
  attackIndex?: number;
}

export interface SheetLane {
  iedKey: string;
  name: string;
  segments: SheetSegment[];
  messages: number;
}

export interface RunSheetPlan {
  lanes: SheetLane[];
  messages: number;
  attackSegments: number;
}

/** "uc08" from a template id such as "uc08_grayhole"; falls back to the attack type. */
export function attackCode(templateId: string, attackType: unknown): string {
  return templateId.match(/^uc\d+/i)?.[0].toLowerCase() ?? String(attackType ?? 'attack');
}

export function planRun(draft: RunDraft): RunSheetPlan {
  const ds = draft.datasetStructure;
  const several = draft.ieds.length > 1;
  const attackSize = Math.max(0, Math.trunc(ds.messagesPerSegment) || 0);
  const benignSize = ds.benignMessagesPerSegment > 0 ? Math.trunc(ds.benignMessagesPerSegment) : attackSize;

  const lanes = draft.ieds.map((ied, i): SheetLane => {
    const segments: SheetSegment[] = [];
    if (ds.includeBenignSegment) {
      segments.push({ kind: 'benign', code: 'benign', label: 'Benign', messages: benignSize });
    }
    draft.attacks.forEach((a, index) => {
      if (several && !a.targets.includes(ied.key)) return;
      segments.push({
        kind: 'attack',
        code: attackCode(a.templateId, a.config.attackType),
        label: String(a.config.attackType ?? a.templateId).replace(/_/g, ' '),
        messages: attackSize,
        attackIndex: index,
      });
    });
    return { iedKey: ied.key, name: iedLabel(ied, i), segments, messages: segments.reduce((s, x) => s + x.messages, 0) };
  });

  return {
    lanes,
    messages: lanes.reduce((s, l) => s + l.messages, 0),
    attackSegments: lanes.reduce((s, l) => s + l.segments.filter(x => x.kind === 'attack').length, 0),
  };
}
