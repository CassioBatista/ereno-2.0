import type {
  Catalog, CatalogAttack, DraftAttack, DraftIed, FieldError, GooseFlow, JsonObject, JsonValue, Reaction, RunDraft,
  RunSpec, RunState, SetupIED,
} from '../types/run';

// Pure helpers for the wizard: build a draft from the backend catalog, turn it
// into the POST /api/runs body, and route validation errors back to steps.

const FALLBACK_SETUP: SetupIED = {
  iedName: 'Protection IED', gocbRef: 'LD/LLN0$GO$gcblA', datSet: 'LD/LLN0$IntLockA',
  minTime: '4', maxTime: '1000', timestamp: '1', stNum: '1', sqNum: '1',
};

const FALLBACK_GOOSE: GooseFlow = {
  goID: 'IntLockA', ethSrc: '01:0c:cd:01:2f:80', ethDst: '01:0c:cd:01:2f:81', ethType: '0x88B8',
  gooseAppid: '0x00003001', TPID: '0x8100', ndsCom: false, test: false, cbstatus: false,
};

/** Reacts like the original IED; the backend default too. */
export const LEGACY_REACTION: Reaction = { role: 'legacy', params: {} };

function reactionOf(r: Partial<Reaction> | undefined): Reaction {
  return { role: r?.role || LEGACY_REACTION.role, params: { ...(r?.params ?? {}) } };
}

/** Same limit as the backend (RunSpecValidator.MAX_IEDS). */
export const MAX_IEDS = 16;

let keyCounter = 0;
function newKey(prefix: string): string {
  keyCounter += 1;
  return `${prefix}-${Date.now().toString(36)}-${keyCounter}`;
}

const FALLBACK: Omit<RunDraft, 'ieds'> = {
  name: '',
  randomSeed: 42,
  format: 'csv',
  benign: {
    numberOfMessages: 10000, faultProbability: 5, svStrategy: 'DECIMATED', svSamplesPerGoose: 80,
    electricalSources: 'res10', eventSchedule: 'independent', substation: {},
  },
  datasetStructure: {
    messagesPerSegment: 1000, benignMessagesPerSegment: 0, includeBenignSegment: true,
    shuffleSegments: false, binaryClassification: false,
  },
  attacks: [],
};

function pick<T extends object>(base: T, source: JsonObject | undefined): T {
  if (!source) return { ...base };
  const out = { ...base } as Record<string, unknown>;
  for (const key of Object.keys(base)) {
    const v = source[key];
    if (v === undefined || v === null) continue;
    const current = out[key];
    if (typeof current === 'string') out[key] = String(v);
    else if (typeof current === 'number') out[key] = Number(v);
    else if (typeof current === 'boolean') out[key] = Boolean(v);
  }
  return out as T;
}

/** A fresh draft whose defaults come from the core's own action configs. */
export function draftFromCatalog(catalog: Catalog | null): RunDraft {
  const d = catalog?.defaults ?? {};
  const draft: RunDraft = {
    ...FALLBACK,
    ieds: [{
      key: newKey('ied'), setupIED: pick(FALLBACK_SETUP, d.setupIED), gooseFlow: pick(FALLBACK_GOOSE, d.gooseFlow),
      reaction: reactionOf(undefined),
    }],
    benign: { ...pick(FALLBACK.benign, d.generation), substation: {} },
    datasetStructure: pick(FALLBACK.datasetStructure, d.datasetStructure),
    attacks: [],
  };
  // The shipped benign action is sized for papers (60k messages); start smaller in the UI.
  draft.benign.numberOfMessages = Math.min(draft.benign.numberOfMessages, 10000);
  draft.datasetStructure.messagesPerSegment = Math.min(draft.datasetStructure.messagesPerSegment, 1000);
  if (catalog?.electricalSources.length && !catalog.electricalSources.includes(draft.benign.electricalSources)) {
    draft.benign.electricalSources = catalog.electricalSources[0];
  }
  return draft;
}

