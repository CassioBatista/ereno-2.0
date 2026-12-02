import type { ReactNode } from 'react';
import { useNavigate } from 'react-router-dom';
import { ArrowLeft as IconPrev, ArrowRight as IconNext } from 'lucide-react';
import AppShell from './AppShell';
import RunSheet from './RunSheet';
import { Callout } from '../common/Fields';
import { useRunDraft } from '../../context/runDraftContext';
import type { StepId } from '../../run/runDraft';
import { STEPS } from './steps';

type Props = {
  step: StepId;
  title: string;
  subtitle: ReactNode;
  children: ReactNode;
  /** Replaces the default "Next" button on the last step. */
  primaryAction?: ReactNode;
};

/** A wizard step: the work area in the middle and the run sheet on the right. */
export default function WizardLayout({ step, title, subtitle, children, primaryAction }: Props) {
  const navigate = useNavigate();
  const { catalogError, reloadCatalog } = useRunDraft();
  const index = STEPS.findIndex(s => s.id === step);
  const prev = STEPS[index - 1];
  const next = STEPS[index + 1];

  return (
    <AppShell>
      <div className="min-[1180px]:grid min-[1180px]:grid-cols-[minmax(0,1fr)_360px] 2xl:grid-cols-[minmax(0,1fr)_400px]">
        <main className="flex min-h-screen flex-col px-4 pt-6 sm:px-8 lg:px-10 lg:pt-8">
          <header className="mb-5 max-w-3xl">
            <h1 className="eng text-[30px] font-bold leading-tight tracking-[0.06em]">{title}</h1>
            <p className="mt-1 text-[15px] text-ink-2">{subtitle}</p>
          </header>

          {catalogError && (
            <div className="mb-4">
              <Callout tone="warn" action={<button type="button" className="btn btn-ghost btn-sm" onClick={reloadCatalog}>Retry</button>}>
                {catalogError} Start it with <code>./dev.ps1</code> (or <code>./dev.sh</code>) from the repository root.
              </Callout>
            </div>
          )}

          <div className="flex flex-1 flex-col gap-4">{children}</div>

          <footer className="sticky bottom-0 z-10 -mx-4 mt-8 flex items-center justify-between gap-4 border-t border-line bg-panel px-4 py-3 sm:-mx-8 sm:px-8 lg:-mx-10 lg:px-10">
            {prev ? (
              <button type="button" className="btn btn-ghost" onClick={() => navigate(prev.path)}>
                <IconPrev className="h-4 w-4" aria-hidden /> {prev.label}
              </button>
            ) : <span />}
            {primaryAction ?? (next && (
              <button type="button" className="btn btn-primary" onClick={() => navigate(next.path)}>
                Next: {next.label} <IconNext className="h-4 w-4" aria-hidden />
              </button>
            ))}
          </footer>
        </main>

        <aside aria-label="Run sheet"
          className="border-t border-line bg-sheet px-4 py-6 sm:px-8 min-[1180px]:sticky min-[1180px]:top-0 min-[1180px]:h-screen min-[1180px]:overflow-y-auto min-[1180px]:border-l min-[1180px]:border-t-0 min-[1180px]:px-6 min-[1180px]:py-8">
          <RunSheet />
        </aside>
      </div>
    </AppShell>
  );
}
