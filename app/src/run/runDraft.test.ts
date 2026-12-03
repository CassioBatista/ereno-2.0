import { describe, expect, it } from 'vitest';
import {
  addIed, buildRunSpec, draftFromCatalog, draftFromSpec, errorsFor, humanize, isMetaKey, isRange, newAttack,
  normalizeDraft, optionsFor, removeIed, stepForField, updateIed,
} from './runDraft';
import type { Catalog, RunSpec } from '../types/run';

const catalog: Catalog = {
  attacks: [
    {
      id: 'uc01_random_replay', uc: 'uc01', attackType: 'random_replay', description: null,
      template: { attackType: 'random_replay', enabled: true, delayMs: { min: 50, max: 500 }, reorderProb: 0.05 },
    },
    {
      id: 'uc08_grayhole', uc: 'uc08', attackType: 'grayhole', description: 'Selective dropping',
      template: { attackType: 'grayhole', description: 'Selective dropping', comment: 'docs', dropRate: { min: 0.25, max: 0.35 } },
    },
  ],
  electricalSources: ['res10', 'res50'],
  svStrategies: ['DECIMATED', 'UPSTREAM_FAITHFUL'],
  formats: ['csv', 'arff'],
  defaults: {
    generation: { numberOfMessages: 60000, faultProbability: 5, svStrategy: 'DECIMATED', svSamplesPerGoose: 80 },
    gooseFlow: { goID: 'IntLockA', ethSrc: '01:0c:cd:01:2f:80', ndsCom: true, numberOfMessages: 1000000 },
    setupIED: { iedName: 'Protection IED', minTime: '4', maxTime: '1000' },
    datasetStructure: { messagesPerSegment: 100000, includeBenignSegment: true },
  },
};

describe('draftFromCatalog', () => {
  it('takes defaults from the core and caps the paper-sized volumes', () => {
    const d = draftFromCatalog(catalog);
    expect(d.ieds).toHaveLength(1);
    expect(d.ieds[0].setupIED.iedName).toBe('Protection IED');
    expect(d.ieds[0].gooseFlow.ndsCom).toBe(true);
    expect(d.ieds[0].gooseFlow).not.toHaveProperty('numberOfMessages');
    expect(d.benign.numberOfMessages).toBe(10000);
    expect(d.datasetStructure.messagesPerSegment).toBe(1000);
    expect(d.benign.electricalSources).toBe('res10');
    expect(d.randomSeed).toBe(42);
  });

  it('works without a catalog (backend offline)', () => {
    const d = draftFromCatalog(null);
    expect(d.ieds[0].gooseFlow.ethType).toBe('0x88B8');
    expect(d.attacks).toEqual([]);
  });
});

describe('buildRunSpec', () => {
  it('produces the POST /api/runs body in the core schema', () => {
    const d = draftFromCatalog(catalog);
    d.name = '  my dataset ';
    d.format = 'arff';
    d.attacks = [newAttack(catalog.attacks[0]), newAttack(catalog.attacks[1])];
    const spec = buildRunSpec(d);

    expect(spec.name).toBe('my dataset');
    expect(spec.output).toEqual({ format: 'arff' });
    expect(spec.randomSeed).toBe(42);
    expect(spec.ieds?.[0].gooseFlow.goID).toBe('IntLockA');
    expect(spec).not.toHaveProperty('setupIED');
    expect(spec.attacks).toHaveLength(2);
    // one IED: attacks carry no targets, exactly what the backend expects
    expect(spec.attacks[0].targets).toEqual([]);
    expect(spec.attacks[0].config).toEqual({ attackType: 'random_replay', delayMs: { min: 50, max: 500 }, reorderProb: 0.05 });
    // documentation keys are not parameters
    expect(spec.attacks[1].config).toEqual({ attackType: 'grayhole', dropRate: { min: 0.25, max: 0.35 } });
  });

  it('does not share state between an attack and its template', () => {
    const a = newAttack(catalog.attacks[0]);
    (a.config.delayMs as { min: number }).min = 1;
    expect((catalog.attacks[0].template.delayMs as { min: number }).min).toBe(50);
  });

  it('round-trips through draftFromSpec', () => {
    const d = draftFromCatalog(catalog);
    d.attacks = [newAttack(catalog.attacks[1])];
    d.randomSeed = 7;
    const back = draftFromSpec(buildRunSpec(d), catalog);
    expect(back.randomSeed).toBe(7);
    expect(back.attacks[0].templateId).toBe('uc08_grayhole');
    expect(buildRunSpec(back)).toEqual(buildRunSpec(d));
  });
});

