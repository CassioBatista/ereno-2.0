import type { ReactNode } from 'react';

// The engraved plate: the one place where the panel's laminate colours carry
// meaning. Black = an IED, blue = benign, red = attack, yellow = warning.

export type PlateTone = 'ied' | 'benign' | 'attack' | 'warn' | 'ok' | 'idle';

const TONE_CLASS: Record<PlateTone, string> = {
  ied: 'plate',
  benign: 'plate plate-benign',
  attack: 'plate plate-attack',
  warn: 'plate plate-warn',
  ok: 'plate plate-ok',
  idle: 'plate plate-idle',
};

export default function Nameplate({ tone = 'ied', children, className = '', title }: {
  tone?: PlateTone;
  children: ReactNode;
  className?: string;
  title?: string;
}) {
  return (
    <span title={title} className={`${TONE_CLASS[tone]} eng inline-flex items-center px-2 py-0.5 text-[13px] font-semibold leading-5 ${className}`}>
      {children}
    </span>
  );
}
