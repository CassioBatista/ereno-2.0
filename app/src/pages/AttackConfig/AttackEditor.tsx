import { useState } from 'react';
import { Check as IconCheck, Copy as IconCopy, Trash2 as IconTrash } from 'lucide-react';
import { CheckboxField, NumberField, SelectField, TextField } from '../../components/common/Fields';
import Nameplate from '../../components/common/Nameplate';
import { humanize, iedLabel, isMetaKey, isRange, optionsFor } from '../../run/runDraft';
import { attackCode } from '../../run/runSheet';
import type { CatalogAttack, DraftAttack, DraftIed, FieldError, JsonObject, JsonValue } from '../../types/run';

// Renders any attack template generically: numbers, booleans, strings, number
// lists, {min,max} ranges and nested groups. Fields come from the core's
// config/attacks/*.json, so a new parameter there shows up here unchanged.
// uc11's `rules` is edited as JSON (a visual rule editor is a later step).

const HIDDEN = new Set(['attackType', 'description', 'comment', 'enabled']);

type Props = {
  index: number;
  attack: DraftAttack;
  template?: CatalogAttack;
  errors: FieldError[];
  /** The run's IEDs; the target picker shows only when there are several. */
  ieds: DraftIed[];
  onChange: (config: JsonObject) => void;
  onTargetsChange: (targets: string[]) => void;
  onDuplicate: () => void;
  onRemove: () => void;
};

function setIn(obj: JsonObject, path: string[], value: JsonValue): JsonObject {
  const [head, ...rest] = path;
  if (rest.length === 0) return { ...obj, [head]: value };
  const child = obj[head];
  return { ...obj, [head]: setIn((child && typeof child === 'object' && !Array.isArray(child) ? child : {}) as JsonObject, rest, value) };
}

export default function AttackEditor({
  index, attack, template, errors, ieds, onChange, onTargetsChange, onDuplicate, onRemove,
}: Props) {
  const base = `attacks[${index}].config`;
  const err = (path: string[]) => errors.find(e => e.field === `${base}.${path.join('.')}`)?.message;
  const update = (path: string[], value: JsonValue) => onChange(setIn(attack.config, path, value));
  const description = template?.description ?? (typeof attack.config.description === 'string' ? attack.config.description : null);

  const renderEntries = (obj: JsonObject, path: string[]) =>
    Object.entries(obj)
      .filter(([k]) => !(path.length === 0 && HIDDEN.has(k)) && !isMetaKey(k))
      .map(([k, v]) => renderValue(k, v, [...path, k]));

  const renderValue = (key: string, value: JsonValue, path: string[]) => {
    const id = path.join('.');
    if (path.length === 1 && key === 'rules' && attack.config.attackType === 'programmable') {
      return <RulesEditor key={id} value={value} error={err(path) ?? childError(path)} onChange={v => update(path, v)} />;
    }
    if (typeof value === 'number') {
      return <NumberField key={id} label={humanize(key)} value={value} error={err(path)} onChange={v => update(path, v)} />;
    }
    if (typeof value === 'boolean') {
      return (
        <div key={id} className="flex items-end pb-1">
          <CheckboxField label={humanize(key)} checked={value} onChange={v => update(path, v)} />
        </div>
      );
    }
    const options = path.length === 1 ? optionsFor(template?.template ?? attack.config, key) : undefined;
    if (typeof value === 'string' && options) {
      const list = options.includes(value) ? options : [value, ...options];
      return (
        <SelectField<string> key={id} label={humanize(key)} value={value} error={err(path)}
          options={list.map(o => ({ value: o, label: o }))} onChange={v => update(path, v)} />
      );
    }
    if (typeof value === 'string') {
      return <TextField key={id} label={humanize(key)} value={value} error={err(path)} onChange={v => update(path, v)} />;
    }
    if (Array.isArray(value)) {
      return (
        <TextField key={id} label={humanize(key)} hint="Comma-separated numbers" error={err(path)}
          value={value.join(', ')}
          onChange={v => update(path, v.split(',').map(s => s.trim()).filter(s => s !== '').map(Number).filter(Number.isFinite))} />
      );
    }
    if (value && typeof value === 'object' && isRange(value)) {
      return (
        <div key={id} role="group" aria-label={humanize(key)} className="flex min-w-0 flex-col rounded-[2px] border border-line px-3 pb-3 pt-2">
          <span className="mb-1.5 text-[13px] font-semibold">{humanize(key)}</span>
          <div className="grid grid-cols-2 gap-2">
            <NumberField label="min" value={value.min} error={err([...path, 'min'])} onChange={v => update([...path, 'min'], v)} />
            <NumberField label="max" value={value.max} error={err([...path, 'max'])} onChange={v => update([...path, 'max'], v)} />
          </div>
        </div>
      );
    }
    if (value && typeof value === 'object') {
      return (
        <fieldset key={id} className="col-span-full rounded-[2px] border border-line px-3 pb-3">
          <legend className="px-1 text-[13px] font-semibold">{humanize(key)}</legend>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 2xl:grid-cols-3">{renderEntries(value as JsonObject, path)}</div>
        </fieldset>
      );
    }
    return null;
  };

  const childError = (path: string[]) =>
    errors.filter(e => e.field.startsWith(`${base}.${path.join('.')}.`)).map(e => `${e.field.slice(base.length + 1)}: ${e.message}`).join(' · ') || undefined;

  return (
    <article className="rounded-[3px] border border-line bg-sheet">
      <header className="flex flex-wrap items-start justify-between gap-3 border-b border-line px-4 py-3 sm:px-5">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-2.5">
            <Nameplate tone="attack">{attackCode(attack.templateId, attack.config.attackType)}</Nameplate>
            <h2 className="text-[16px] font-semibold">{String(attack.config.attackType).replace(/_/g, ' ')}</h2>
            <span className="figures text-[12px] text-muted">segment {index + 1}</span>
          </div>
          {description && <p className="mt-1 max-w-[70ch] text-[13.5px] text-ink-2">{description}</p>}
        </div>
        <div className="flex gap-2">
          <button type="button" onClick={onDuplicate} aria-label="Duplicate attack" title="Duplicate"
            className="btn btn-ghost btn-icon">
            <IconCopy className="h-4 w-4" aria-hidden />
          </button>
          <button type="button" onClick={onRemove} aria-label="Remove attack" title="Remove"
            className="btn btn-danger btn-icon ml-2">
            <IconTrash className="h-4 w-4" aria-hidden />
          </button>
        </div>
      </header>
      <div className="px-4 py-4 sm:px-5">
      {err(['attackType']) && <p className="mb-2 text-sm font-medium text-attack-deep">{err(['attackType'])}</p>}
      {ieds.length > 1 && (
        <TargetPicker ieds={ieds} targets={attack.targets} onChange={onTargetsChange}
          error={errors.filter(e => e.field === `attacks[${index}].targets`).map(e => e.message).join(' · ') || undefined} />
      )}
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 2xl:grid-cols-3">
        {renderEntries(attack.config, [])}
      </div>
      </div>
    </article>
  );
}

