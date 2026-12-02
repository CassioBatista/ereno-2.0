// Unambiguous figures for an international audience.

const pad = (n: number) => String(n).padStart(2, '0');

/** "2026-12-02 17:40:59 −03:00": ISO order, local time, with its UTC offset. */
export function formatTime(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  const off = -d.getTimezoneOffset();
  const sign = off >= 0 ? '+' : '−';
  const abs = Math.abs(off);
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} `
    + `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())} ${sign}${pad(Math.floor(abs / 60))}:${pad(abs % 60)}`;
}

export const formatCount = (n: number) => n.toLocaleString('en-US');
