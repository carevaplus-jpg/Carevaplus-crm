import carevaLogo from '@/assets/careva-logo.webp';
import carevaMark from '@/assets/careva-mark.webp';

/** Careva Plus's own artwork, built into the app so it shows without an upload. */
export const CAREVA_LOGO = carevaLogo;
export const CAREVA_MARK = carevaMark;

/** True for the Careva Plus company, however its name is written ("Careva+", "CarevaPlus Home Health"). */
export function isCareva(name: string | undefined | null): boolean {
  return !!name && /careva/i.test(name);
}