/** Which IEDs the attack runs on: one labelled segment in each chosen IED's stream. */
function TargetPicker({ ieds, targets, error, onChange }: {
  ieds: DraftIed[];
  targets: string[];
  error?: string;
  onChange: (targets: string[]) => void;
}) {
  const toggle = (key: string, on: boolean) =>
    onChange(on ? ieds.filter(i => i.key === key || targets.includes(i.key)).map(i => i.key) : targets.filter(t => t !== key));
  return (
    <fieldset className={`mb-4 rounded-[2px] border px-3 pb-3 ${error ? 'border-attack bg-attack-tint' : 'border-line'}`}>
      <legend className="px-1 text-[13px] font-semibold">Target IEDs</legend>
      <div className="flex flex-wrap gap-2">
        {ieds.map((ied, i) => {
          const on = targets.includes(ied.key);
          return (
            <label key={ied.key} className={`eng flex cursor-pointer items-center gap-2 rounded-[2px] border px-2.5 py-1 text-[14px] font-semibold tracking-[0.1em] transition-colors duration-150 has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-benign ${
              on ? 'plate border-laminate' : 'border-line-strong bg-field text-ink-2 hover:border-ink'}`}>
              <input type="checkbox" className="sr-only" checked={on} onChange={e => toggle(ied.key, e.target.checked)} />
              <span aria-hidden className={`grid h-3.5 w-3.5 place-items-center rounded-[1px] border ${on ? 'border-engrave bg-engrave text-ink' : 'border-line-strong'}`}>
                {on && <IconCheck className="h-3 w-3" strokeWidth={3} />}
              </span>
              {iedLabel(ied, i)}
            </label>
          );
        })}
      </div>
      {error && <p className="mt-1.5 text-xs font-medium text-attack-deep">{error}</p>}
    </fieldset>
  );
}

function RulesEditor({ value, error, onChange }: { value: JsonValue; error?: string; onChange: (v: JsonValue) => void }) {
  const [text, setText] = useState(() => JSON.stringify(value, null, 2));
  const [parseError, setParseError] = useState<string | null>(null);

  return (
    <div className="col-span-full flex flex-col">
      <span className="mb-1 text-[13px] font-medium text-ink-2">Rules (JSON)</span>
      <textarea
        aria-label="Rules (JSON)"
        aria-invalid={parseError || error ? true : undefined}
        className="input h-auto min-h-56 py-2 font-mono text-xs leading-relaxed"
        spellCheck={false}
        value={text}
        onChange={e => {
          setText(e.target.value);
          try {
            const parsed = JSON.parse(e.target.value) as JsonValue;
            setParseError(null);
            onChange(parsed);
          } catch (ex) {
            setParseError((ex as Error).message);
          }
        }}
      />
      <span className="mt-1 text-xs text-muted">
        Slots <code>{'{"r0": {op, field, value, fraction, when}}'}</code> applied in key order.
        ops: set, add, scale, drop, duplicate · fields: cbStatus, stNum, sqNum, gooseTimeAllowedtoLive, confRev, t, timestamp
        (t/timestamp in seconds, add only) · when.cmp: always, eq, ne, gt, lt, gte, lte.
      </span>
      {parseError && <span className="mt-1 text-xs font-medium text-attack-deep">Invalid JSON: {parseError}</span>}
      {!parseError && error && <span className="mt-1 text-xs font-medium text-attack-deep">{error}</span>}
    </div>
  );
}