describe('several IEDs', () => {
  it('adds IEDs with their own identity and keeps existing attacks on the first IED', () => {
    let d = draftFromCatalog(catalog);
    d.attacks = [newAttack(catalog.attacks[0])];
    d = addIed(addIed(d));
    expect(d.ieds.map(i => i.setupIED.iedName)).toEqual(['Protection IED', 'IED02', 'IED03']);
    const second = d.ieds[1];
    expect(second.setupIED.gocbRef).toBe('IED02LD/LLN0$GO$gcb01');
    expect(second.gooseFlow.goID).toBe('IED02_GOOSE01');
    expect(second.gooseFlow.ethDst).toBe('01:0c:cd:01:00:02');
    expect(second.gooseFlow.ethSrc).toBe('02:00:00:00:00:02');
    expect(second.gooseFlow.gooseAppid).toBe('0x00003002');
    // timing and flags come from the IED it was added after
    expect(second.setupIED.maxTime).toBe(d.ieds[0].setupIED.maxTime);
    expect(d.attacks[0].targets).toEqual([d.ieds[0].key]);
    const ids = d.ieds.map(i => i.gooseFlow.gooseAppid);
    expect(new Set(ids).size).toBe(3);
  });

  it('skips identities that are already taken', () => {
    let d = draftFromCatalog(catalog);
    d.ieds[0].gooseFlow.gooseAppid = '0x3002';
    d = addIed(d);
    expect(d.ieds[1].gooseFlow.gooseAppid).toBe('0x00003003');
    expect(d.ieds[1].setupIED.iedName).toBe('IED03');
  });

  it('sends targets as IED names and drops removed IEDs from them', () => {
    let d = addIed(addIed(draftFromCatalog(catalog)));
    const [a, b, c] = d.ieds;
    d.attacks = [{ ...newAttack(catalog.attacks[1], d.ieds), targets: [c.key, a.key] }];
    let spec = buildRunSpec(d);
    expect(spec.ieds).toHaveLength(3);
    expect(spec.attacks[0].targets).toEqual(['Protection IED', 'IED03']); // in IED order
    d = removeIed(d, c.key);
    spec = buildRunSpec(d);
    expect(spec.attacks[0].targets).toEqual(['Protection IED']);
    expect(d.ieds.map(i => i.key)).toEqual([a.key, b.key]);
  });

  it('starts new attacks on the first IED when there are several', () => {
    const d = addIed(draftFromCatalog(catalog));
    expect(newAttack(catalog.attacks[0], d.ieds).targets).toEqual([d.ieds[0].key]);
    expect(newAttack(catalog.attacks[0], d.ieds.slice(0, 1)).targets).toEqual([]);
  });

  it('never removes the last IED', () => {
    const d = draftFromCatalog(catalog);
    expect(removeIed(d, d.ieds[0].key)).toBe(d);
  });

  it('round-trips a multi-IED spec through draftFromSpec', () => {
    const d = addIed(draftFromCatalog(catalog));
    d.attacks = [{ ...newAttack(catalog.attacks[0], d.ieds), targets: [d.ieds[1].key] }];
    const spec = buildRunSpec(d);
    expect(buildRunSpec(draftFromSpec(spec, catalog))).toEqual(spec);
  });

  it('sends each IED reaction and the substation timings of a shared schedule, and loads them back', () => {
    let d = addIed(draftFromCatalog(catalog));
    expect(d.ieds.map(i => i.reaction.role)).toEqual(['legacy', 'legacy']);
    d = updateIed(d, d.ieds[1].key, i => ({ ...i, reaction: { role: 'bcu', params: { debounceMs: [3, 6] } } }));
    d = { ...d, benign: { ...d.benign, eventSchedule: 'shared', substation: { deadTimeMs: [450, 550] } } };
    const spec = buildRunSpec(d);
    expect(spec.benign.eventSchedule).toBe('shared');
    expect(spec.benign.substation).toEqual({ deadTimeMs: [450, 550] });
    expect(spec.ieds?.[1].reaction).toEqual({ role: 'bcu', params: { debounceMs: [3, 6] } });
    expect(buildRunSpec(draftFromSpec(spec, catalog))).toEqual(spec);
  });

  it('loads specs from runs made before multi-IED support', () => {
    const old = {
      name: 'old', randomSeed: 3, output: { format: 'csv' },
      benign: draftFromCatalog(catalog).benign,
      setupIED: { ...draftFromCatalog(catalog).ieds[0].setupIED, iedName: 'Old IED' },
      gooseFlow: draftFromCatalog(catalog).ieds[0].gooseFlow,
      datasetStructure: draftFromCatalog(catalog).datasetStructure,
      attacks: [{ config: { attackType: 'grayhole' } }],
    } as RunSpec;
    const d = draftFromSpec(old, catalog);
    expect(d.ieds).toHaveLength(1);
    expect(d.ieds[0].setupIED.iedName).toBe('Old IED');
    expect(d.attacks[0].targets).toEqual([]);
  });

  it('migrates drafts saved by the one-IED wizard', () => {
    const stored = {
      name: 'saved', randomSeed: 9, format: 'arff',
      setupIED: { iedName: 'Saved IED' }, gooseFlow: { goID: 'SavedGo' },
      benign: { numberOfMessages: 500 }, datasetStructure: {},
      attacks: [{ key: 'a', templateId: 'uc08_grayhole', config: { attackType: 'grayhole' } }],
    };
    const d = normalizeDraft(stored);
    expect(d).not.toHaveProperty('setupIED');
    expect(d.ieds[0].setupIED.iedName).toBe('Saved IED');
    expect(d.ieds[0].setupIED.maxTime).toBe('1000');
    expect(d.ieds[0].gooseFlow.goID).toBe('SavedGo');
    expect(d.benign.numberOfMessages).toBe(500);
    expect(d.benign.svStrategy).toBe('DECIMATED');
    // Drafts saved before the shared fault schedule existed keep the legacy behaviour.
    expect(d.benign.eventSchedule).toBe('independent');
    expect(d.ieds[0].reaction).toEqual({ role: 'legacy', params: {} });
    expect(d.attacks[0].targets).toEqual([]);
    expect(d.format).toBe('arff');
  });
});