/** A new attack; with several IEDs it starts on the first one. */
export function newAttack(template: CatalogAttack, ieds: DraftIed[] = []): DraftAttack {
  return {
    key: newKey('attack'),
    templateId: template.id,
    config: structuredClone(template.template),
    targets: ieds.length > 1 ? [ieds[0].key] : [],
  };
}

// --- IEDs ---------------------------------------------------------------------

/** "IED 3" when the name is blank. */
export function iedLabel(ied: DraftIed, index: number): string {
  return ied.setupIED.iedName.trim() || `IED ${index + 1}`;
}

const hex2 = (n: number) => n.toString(16).padStart(2, '0');

/**
 * Identity of the n-th IED (1-based): its own name, gocbRef, goID, unicast
 * source MAC, multicast destination MAC (01-0C-CD-01-xx-xx) and APPID, as a
 * subscriber needs to tell GOOSE streams apart. Timing and flags come from `base`.
 */
export function iedIdentity(n: number, base: DraftIed): Omit<DraftIed, 'key' | 'reaction'> {
  const name = `IED${String(n).padStart(2, '0')}`;
  return {
    setupIED: {
      ...base.setupIED,
      iedName: name,
      gocbRef: `${name}LD/LLN0$GO$gcb01`,
      datSet: `${name}LD/LLN0$DS01`,
      stNum: String(n),
      sqNum: '1',
    },
    gooseFlow: {
      ...base.gooseFlow,
      goID: `${name}_GOOSE01`,
      ethSrc: `02:00:00:00:${hex2(n >> 8)}:${hex2(n & 0xff)}`,
      ethDst: `01:0c:cd:01:${hex2(n >> 8)}:${hex2(n & 0xff)}`,
      gooseAppid: `0x${(0x3000 + n).toString(16).padStart(8, '0')}`,
    },
  };
}

function identityKeys(ied: Pick<DraftIed, 'setupIED' | 'gooseFlow'>): string[] {
  const appid = Number.parseInt(ied.gooseFlow.gooseAppid.replace(/^0x/i, ''), 16);
  return [
    `name:${ied.setupIED.iedName.trim().toLowerCase()}`,
    `gocb:${ied.setupIED.gocbRef.trim()}`,
    `goid:${ied.gooseFlow.goID.trim()}`,
    `appid:${Number.isNaN(appid) ? ied.gooseFlow.gooseAppid : appid}`,
    `dst:${ied.gooseFlow.ethDst.trim().toLowerCase().replace(/-/g, ':')}`,
    `src:${ied.gooseFlow.ethSrc.trim().toLowerCase().replace(/-/g, ':')}`,
  ];
}

/**
 * Adds an IED whose identity does not clash with the others. Going from one
 * IED to two, the existing attacks keep running on the first IED.
 */
export function addIed(draft: RunDraft): RunDraft {
  if (draft.ieds.length >= MAX_IEDS) return draft;
  const taken = new Set(draft.ieds.flatMap(identityKeys));
  const base = draft.ieds[draft.ieds.length - 1];
  let n = draft.ieds.length + 1;
  let identity = iedIdentity(n, base);
  while (identityKeys(identity).some(k => taken.has(k))) {
    n += 1;
    identity = iedIdentity(n, base);
  }
  const ied: DraftIed = { key: newKey('ied'), ...identity, reaction: reactionOf(undefined) };
  const first = draft.ieds[0];
  const attacks = draft.ieds.length === 1
    ? draft.attacks.map(a => (a.targets.length ? a : { ...a, targets: [first.key] }))
    : draft.attacks;
  return { ...draft, ieds: [...draft.ieds, ied], attacks };
}

/** Removes an IED (never the last one) and drops it from every attack's targets. */
export function removeIed(draft: RunDraft, key: string): RunDraft {
  if (draft.ieds.length <= 1) return draft;
  return {
    ...draft,
    ieds: draft.ieds.filter(i => i.key !== key),
    attacks: draft.attacks.map(a => ({ ...a, targets: a.targets.filter(t => t !== key) })),
  };
}

