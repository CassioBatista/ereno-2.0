import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Plus as IconPlus } from 'lucide-react';
import AppShell from '../../components/layout/AppShell';
import { Callout } from '../../components/common/Fields';
import { api } from '../../services/api';
import type { RunStatus } from '../../types/run';
import RunStateBadge from './RunStateBadge';
import StepMeter from './StepMeter';
import { isActive } from '../../run/runDraft';
import { formatTime } from '../../run/format';

export default function RunsPage() {
  const [runs, setRuns] = useState<RunStatus[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let timer: number | undefined;
    let stopped = false;
    const load = async () => {
      try {
        const list = await api.listRuns();
        if (stopped) return;
        setRuns(list);
        setError(null);
        timer = window.setTimeout(load, list.some(r => isActive(r.state)) ? 2000 : 10000);
      } catch (e) {
        if (stopped) return;
        setError(e instanceof Error ? e.message : String(e));
        timer = window.setTimeout(load, 5000);
      }
    };
    load();
    return () => { stopped = true; window.clearTimeout(timer); };
  }, []);

  return (
    <AppShell>
      <main className="px-4 py-6 sm:px-8 lg:px-10 lg:py-8">
        <header className="mb-6 flex flex-wrap items-end justify-between gap-4">
          <div>
            <h1 className="eng text-[30px] font-bold leading-tight tracking-[0.06em]">Runs</h1>
            <p className="mt-1 text-[15px] text-ink-2">Every dataset generation, newest first. Open one to follow it and download its files.</p>
          </div>
          <Link to="/ied" className="btn btn-primary"><IconPlus className="h-4 w-4" aria-hidden /> New dataset</Link>
        </header>

        {error && <div className="mb-4"><Callout tone="error">{error}</Callout></div>}
        {runs === null && !error && <p className="text-sm text-muted">Loading runs…</p>}
        {runs?.length === 0 && (
          <div className="rounded-[3px] border border-dashed border-line-strong px-6 py-12 text-center">
            <p className="font-semibold">No runs yet</p>
            <p className="mt-1 text-[14px] text-muted">Configure a dataset and generate it; every run and its files are kept here.</p>
          </div>
        )}
        {runs && runs.length > 0 && (
          <>
          <ul className="flex flex-col gap-2 sm:hidden">
            {runs.map(r => (
              <li key={r.id}>
                <Link to={`/runs/${r.id}`} className="block rounded-[3px] border border-line bg-sheet px-4 py-3 hover:bg-field">
                  <span className="flex items-start justify-between gap-3">
                    <span className="min-w-0">
                      <span className="block truncate font-semibold">{r.name || 'Untitled run'}</span>
                      <span className="figures block text-[11.5px] text-muted">{r.id}</span>
                    </span>
                    <RunStateBadge state={r.state} />
                  </span>
                  <StepMeter run={r} className="mt-2.5" />
                  <span className="figures mt-2 flex justify-between gap-3 text-[12px] text-ink-2">
                    <span>seed {r.randomSeed}</span>
                    <span>{formatTime(r.createdAt)}</span>
                  </span>
                </Link>
              </li>
            ))}
          </ul>
          <div className="hidden overflow-x-auto rounded-[3px] border border-line bg-sheet sm:block">
            <table className="w-full min-w-[760px] text-[14px]">
              <thead>
                <tr className="border-b border-line text-left text-[12px] text-muted">
                  <th scope="col" className="eng px-4 py-2.5 font-medium">Run</th>
                  <th scope="col" className="eng px-4 py-2.5 font-medium">State</th>
                  <th scope="col" className="eng px-4 py-2.5 font-medium">Progress</th>
                  <th scope="col" className="eng px-4 py-2.5 text-right font-medium">Seed</th>
                  <th scope="col" className="eng px-4 py-2.5 font-medium">Created</th>
                </tr>
              </thead>
              <tbody>
                {runs.map(r => (
                  <tr key={r.id} className="border-b border-line/70 last:border-0 hover:bg-field">
                    <td className="px-4 py-2.5">
                      <Link to={`/runs/${r.id}`} className="font-semibold hover:text-benign hover:underline">{r.name || 'Untitled run'}</Link>
                      <span className="figures block text-[11.5px] text-muted">{r.id}</span>
                    </td>
                    <td className="px-4 py-2.5"><RunStateBadge state={r.state} /></td>
                    <td className="px-4 py-2.5">
                      <StepMeter run={r} className="w-40" />
                      <span className="mt-1 block max-w-xs truncate text-[12px] text-muted" title={r.error ?? r.step ?? undefined}>
                        {r.state === 'RUNNING' ? `${r.stepIndex} of ${r.stepCount} · ${r.step}` : r.state === 'SUCCEEDED' ? `${r.stepCount} steps` : r.error ?? ''}
                      </span>
                    </td>
                    <td className="figures px-4 py-2.5 text-right text-[13px]">{r.randomSeed}</td>
                    <td className="figures whitespace-nowrap px-4 py-2.5 text-[12.5px] text-ink-2">{formatTime(r.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          </>
        )}
      </main>
    </AppShell>
  );
}
