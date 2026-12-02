import type { StepId } from '../../run/runDraft';

export const STEPS: { id: StepId; label: string; path: string }[] = [
  { id: 'ied', label: 'IED Config', path: '/ied' },
  { id: 'goose', label: 'GOOSE Flow', path: '/goose' },
  { id: 'benign', label: 'Benign Traffic', path: '/benign' },
  { id: 'attacks', label: 'Attacks', path: '/attacks' },
  { id: 'generate', label: 'Generate', path: '/generate' },
];
