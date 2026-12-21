// Little pixel landscapes for the version tiles, drawn in code in each update's
// colours (nothing is copied from the game).

type Palette = [string, string, string]; // dark, mid, light
const PALETTE: Record<string, Palette> = {
  "1.21": ["#132b2b", "#c0703c", "#5fd1c2"], // copper and trial chambers
  "1.20": ["#2a1a2c", "#e98fb3", "#8fd18a"], // cherry groves
  "1.19": ["#051318", "#0f4c5c", "#3be3e3"], // the deep dark
  "1.18": ["#16243d", "#7fa6d0", "#eef4fb"], // tall mountains
  "1.17": ["#170e26", "#8a5cd1", "#d7b8ff"], // amethyst caves
  "1.16": ["#240808", "#b3322b", "#ff9c3a"], // the nether
  "1.15": ["#241e0b", "#e8b42a", "#86b84f"], // bees
  "1.14": ["#24190f", "#c08446", "#78ad55"], // villages
};
const NAMES: Record<string, string> = {
  "1.21": "Tricky Trials + drops", "1.20": "Trails & Tales", "1.19": "The Wild Update", "1.18": "Caves & Cliffs II",
  "1.17": "Caves & Cliffs I", "1.16": "Nether Update", "1.15": "Buzzy Bees", "1.14": "Village & Pillage",
};

/** "1.21.11" → "1.21", "26.4.1" → "26.4": versions of one update share this. */
export const family = (v: string) => v.split(".").slice(0, 2).join(".");

/** The newest release of each update, newest first (plus `keep`, if it's missing). */
export function perUpdate(all: string[], keep?: string): string[] {
  const out = all.filter((v, i) => i === 0 || family(all[i - 1]) !== family(v));
  if (keep && !out.includes(keep) && all.includes(keep)) {
    out.push(keep);
    out.sort((a, b) => all.indexOf(a) - all.indexOf(b));
  }
  return out;
}

export function label(v: string, newest: boolean): string {
  if (newest) return "Newest";
  if (v.startsWith("26.")) return "2026 drop";
  return NAMES[family(v)] ?? "";
}

function palette(v: string): Palette {
  const p = PALETTE[family(v)];
  if (p) return p;
  // Newer year-numbered drops (26.x and later): a hue of their own per drop.
  const n = Number(v.split(".")[1] ?? 0) + Number(v.split(".")[0]) * 4;
  const h = [262, 300, 200, 330, 160, 20][n % 6];
  return [`hsl(${h} 45% 13%)`, `hsl(${h} 80% 62%)`, `hsl(${(h + 60) % 360} 95% 82%)`];
}

function rng(seed: number) {
  return () => ((seed = (seed * 1664525 + 1013904223) >>> 0) / 2 ** 32);
}

const cache = new Map<string, string>();

/** A 48×27 pixel scene (sky, sun, three rows of hills) as a data: image. */
export function tileArt(v: string): string {
  const hit = cache.get(v);
  if (hit) return hit;
  const [dark, mid, light] = palette(v);
  const W = 48, H = 27;
  const r = rng([...v].reduce((a, c) => a * 31 + c.charCodeAt(0), 7) >>> 0);
  const c = document.createElement("canvas");
  c.width = W;
  c.height = H;
  const g = c.getContext("2d")!;
  const sky = g.createLinearGradient(0, 0, 0, H);
  sky.addColorStop(0, dark);
  sky.addColorStop(1, mid);
  g.fillStyle = sky;
  g.fillRect(0, 0, W, H);
  g.globalAlpha = 0.9;
  g.fillStyle = light;
  g.fillRect(6 + Math.floor(r() * 36), 4, 4, 4);
  g.globalAlpha = 1;
  for (let layer = 0; layer < 3; layer++) {
    g.fillStyle = dark;
    g.globalAlpha = layer === 2 ? 1 : layer === 1 ? 0.75 : 0.5;
    let h = 12 + layer * 4 + Math.floor(r() * 4);
    for (let x = 0; x < W; x += 2) {
      h = Math.max(9 + layer * 3, Math.min(H - 2, h + Math.floor(r() * 3) - 1));
      g.fillRect(x, h, 2, H - h);
    }
  }
  const url = c.toDataURL();
  cache.set(v, url);
  return url;
}
