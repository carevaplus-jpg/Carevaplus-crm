/**
 * Runtime brand theming. Tailwind v4 compiles every `brand-*` utility to
 * `var(--color-brand-*)`, so overriding those custom properties on <html>
 * re-colours the whole interface instantly — buttons, links, focus rings,
 * charts, glass tints — when the company (or its accent) changes.
 */

function hexToHsl(hex: string): [number, number, number] {
  const m = hex.replace('#', '').trim();
  const full = m.length === 3 ? m.split('').map((c) => c + c).join('') : m.padEnd(6, '0').slice(0, 6);
  const r = parseInt(full.slice(0, 2), 16) / 255;
  const g = parseInt(full.slice(2, 4), 16) / 255;
  const b = parseInt(full.slice(4, 6), 16) / 255;
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  const l = (max + min) / 2;
  let h = 0;
  let s = 0;
  if (max !== min) {
    const d = max - min;
    s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
    if (max === r) h = (g - b) / d + (g < b ? 6 : 0);
    else if (max === g) h = (b - r) / d + 2;
    else h = (r - g) / d + 4;
    h *= 60;
  }
  return [h, s * 100, l * 100];
}

const hsl = (h: number, s: number, l: number) => `hsl(${h.toFixed(1)} ${Math.max(0, Math.min(100, s)).toFixed(1)}% ${Math.max(0, Math.min(100, l)).toFixed(1)}%)`;

/** Lightness ladder for 50 → 900; 600 is pinned to the accent itself. */
const LADDER: [number, number][] = [
  [50, 97],
  [100, 93],
  [200, 86],
  [300, 76],
  [400, 64],
  [500, 0],
  [600, 0],
  [700, 0],
  [800, 0],
  [900, 0],
];

export function brandScale(accent: string): Record<number, string> {
  const [h, s, l] = hexToHsl(accent);
  const sat = Math.max(s, 28);
  const out: Record<number, string> = {};
  for (const [step, light] of LADDER) {
    if (step === 600) out[step] = hsl(h, sat, l);
    else if (step === 500) out[step] = hsl(h, sat, Math.min(l + 8, 62));
    else if (step === 700) out[step] = hsl(h, sat, l - 7);
    else if (step === 800) out[step] = hsl(h, sat, l - 13);
    else if (step === 900) out[step] = hsl(h, sat, l - 18);
    else out[step] = hsl(h, Math.min(sat, step <= 100 ? 70 : 80), light);
  }
  return out;
}

/** Navy surfaces get a faint tint of the accent hue so each company feels distinct. */
function navyScale(accent: string): Record<number, string> {
  const [h] = hexToHsl(accent);
  return {
    950: hsl(h, 38, 5),
    900: hsl(h, 36, 8.5),
    800: hsl(h, 32, 13.5),
    700: hsl(h, 28, 18.5),
    600: hsl(h, 25, 25),
    500: hsl(h, 22, 34),
  };
}

export function applyBrandTheme(accent: string) {
  if (typeof document === 'undefined') return;
  const root = document.documentElement;
  const brand = brandScale(accent);
  for (const [k, v] of Object.entries(brand)) root.style.setProperty(`--color-brand-${k}`, v);
  const navy = navyScale(accent);
  for (const [k, v] of Object.entries(navy)) root.style.setProperty(`--color-navy-${k}`, v);
  root.style.setProperty('--accent', accent);
  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta) meta.setAttribute('content', navy[900]);
}

/** Shrinks an uploaded logo to a small square PNG data URL so it fits in local storage. */
export function resizeLogo(file: File, size = 160): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(new Error('Could not read that image.'));
    reader.onload = () => {
      const img = new Image();
      img.onerror = () => reject(new Error('That file is not an image.'));
      img.onload = () => {
        const canvas = document.createElement('canvas');
        canvas.width = size;
        canvas.height = size;
        const ctx = canvas.getContext('2d');
        if (!ctx) return reject(new Error('Could not process the image.'));
        const scale = Math.max(size / img.width, size / img.height);
        const w = img.width * scale;
        const h = img.height * scale;
        ctx.drawImage(img, (size - w) / 2, (size - h) / 2, w, h);
        resolve(canvas.toDataURL('image/png'));
      };
      img.src = String(reader.result);
    };
    reader.readAsDataURL(file);
  });
}
