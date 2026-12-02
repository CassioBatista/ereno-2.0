import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { ArrowLeft as IconBack, Download as IconDownload, FileText as IconFile } from 'lucide-react';
import AppShell from '../../components/layout/AppShell';
import { Callout } from '../../components/common/Fields';
import { api } from '../../services/api';
import { useRunDraft } from '../../context/runDraftContext';
import { draftFromSpec, isActive } from '../../run/runDraft';
import type { RunDetail } from '../../types/run';
import RunStateBadge from './RunStateBadge';
import StepMeter from './StepMeter';
import { formatTime } from '../../run/format';
import { SegmentLanes, SegmentTable } from '../../components/common/RunPlan';

const STEP_LABEL: Record<string, string> = {
  create_benign: 'Generating benign traffic',
  create_attack_dataset: 'Generating attack segments',
  merge_ied_datasets: 'Merging the IED datasets',
};

/** "create_benign (IED02)" -> "Generating benign traffic · IED02". */
function stepLabel(step: string | null): string {
  if (!step) return '';
  const m = step.match(/^(\w+)(?: \((.+)\))?$/);
  if (!m) return step;
  const base = STEP_LABEL[m[1]] ?? m[1];
  return m[2] ? `${base} · ${m[2]}` : base;
}

function formatBytes(n: number) {
  if (n < 1024) return `${n} B`;
  if (n < 1024 ** 2) return `${(n / 1024).toFixed(1)} KB`;
  return `${(n / 1024 ** 2).toFixed(1)} MB`;
}

