import { digitsOnly } from '@/lib/comms';
import { localDate } from '@/lib/format';

export const todayIso = () => localDate();
export const randomHue = () => Math.floor(Math.random() * 360);
export const num = (v: string): number | undefined => (v.trim() === '' || Number.isNaN(Number(v)) ? undefined : Number(v));
export const clean = (v: string): string | undefined => v.trim() || undefined;

/** wa.me needs the country code; bare 10-digit Indian mobiles get +91. */
export function waNumber(phone: string): string {
  const d = digitsOnly(phone);
  return d.length === 10 ? `91${d}` : d;
}

