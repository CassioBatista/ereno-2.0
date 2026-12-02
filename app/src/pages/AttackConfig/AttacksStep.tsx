import { useState } from 'react';
import { Plus as IconPlus } from 'lucide-react';
import WizardLayout from '../../components/layout/WizardLayout';
import { Callout, ErrorList } from '../../components/common/Fields';
import { useRunDraft } from '../../context/runDraftContext';
import { newAttack } from '../../run/runDraft';
import AttackEditor from './AttackEditor';

export default function AttacksStep() {
  const { draft, update, errors, catalog } = useRunDraft();
  const templates = catalog?.attacks ?? [];
  const [selected, setSelected] = useState('');
  const chosen = selected || templates[0]?.id || '';
  const segment = draft.datasetStructure.messagesPerSegment;

  const add = () => {
    const t = templates.find(x => x.id === chosen);
    if (t) update(d => ({ ...d, attacks: [...d.attacks, newAttack(t, d.ieds)] }));
  };

  const listErrors = errors.filter(e => e.field === 'attacks');

  return (
    <WizardLayout step="attacks" title="Attacks"
      subtitle="Each attack becomes one labelled segment of the dataset. Parameters come from the core's attack templates.">
      <ErrorList errors={listErrors} />

      <div className="flex flex-wrap items-end gap-2 rounded-[3px] border border-line bg-sheet p-4">
        <div className="flex min-w-64 flex-1 flex-col sm:max-w-md">
          <label htmlFor="attack-template" className="mb-1 text-[13px] font-medium text-ink-2">Attack template</label>
          <select id="attack-template" className="input" value={chosen}
            onChange={e => setSelected(e.target.value)} disabled={templates.length === 0}>
            {templates.length === 0 && <option value="">Loading the catalog…</option>}
            {templates.map(t => (
              <option key={t.id} value={t.id}>{t.uc.toUpperCase()} · {t.id.replace(/^uc\d+_/, '').replace(/_/g, ' ')}</option>
            ))}
          </select>
        </div>
        <button type="button" className="btn btn-primary" onClick={add} disabled={!chosen}>
          <IconPlus className="h-4 w-4" aria-hidden /> Add attack
        </button>
      </div>

      {draft.ieds.length > 1 && (
        <Callout tone="warn">
          Each attack runs on the IEDs you tick; the other IEDs keep only benign traffic. When only some IEDs are
          attacked, identity columns (<code>iedId</code>, <code>goID</code>, MACs, APPID…) can give the label away:
          vary the targets or leave those columns out when training.
        </Callout>
      )}

      {draft.attacks.length === 0 && templates.length > 0 && (
        <div className="rounded-[3px] border border-dashed border-line-strong px-6 py-10 text-center">
          <p className="font-semibold">No attack segments yet</p>
          <p className="mx-auto mt-1 max-w-md text-[14px] text-muted">
            Pick a template above and add it. Each attack adds a labelled segment of{' '}
            <span className="figures">{segment.toLocaleString('en-US')}</span> messages to the IEDs it targets.
          </p>
        </div>
      )}

      {draft.attacks.map((a, i) => (
        <AttackEditor
          key={a.key}
          index={i}
          attack={a}
          template={templates.find(t => t.id === a.templateId)}
          errors={errors}
          ieds={draft.ieds}
          onChange={config => update(d => ({
            ...d, attacks: d.attacks.map(x => (x.key === a.key ? { ...x, config } : x)),
          }))}
          onTargetsChange={targets => update(d => ({
            ...d, attacks: d.attacks.map(x => (x.key === a.key ? { ...x, targets } : x)),
          }))}
          onDuplicate={() => update(d => {
            const copy = { ...a, key: `${a.key}-copy-${Date.now().toString(36)}`, config: structuredClone(a.config) };
            const attacks = [...d.attacks];
            attacks.splice(i + 1, 0, copy);
            return { ...d, attacks };
          })}
          onRemove={() => update(d => ({ ...d, attacks: d.attacks.filter(x => x.key !== a.key) }))}
        />
      ))}
    </WizardLayout>
  );
}
