import { useCallback, useContext, useEffect, useRef, useState, type ReactNode } from 'react';
import { NavLink, useLocation } from 'react-router-dom';
import { ListChecks as IconRuns, LogOut as IconLogOut } from 'lucide-react';
import AuthContext from '../../context/authContext';
import { useRunDraft } from '../../context/runDraftContext';
import { stepForField } from '../../run/runDraft';
import { STEPS } from './steps';
import { ErrorPip } from '../common/RunPlan';

// The laminate rail: brand plate, the five wizard steps and the runs list.
// Below the lg breakpoint it becomes a top bar that scrolls sideways.

const railItem = (active: boolean) =>
  `group flex shrink-0 items-center gap-3 rounded-[3px] px-2.5 py-2 transition-colors duration-150 ${
    active ? 'bg-engrave text-ink' : 'text-engrave-dim hover:bg-laminate-2 hover:text-engrave'}`;

export default function AppShell({ children }: { children: ReactNode }) {
  const auth = useContext(AuthContext);
  const { errors } = useRunDraft();
  const stepsWithErrors = new Set(errors.map(e => stepForField(e.field)));
  const bar = useRef<HTMLDivElement>(null);
  const { pathname } = useLocation();
  // Which edges of the narrow top bar hide more items: each one fades.
  const [edges, setEdges] = useState({ start: false, end: false });
  const measure = useCallback(() => {
    const el = bar.current;
    if (!el) return;
    const start = el.scrollLeft > 2;
    const end = el.scrollLeft + el.clientWidth < el.scrollWidth - 2;
    setEdges(e => (e.start === start && e.end === end ? e : { start, end }));
  }, []);
  useEffect(() => {
    measure();
    window.addEventListener('resize', measure);
    return () => window.removeEventListener('resize', measure);
  }, [measure]);
  const fade = `linear-gradient(to right, ${edges.start ? 'transparent, black 40px' : 'black'}, ${edges.end ? 'black calc(100% - 40px), transparent' : 'black'})`;

  // A new page starts at the top; on the narrow top bar, keep the current step in view.
  useEffect(() => {
    window.scrollTo(0, 0);
    if (!window.matchMedia('(max-width: 1023px)').matches) return;
    bar.current?.querySelector('nav a[aria-current="page"]')?.scrollIntoView({ inline: 'center', block: 'nearest' });
    measure();
  }, [pathname, measure]);

  return (
    <div className="min-h-screen lg:grid lg:grid-cols-[232px_minmax(0,1fr)]">
      <aside className="bg-laminate text-engrave lg:sticky lg:top-0 lg:flex lg:h-screen lg:flex-col lg:px-4 lg:py-5">
        <div ref={bar} onScroll={measure} style={{ ['--rail-fade' as string]: fade }}
          className="flex items-center gap-4 overflow-x-auto px-3 py-2.5 [mask-image:var(--rail-fade)] [scrollbar-width:none] lg:block lg:overflow-visible lg:p-0 lg:[mask-image:none]">
          <NavLink to="/ied" className="block shrink-0 lg:px-2.5 lg:pb-5 lg:pt-1">
            <span className="eng block text-[22px] font-bold leading-none tracking-[0.14em] lg:text-[26px]">ERENO 2.0</span>
            <span className="eng mt-1.5 hidden text-[11px] font-medium tracking-[0.16em] text-engrave-dim lg:block">
              GOOSE · SV dataset generator
            </span>
          </NavLink>

          <nav aria-label="Dataset steps" className="flex shrink-0 items-center gap-1 lg:flex-col lg:items-stretch">
            <span className="eng hidden px-2.5 pb-1.5 text-[11px] font-medium tracking-[0.16em] text-engrave-dim lg:block">
              New dataset
            </span>
            {STEPS.map((s, i) => (
              <NavLink key={s.id} to={s.path}
                className={({ isActive }) => `${railItem(isActive)} ${stepsWithErrors.has(s.id) ? 'has-error' : ''}`}>
                {({ isActive }) => (
                  <>
                    <span className={`figures grid h-6 w-6 place-items-center rounded-[2px] border text-[12px] ${
                      isActive ? 'border-ink bg-ink text-engrave' : 'border-laminate-line'}`}>{i + 1}</span>
                    <span className="eng text-[15px] font-semibold tracking-[0.07em]">{s.label}</span>
                    {stepsWithErrors.has(s.id) && <ErrorPip className="ml-auto" />}
                  </>
                )}
              </NavLink>
            ))}
          </nav>

          <div className="hidden h-px bg-laminate-line lg:mx-2.5 lg:my-4 lg:block" />

          <nav aria-label="Library" className="flex shrink-0 items-center gap-1 lg:flex-col lg:items-stretch">
            <NavLink to="/runs" className={({ isActive }) => railItem(isActive)}>
              <IconRuns className="h-[18px] w-6" aria-hidden />
              <span className="eng text-[15px] font-semibold tracking-[0.07em]">Runs</span>
            </NavLink>
          </nav>

          {auth?.authEnabled && auth.user && (
            <button type="button" onClick={() => auth.signOut()} title={auth.user.email ?? auth.user.name}
              className="ml-auto flex shrink-0 items-center gap-2 rounded-[3px] px-2.5 py-2 text-sm text-engrave-dim hover:bg-laminate-2 hover:text-engrave lg:mt-auto lg:ml-0">
              <IconLogOut className="h-4 w-4" aria-hidden /> Sign out
            </button>
          )}
        </div>
      </aside>
      <div className="min-w-0">{children}</div>
    </div>
  );
}