export function updateIed(draft: RunDraft, key: string, fn: (ied: DraftIed) => DraftIed): RunDraft {
  return { ...draft, ieds: draft.ieds.map(i => (i.key === key ? fn(i) : i)) };
}

/**
 * Brings a draft saved by an older UI (localStorage, presets) to the current
 * shape: one IED from the top-level setupIED/gooseFlow, attacks without targets.
 */
export function normalizeDraft(raw: unknown): RunDraft {
  const base = draftFromCatalog(null);
  if (!raw || typeof raw !== 'object') return base;
  const d = raw as Partial<RunDraft> & { setupIED?: SetupIED; gooseFlow?: GooseFlow };
  const ieds: DraftIed[] = Array.isArray(d.ieds) && d.ieds.length > 0
    ? d.ieds.map(i => ({
      key: i.key || newKey('ied'),
      setupIED: { ...FALLBACK_SETUP, ...i.setupIED },
      gooseFlow: { ...FALLBACK_GOOSE, ...i.gooseFlow },
      reaction: reactionOf(i.reaction),
    }))
    : [{
      key: newKey('ied'),
      setupIED: { ...FALLBACK_SETUP, ...d.setupIED },
      gooseFlow: { ...FALLBACK_GOOSE, ...d.gooseFlow },
      reaction: reactionOf(undefined),
    }];
  const keys = new Set(ieds.map(i => i.key));
  const { setupIED: _setup, gooseFlow: _goose, ...rest } = d;
  void _setup;
  void _goose;
  return {
    ...base,
    ...rest,
    benign: { ...base.benign, ...d.benign, substation: { ...(d.benign?.substation ?? {}) } },
    datasetStructure: { ...base.datasetStructure, ...d.datasetStructure },
    ieds,
    attacks: (d.attacks ?? []).map(a => ({
      ...a,
      targets: Array.isArray(a.targets) ? a.targets.filter(t => keys.has(t)) : [],
    })),
  };
}

/** Template keys that document a file rather than configure the attack. */
const NON_PARAMETER_KEYS = new Set(['description', 'comment', 'enabled']);

/** Keys starting with "_" are template metadata (comments, `_options`), never parameters. */
export function isMetaKey(key: string): boolean {
  return key.startsWith('_');
}

function stripDocs(config: JsonObject): JsonObject {
  const out: JsonObject = {};
  for (const [k, v] of Object.entries(config)) {
    if (NON_PARAMETER_KEYS.has(k) || isMetaKey(k)) continue;
    out[k] = v;
  }
  return out;
}

/**
 * Allowed values for a string parameter, declared by a template as
 * `"_options": {"approach": ["A", "B"]}`. Returns undefined for free text.
 */
export function optionsFor(template: JsonObject | undefined, key: string): string[] | undefined {
  const opts = template?._options;
  if (!opts || typeof opts !== 'object' || Array.isArray(opts)) return undefined;
  const list = (opts as JsonObject)[key];
  return Array.isArray(list) && list.every(v => typeof v === 'string') ? (list as string[]) : undefined;
}

export function buildRunSpec(draft: RunDraft): RunSpec {
  const several = draft.ieds.length > 1;
  const nameOf = new Map(draft.ieds.map(i => [i.key, i.setupIED.iedName.trim()]));
  return {
    name: draft.name.trim(),
    randomSeed: Math.trunc(Number(draft.randomSeed)),
    output: { format: draft.format },
    benign: { ...draft.benign, substation: { ...draft.benign.substation } },
    ieds: draft.ieds.map(i => ({
      setupIED: { ...i.setupIED }, gooseFlow: { ...i.gooseFlow },
      reaction: { role: i.reaction.role, params: { ...i.reaction.params } },
    })),
    datasetStructure: { ...draft.datasetStructure },
    attacks: draft.attacks.map(a => ({
      config: stripDocs(a.config),
      // With one IED every attack runs on it; the backend wants no targets then.
      targets: several
        ? draft.ieds.filter(i => a.targets.includes(i.key)).map(i => nameOf.get(i.key) ?? '')
        : [],
    })),
  };
}