describe('error routing', () => {
  it('maps backend field paths to wizard steps', () => {
    expect(stepForField('ieds[1].setupIED.gocbRef')).toBe('ied');
    expect(stepForField('ieds[0].gooseFlow.ethDst')).toBe('goose');
    expect(stepForField('ieds[2]')).toBe('ied');
    expect(stepForField('attacks[0].targets')).toBe('attacks');
    expect(stepForField('setupIED.minTime')).toBe('ied');
    expect(stepForField('gooseFlow.ethSrc')).toBe('goose');
    expect(stepForField('benign.electricalSources')).toBe('benign');
    expect(stepForField('ieds[1].reaction.params.debounceMs')).toBe('benign');
    expect(stepForField('attacks[1].config.delayMs.max')).toBe('attacks');
    expect(stepForField('randomSeed')).toBe('generate');
    expect(stepForField('datasetStructure.messagesPerSegment')).toBe('generate');
  });

  it('filters errors by prefix', () => {
    const errs = [
      { field: 'attacks', message: 'Add at least one attack' },
      { field: 'attacks[0].config.x', message: 'bad' },
      { field: 'benign.numberOfMessages', message: 'Required' },
    ];
    expect(errorsFor(errs, 'attacks')).toHaveLength(2);
    expect(errorsFor(errs, 'benign')).toHaveLength(1);
  });
});

describe('labels', () => {
  it('humanizes template keys with units', () => {
    expect(humanize('delayMs')).toBe('Delay (ms)');
    expect(humanize('windowS')).toBe('Window (s)');
    expect(humanize('burstDropLen')).toBe('Burst drop len');
    expect(humanize('lambda')).toBe('Lambda');
  });

  it('recognizes {min,max} ranges only', () => {
    expect(isRange({ min: 1, max: 2 })).toBe(true);
    expect(isRange({ min: 1, max: 2, gapMs: { min: 1, max: 2 } })).toBe(false);
    expect(isRange([1, 2])).toBe(false);
  });
});

describe('template metadata', () => {
  const uc09 = {
    attackType: 'oriented_grayhole', approach: 'RANDOMIC_MESSAGE', discardProb: 0.15,
    burstLen: { min: 5, max: 5 },
    _options: { approach: ['RANDOMIC_MESSAGE', 'RANDOMIC_BURST', 'DETERMINISTIC_BURST'] },
    _comment_x: 'note',
  };

  it('reads select options declared in _options', () => {
    expect(optionsFor(uc09, 'approach')).toEqual(['RANDOMIC_MESSAGE', 'RANDOMIC_BURST', 'DETERMINISTIC_BURST']);
    expect(optionsFor(uc09, 'discardProb')).toBeUndefined();
    expect(optionsFor(undefined, 'approach')).toBeUndefined();
  });

  it('never sends metadata keys to the backend', () => {
    const d = draftFromCatalog(catalog);
    d.attacks = [{ key: 'k', templateId: 'uc09_oriented_grayhole', config: uc09, targets: [] }];
    expect(buildRunSpec(d).attacks[0].config).toEqual({
      attackType: 'oriented_grayhole', approach: 'RANDOMIC_MESSAGE', discardProb: 0.15, burstLen: { min: 5, max: 5 },
    });
    expect(isMetaKey('_options')).toBe(true);
    expect(isMetaKey('approach')).toBe(false);
  });
});