export default function RunDetailPage() {
  const { id = '' } = useParams();
  const navigate = useNavigate();
  const { catalog, replace } = useRunDraft();
  const [detail, setDetail] = useState<RunDetail | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const logRef = useRef<HTMLPreElement>(null);

  const load = useCallback(async () => {
    try {
      const d = await api.getRun(id);
      setDetail(d);
      setError(null);
      return d;
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
      return null;
    }
  }, [id]);

  useEffect(() => {
    let timer: number | undefined;
    let stopped = false;
    const tick = async () => {
      const d = await load();
      if (!stopped && (!d || isActive(d.run.state))) timer = window.setTimeout(tick, 1500);
    };
    tick();
    return () => { stopped = true; window.clearTimeout(timer); };
  }, [load]);

  useEffect(() => {
    if (logRef.current) logRef.current.scrollTop = logRef.current.scrollHeight;
  }, [detail?.logTail]);

  const run = detail?.run;
  const active = run ? isActive(run.state) : false;
  const outputs = (detail?.files ?? []).filter(f => f.path.startsWith('output/'));
  const others = (detail?.files ?? []).filter(f => !f.path.startsWith('output/') && !f.path.startsWith('steps/'));
  const spec = detail?.spec;
  // The run's own spec drawn with the same plates as the wizard's run sheet.
  const planned = spec ? draftFromSpec(spec, catalog) : null;

  const rerun = async () => {
    if (!detail?.spec) return;
    setBusy(true);
    try {
      const created = await api.createRun(detail.spec);
      navigate(`/runs/${created.id}`);
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const remove = async () => {
    if (!run) return;
    if (!active && !window.confirm('Delete this run and all its files?')) return;
    setBusy(true);
    try {
      await api.deleteRun(run.id);
      if (active) await load();
      else navigate('/runs');
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
    }
  };

  const download = (path: string) => api.download(id, path).catch(e => setError(e.message));

  return (
    <AppShell>
      <main className="flex flex-col gap-5 px-4 py-6 sm:px-8 lg:px-10 lg:py-8">
        <Link to="/runs" className="inline-flex w-fit items-center gap-1.5 text-sm font-medium text-ink-2 hover:text-benign">
          <IconBack className="h-4 w-4" aria-hidden /> All runs
        </Link>
        {error && <Callout tone="error">{error}</Callout>}
        {!detail && !error && <p className="text-sm text-muted">Loading the run…</p>}
        {run && (
          <>
            <header className="flex flex-wrap items-start justify-between gap-4">
              <div className="min-w-0">
                <div className="flex flex-wrap items-center gap-3">
                  <h1 className="eng text-[30px] font-bold leading-tight tracking-[0.06em]">{run.name || 'Untitled run'}</h1>
                  <RunStateBadge state={run.state} />
                </div>
                <span className="plate figures mt-2 inline-block px-2 py-0.5 text-[12.5px]" title="Run id">{run.id}</span>
                <dl className="mt-2 flex flex-wrap gap-x-7 gap-y-2">
                  {([
                    ['Seed', String(run.randomSeed ?? '—')],
                    ['Format', spec?.output?.format?.toUpperCase() ?? '—'],
                    ['Created', formatTime(run.createdAt)],
                    ...(run.finishedAt ? [['Finished', formatTime(run.finishedAt)]] : []),
                  ] as [string, string][]).map(([k, v]) => (
                    <div key={k}>
                      <dt className="eng text-[11px] font-medium tracking-[0.12em] text-muted">{k}</dt>
                      <dd className="figures text-[13px]">{v}</dd>
                    </div>
                  ))}
                </dl>
              </div>
              <div className="flex flex-wrap gap-2">
                {!active && detail?.spec && (
                  <>
                    <button type="button" className="btn btn-ghost" onClick={() => { replace(draftFromSpec(detail.spec!, catalog)); navigate('/ied'); }}>
                      Edit as new
                    </button>
                    <button type="button" className="btn btn-ghost" disabled={busy} onClick={rerun}>Run again</button>
                  </>
                )}
                <button type="button" className="btn btn-danger ml-2" disabled={busy} onClick={remove}>
                  {active ? 'Cancel run' : 'Delete'}
                </button>
              </div>
            </header>


            <section className="rounded-[3px] border border-line bg-sheet p-4 sm:p-5">
              <div className="mb-2 flex flex-wrap justify-between gap-2 text-[14px]">
                <span className="font-semibold">
                  {run.state === 'QUEUED' ? 'Waiting for a free worker…'
                    : run.state === 'RUNNING' ? stepLabel(run.step)
                      : run.state === 'SUCCEEDED' ? 'Finished' : run.state === 'FAILED' ? 'Failed' : 'Cancelled'}
                </span>
                <span className="figures text-[12.5px] text-muted">
                  step {run.state === 'SUCCEEDED' ? run.stepCount : Math.max(run.stepIndex, 0)} of {run.stepCount}
                </span>
              </div>
              <StepMeter run={run} />
              {run.error && run.state !== 'SUCCEEDED' && <div className="mt-4"><Callout tone="error">{run.error}</Callout></div>}
            </section>

            {planned && (
              <section aria-label="Planned segments" className="grid gap-6 rounded-[3px] border border-line bg-sheet p-4 sm:p-5 lg:grid-cols-2">
                <SegmentLanes draft={planned} />
                <SegmentTable draft={planned} />
              </section>
            )}

            {outputs.length > 0 && (
              <section className="flex flex-col gap-2">
                <h2 className="text-[15px] font-semibold">Dataset</h2>
                <div className="flex flex-wrap gap-2">
                  {outputs.map(f => (
                    <button key={f.path} type="button" className="btn btn-primary min-h-10" onClick={() => download(f.path)}>
                      <IconDownload className="h-4 w-4" aria-hidden />
                      <span className="figures text-[13px]">{f.path.replace('output/', '')}</span>
                      <span className="figures text-[12px] font-normal opacity-80">{formatBytes(f.bytes)}</span>
                    </button>
                  ))}
                </div>
              </section>
            )}

            {others.length > 0 && (
              <section className="rounded-[3px] border border-line bg-sheet">
                <h2 className="border-b border-line px-4 py-2.5 text-[15px] font-semibold sm:px-5">Run files</h2>
                <ul className="divide-y divide-line/70">
                  {others.map(f => (
                    <li key={f.path} className="flex items-center justify-between gap-3 px-4 py-2 sm:px-5">
                      <button type="button" onClick={() => download(f.path)}
                        className="figures flex min-w-0 items-center gap-2 text-left text-[13px] text-benign hover:underline">
                        <IconFile className="h-3.5 w-3.5 shrink-0" aria-hidden /> <span className="truncate">{f.path}</span>
                      </button>
                      <span className="figures shrink-0 text-[12px] text-muted">{formatBytes(f.bytes)}</span>
                    </li>
                  ))}
                </ul>
                <p className="border-t border-line px-4 py-2.5 text-[12.5px] text-muted sm:px-5">
                  <code>manifest.json</code> records the seed, the git commit of the backend and a SHA-256 for each file;{' '}
                  <code>spec.json</code> is the exact configuration, enough to regenerate this dataset.
                </p>
              </section>
            )}

            <section className="flex flex-col gap-2">
              <h2 className="text-[15px] font-semibold">Log</h2>
              <pre ref={logRef}
                className="plate max-h-96 overflow-auto whitespace-pre-wrap break-all p-4 text-[12px] leading-relaxed text-engrave [scrollbar-color:var(--color-laminate-line)_transparent]">
                {detail?.logTail || 'No output yet.'}
              </pre>
            </section>
          </>
        )}
      </main>
    </AppShell>
  );
}