/** Rebuilds a draft from a past run's spec ("load into wizard"). */
export function draftFromSpec(spec: RunSpec, catalog: Catalog | null): RunDraft {
  const base = draftFromCatalog(catalog);
  const baseIed = base.ieds[0];
  const source = spec.ieds?.length
    ? spec.ieds
    : [{ setupIED: spec.setupIED ?? baseIed.setupIED, gooseFlow: spec.gooseFlow ?? baseIed.gooseFlow }];
  const ieds: DraftIed[] = source.map(i => ({
    key: newKey('ied'),
    setupIED: { ...baseIed.setupIED, ...i.setupIED },
    gooseFlow: { ...baseIed.gooseFlow, ...i.gooseFlow },
    reaction: reactionOf('reaction' in i ? i.reaction : undefined),
  }));
  const keyOf = new Map(ieds.map(i => [i.setupIED.iedName.trim(), i.key]));
  return {
    name: spec.name ?? '',
    randomSeed: spec.randomSeed ?? base.randomSeed,
    format: spec.output?.format ?? base.format,
    ieds,
    benign: { ...base.benign, ...spec.benign, substation: { ...(spec.benign?.substation ?? {}) } },
    datasetStructure: { ...base.datasetStructure, ...spec.datasetStructure },
    attacks: (spec.attacks ?? []).map(a => {
      const type = String(a.config.attackType ?? '');
      const template = catalog?.attacks.find(t => t.attackType === type);
      const targets = (a.targets ?? []).map(t => keyOf.get(t.trim())).filter((k): k is string => !!k);
      return { key: newKey('attack'), templateId: template?.id ?? type, config: a.config, targets };
    }),
  };
}

export type StepId = 'ied' | 'goose' | 'benign' | 'attacks' | 'generate';

/** Which wizard step owns a field path returned by the backend validator. */
export function stepForField(field: string): StepId {
  if (/^ieds\[\d+\]\.reaction/.test(field)) return 'benign';
  if (field.startsWith('ieds')) return /^ieds\[\d+\]\.gooseFlow/.test(field) ? 'goose' : 'ied';
  if (field.startsWith('setupIED')) return 'ied';
  if (field.startsWith('gooseFlow')) return 'goose';
  if (field.startsWith('benign')) return 'benign';
  if (field.startsWith('attacks')) return 'attacks';
  return 'generate';
}

export function errorsFor(errors: FieldError[], prefix: string): FieldError[] {
  return errors.filter(e => e.field === prefix || e.field.startsWith(prefix + '.') || e.field.startsWith(prefix + '['));
}

export function errorAt(errors: FieldError[], field: string): string | undefined {
  return errors.find(e => e.field === field)?.message;
}

/** "delayMs" -> "Delay (ms)", "burstDropLen" -> "Burst drop len", "windowS" -> "Window (s)". */
export function humanize(key: string): string {
  let unit = '';
  let base = key;
  if (/[a-z]Ms$/.test(key)) { unit = ' (ms)'; base = key.slice(0, -2); }
  else if (/[a-z]S$/.test(key)) { unit = ' (s)'; base = key.slice(0, -1); }
  const words = base.replace(/_/g, ' ').replace(/([a-z0-9])([A-Z])/g, '$1 $2').toLowerCase().trim();
  return words.charAt(0).toUpperCase() + words.slice(1) + unit;
}

export function isRange(v: JsonValue): v is { min: number; max: number } {
  return typeof v === 'object' && v !== null && !Array.isArray(v)
    && typeof (v as JsonObject).min === 'number' && typeof (v as JsonObject).max === 'number'
    && Object.keys(v).length === 2;
}

export function isActive(state: RunState): boolean {
  return state === 'QUEUED' || state === 'RUNNING';
}
