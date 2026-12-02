import { useId, type ReactNode } from 'react';
import { AlertTriangle as IconWarn, Info as IconInfo, OctagonAlert as IconError } from 'lucide-react';

// Small controlled inputs used by every step. `error` comes from the backend
// validator (POST /api/runs 400) and is shown under the field.

type BaseProps = {
  label: string;
  error?: string;
  hint?: ReactNode;
};

function Wrapper({ id, label, error, hint, children }: BaseProps & { id: string; children: ReactNode }) {
  return (
    <div className="flex min-w-0 flex-col">
      <label htmlFor={id} className="mb-1 text-[13px] font-medium text-ink-2">{label}</label>
      {children}
      {hint && !error && <span id={`${id}-note`} className="mt-1 text-xs text-muted">{hint}</span>}
      {error && <span id={`${id}-note`} className="mt-1 text-xs font-medium text-attack-deep">{error}</span>}
    </div>
  );
}

const inputProps = (id: string, error?: string, hint?: ReactNode) => ({
  id,
  'aria-invalid': error ? true : undefined,
  'aria-describedby': error || hint ? `${id}-note` : undefined,
});

export function TextField({ label, error, hint, value, onChange, placeholder, mono }: BaseProps & {
  value: string;
  onChange: (v: string) => void;
  placeholder?: string;
  /** Identifiers and numbers are set in the mono face. */
  mono?: boolean;
}) {
  const id = useId();
  return (
    <Wrapper id={id} label={label} error={error} hint={hint}>
      <input type="text" className={`input ${mono ? 'figures text-[13px]' : ''}`} value={value} placeholder={placeholder}
        spellCheck={mono ? false : undefined} {...inputProps(id, error, hint)} onChange={e => onChange(e.target.value)} />
    </Wrapper>
  );
}

export function NumberField({ label, error, hint, value, onChange, step, min, max }: BaseProps & {
  value: number;
  onChange: (v: number) => void;
  step?: number | 'any';
  min?: number;
  max?: number;
}) {
  const id = useId();
  return (
    <Wrapper id={id} label={label} error={error} hint={hint}>
      <input type="number" className="input figures text-[13px]" value={Number.isFinite(value) ? value : ''}
        step={step ?? 'any'} min={min} max={max} {...inputProps(id, error, hint)}
        onChange={e => onChange(e.target.value === '' ? Number.NaN : Number(e.target.value))} />
    </Wrapper>
  );
}

export function SelectField<T extends string>({ label, error, hint, value, onChange, options }: BaseProps & {
  value: T;
  onChange: (v: T) => void;
  options: { value: T; label: string }[];
}) {
  const id = useId();
  return (
    <Wrapper id={id} label={label} error={error} hint={hint}>
      <select className="input" value={value} {...inputProps(id, error, hint)} onChange={e => onChange(e.target.value as T)}>
        {options.map(o => <option key={o.value} value={o.value}>{o.label}</option>)}
      </select>
    </Wrapper>
  );
}

export function CheckboxField({ label, checked, onChange, hint }: {
  label: string;
  checked: boolean;
  onChange: (v: boolean) => void;
  hint?: string;
}) {
  return (
    <label className="flex cursor-pointer items-start gap-2.5 text-sm">
      <input type="checkbox" className="mt-0.5 shrink-0" checked={checked} onChange={e => onChange(e.target.checked)} />
      <span>
        <span className="font-medium">{label}</span>
        {hint && <span className="block text-xs text-muted">{hint}</span>}
      </span>
    </label>
  );
}

/** A titled block of related fields on the step's sheet. */
export function FieldGroup({ title, description, children, className = '' }: {
  title: string;
  description?: ReactNode;
  children: ReactNode;
  className?: string;
}) {
  return (
    <section className={`rounded-[3px] border border-line bg-sheet p-4 sm:p-5 ${className}`}>
      <h2 className="text-[15px] font-semibold">{title}</h2>
      {description && <p className="mt-0.5 text-[13px] text-muted">{description}</p>}
      <div className="mt-3.5">{children}</div>
    </section>
  );
}

const TONE = {
  note: { box: 'border-line-strong bg-sheet text-ink-2', icon: IconInfo, iconClass: 'text-benign' },
  warn: { box: 'border-warn bg-warn-tint text-warn-ink', icon: IconWarn, iconClass: 'text-warn-ink' },
  error: { box: 'border-attack bg-attack-tint text-attack-deep', icon: IconError, iconClass: 'text-attack' },
} as const;

/** An inline notice. Errors name the problem; warnings explain a consequence. */
export function Callout({ tone = 'note', children, action }: {
  tone?: keyof typeof TONE;
  children: ReactNode;
  action?: ReactNode;
}) {
  const t = TONE[tone];
  const Icon = t.icon;
  return (
    <div role={tone === 'error' ? 'alert' : undefined}
      className={`flex items-start gap-3 rounded-[3px] border px-3.5 py-2.5 text-[13.5px] ${t.box}`}>
      <Icon className={`mt-0.5 h-4 w-4 shrink-0 ${t.iconClass}`} aria-hidden />
      <div className="min-w-0 flex-1">{children}</div>
      {action}
    </div>
  );
}

export function ErrorList({ errors }: { errors: { field: string; message: string }[] }) {
  if (errors.length === 0) return null;
  return (
    <Callout tone="error">
      <ul className="space-y-0.5">
        {errors.map(e => (
          <li key={e.field + e.message}>
            {e.message} <code className="ml-1 text-[11.5px] opacity-75">{e.field}</code>
          </li>
        ))}
      </ul>
    </Callout>
  );
}
