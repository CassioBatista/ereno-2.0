import { describe, expect, it } from 'vitest';
import { addIed, draftFromCatalog, newAttack } from './runDraft';
import { attackCode, planRun } from './runSheet';
import type { CatalogAttack } from '../types/run';

const replay: CatalogAttack = {
  id: 'uc01_random_replay', uc: 'uc01', attackType: 'random_replay', description: null,
  template: { attackType: 'random_replay' },
};
const grayhole: CatalogAttack = {
  id: 'uc08_grayhole', uc: 'uc08', attackType: 'grayhole', description: null,
  template: { attackType: 'grayhole' },
};

describe('planRun', () => {
  it('puts every attack on the only IED', () => {
    const d = draftFromCatalog(null);
    d.attacks = [newAttack(replay, d.ieds), newAttack(grayhole, d.ieds)];
    const plan = planRun(d);
    expect(plan.lanes).toHaveLength(1);
    expect(plan.lanes[0].segments.map(s => s.code)).toEqual(['benign', 'uc01', 'uc08']);
    expect(plan.messages).toBe(3000);
    expect(plan.attackSegments).toBe(2);
  });

  it('follows the targets with several IEDs and the benign size override', () => {
    let d = draftFromCatalog(null);
    d = addIed(d);
    d.datasetStructure = { ...d.datasetStructure, messagesPerSegment: 500, benignMessagesPerSegment: 2000 };
    const second = d.ieds[1].key;
    d.attacks = [{ ...newAttack(grayhole, d.ieds), targets: [second] }];
    const plan = planRun(d);
    expect(plan.lanes.map(l => l.messages)).toEqual([2000, 2500]);
    expect(plan.lanes[1].segments[1]).toMatchObject({ kind: 'attack', code: 'uc08', messages: 500, attackIndex: 0 });
  });

  it('drops the benign segment when it is excluded', () => {
    const d = draftFromCatalog(null);
    d.datasetStructure = { ...d.datasetStructure, includeBenignSegment: false };
    expect(planRun(d).messages).toBe(0);
  });

  it('codes attacks by their uc', () => {
    expect(attackCode('uc11_programmable', 'programmable')).toBe('uc11');
    expect(attackCode('custom', 'masquerade')).toBe('masquerade');
  });
});
