import type { Visit } from '@/types';

export function vitalsSummary(v?: Visit['vitals']): string {
  if (!v) return '';
  return [v.bp && `BP ${v.bp}`, v.pulse && `Pulse ${v.pulse}`, v.temp && `${v.temp}°F`, v.spo2 && `SpO₂ ${v.spo2}%`, v.sugar && `Sugar ${v.sugar}`, v.weight && `${v.weight} kg`].filter(Boolean).join(' · ');
}
