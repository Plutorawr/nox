// Mockup page only (not part of the app): round 2 of main-screen ideas.
import { buildFigure } from "../src/figure";
import { turntable } from "../src/turntable";

const SKIN = "https://textures.minecraft.net/texture/1ac6fdd16389af1de511377942823c361bbd7f5d0bb3331ffe6a1ddc16d7f753";
document.documentElement.style.setProperty("--skin", `url("${SKIN}")`);

// ---- data --------------------------------------------------------------------------------

const ALL = ["26.4.1", "26.4", "26.3", "26.2", "26.1.2", "26.1.1", "26.1", "1.21.11", "1.21.10", "1.21.9", "1.21.8", "1.21.7", "1.21.6", "1.21.5", "1.21.4", "1.21.3", "1.21.2", "1.21.1", "1.21", "1.20.6", "1.20.5", "1.20.4", "1.20.3", "1.20.2", "1.20.1", "1.20", "1.19.4", "1.19.3", "1.19.2", "1.19.1", "1.19", "1.18.2", "1.18.1", "1.18", "1.17.1", "1.17", "1.16.5", "1.16.4", "1.16.3", "1.16.2", "1.16.1", "1.16", "1.15.2", "1.15.1", "1.15", "1.14.4", "1.14.3", "1.14.2", "1.14.1", "1.14"];
/** The newest release of each update (26.x drops each count as one). */
const family = (v: string) => (v.startsWith("26.") ? v.split(".").slice(0, 2).join(".") : v.split(".").slice(0, 2).join("."));
const PER_UPDATE = ALL.filter((v, i) => i === 0 || family(ALL[i - 1]) !== family(v));

const NAMES: Record<string, string> = {
  "1.21": "Tricky Trials", "1.20": "Trails & Tales", "1.19": "The Wild Update", "1.18": "Caves & Cliffs II",
  "1.17": "Caves & Cliffs I", "1.16": "Nether Update", "1.15": "Buzzy Bees", "1.14": "Village & Pillage",
};
// Colours picked for each update's mood: [dark, mid, light].
const PALETTE: Record<string, [string, string, string]> = {
  "26": ["#1e1640", "#7a5cff", "#ffb3e0"],
  "1.21": ["#132b2b", "#c0703c", "#5fd1c2"],
  "1.20": ["#2a1a2c", "#e98fb3", "#8fd18a"],
  "1.19": ["#051318", "#0f4c5c", "#3be3e3"],
  "1.18": ["#16243d", "#7fa6d0", "#eef4fb"],
  "1.17": ["#170e26", "#8a5cd1", "#d7b8ff"],
  "1.16": ["#240808", "#b3322b", "#ff9c3a"],
  "1.15": ["#241e0b", "#e8b42a", "#86b84f"],
  "1.14": ["#24190f", "#c08446", "#78ad55"],
};
const keyOf = (v: string) => (v.startsWith("26.") ? "26" : v.split(".").slice(0, 2).join("."));
function pal(v: string): [string, string, string] {
  const p = PALETTE[keyOf(v)];
  if (keyOf(v) !== "26") return p;
  // each 2026 drop gets its own hue
  const n = Number(v.split(".")[1]);
  const h = [262, 300, 200, 330][(n - 1) % 4];
  return [`hsl(${h} 45% 13%)`, `hsl(${h} 80% 62%)`, `hsl(${(h + 60) % 360} 95% 82%)`];
}

const MODS = [
  { t: "Sodium", d: "Much higher FPS", dl: "88M", c: ["#0e2a22", "#3fd49a"], added: true },
  { t: "Fabric API", d: "Library most mods need", dl: "120M", c: ["#2a2414", "#e3c77a"], added: true, auto: true },
  { t: "Iris Shaders", d: "Shader packs", dl: "61M", c: ["#20163a", "#a98bff"], added: true },
  { t: "Lithium", d: "Faster game logic", dl: "40M", c: ["#10243a", "#69b7ff"] },
  { t: "Mod Menu", d: "See your mods in game", dl: "70M", c: ["#2b1b14", "#ff9d6b"] },
  { t: "Entity Culling", d: "Skips what you can't see", dl: "35M", c: ["#1b2414", "#9ad06a"] },
  { t: "AppleSkin", d: "Food and saturation", dl: "32M", c: ["#2b1416", "#ff6b78"] },
  { t: "Continuity", d: "Connected textures", dl: "18M", c: ["#142a2b", "#6be3e0"] },
  { t: "Zoomify", d: "A zoom key", dl: "15M", c: ["#24142b", "#e08bff"] },
];

// ---- tile art ------------------------------------------------------------------------------

function rng(seed: number) {
  return () => ((seed = (seed * 1664525 + 1013904223) >>> 0) / 2 ** 32);
}
const seedOf = (s: string) => [...s].reduce((a, c) => a * 31 + c.charCodeAt(0), 7) >>> 0;

/** A tiny pixel landscape: sky, a sun or moon, layered blocky hills. */
function pixelScene(v: string): string {
  const [dark, mid, light] = pal(v);
  const W = 48, H = 27, r = rng(seedOf(v));
  const c = document.createElement("canvas");
  c.width = W; c.height = H;
  const g = c.getContext("2d")!;
  const sky = g.createLinearGradient(0, 0, 0, H);
  sky.addColorStop(0, dark); sky.addColorStop(1, mid);
  g.fillStyle = sky; g.fillRect(0, 0, W, H);
  g.globalAlpha = 0.9; g.fillStyle = light;
  const sx = 6 + Math.floor(r() * 36); g.fillRect(sx, 4, 4, 4);
  g.globalAlpha = 1;
  for (let layer = 0; layer < 3; layer++) {
    g.fillStyle = layer === 2 ? dark : layer === 1 ? mixHex(dark, mid, 0.45) : mixHex(dark, mid, 0.75);
    let h = 12 + layer * 4 + Math.floor(r() * 4);
    for (let x = 0; x < W; x += 2) {
      h += Math.floor(r() * 3) - 1;
      h = Math.max(9 + layer * 3, Math.min(H - 2, h));
      g.fillRect(x, h, 2, H - h);
    }
  }
  return c.toDataURL();
}
/** Blocky noise like a stone texture, tinted. */
function blockTexture(v: string): string {
  const [dark, mid, light] = pal(v);
  const W = 32, H = 18, r = rng(seedOf(v) + 3);
  const c = document.createElement("canvas");
  c.width = W; c.height = H;
  const g = c.getContext("2d")!;
  for (let y = 0; y < H; y++)
    for (let x = 0; x < W; x++) {
      const n = r();
      g.fillStyle = n > 0.93 ? light : n > 0.55 ? mixHex(dark, mid, 0.35) : dark;
      g.fillRect(x, y, 1, 1);
    }
  return c.toDataURL();
}
function mixHex(a: string, b: string, t: number): string {
  if (!a.startsWith("#") || !b.startsWith("#")) return `color-mix(in srgb, ${a}, ${b} ${t * 100}%)`;
  const p = (h: string) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
  const [x, y] = [p(a), p(b)];
  return `rgb(${x.map((v, i) => Math.round(v + (y[i] - v) * t)).join(",")})`;
}

function tileBg(v: string, style: number): string {
  const [dark, mid, light] = pal(v);
  if (style === 0) return `background-image:linear-gradient(to top, rgba(7,7,10,.85), rgba(7,7,10,.1) 70%),url(${pixelScene(v)});background-size:cover;image-rendering:pixelated`;
  if (style === 1) return `background:radial-gradient(120% 90% at 85% 0%, ${light}55, transparent 55%),radial-gradient(90% 120% at 0% 100%, ${mid}99, transparent 60%),${dark}`;
  return `background-image:linear-gradient(135deg, rgba(7,7,10,.15), rgba(7,7,10,.8)),url(${blockTexture(v)});background-size:cover;image-rendering:pixelated`;
}

// ---- choices -------------------------------------------------------------------------------

interface Tab { opts: { name: string; desc: string }[]; sub?: { name: string }[]; view: string }
const TABS: Tab[] = [
  {
    view: "home",
    opts: [
      { name: "A · Space Grotesk", desc: "Techy and a bit quirky: squared-off curves, distinctive 'a' and 'g'. Feels like a modern game tool." },
      { name: "B · Sora", desc: "Clean, wide and geometric, with a futuristic edge. Calm but not plain." },
      { name: "C · Outfit", desc: "Round, friendly geometric letters. Softer and more playful." },
      { name: "D · Unbounded", desc: "Bold, wide display letters for the logo, names and titles, with Manrope for small text. The most 'gaming'." },
    ],
  },
  {
    view: "home",
    opts: [
      { name: "A · Dust", desc: "A few faint specks drift slowly upward, like dust in a light beam." },
      { name: "B · Aurora", desc: "Two huge, very soft violet glows drift and breathe slowly behind everything." },
      { name: "C · Stars", desc: "Faint stars that twinkle gently and drift very slowly sideways." },
    ],
  },
  {
    view: "edit",
    opts: [
      { name: "A · Pixel scenes", desc: "Each tile gets a little pixel landscape in that update's colours (made in code, not copied from the game)." },
      { name: "B · Glow", desc: "Soft colour glows in each update's colours. The most minimal." },
      { name: "C · Block texture", desc: "A pixel stone-like texture tinted in each update's colours." },
    ],
    sub: [{ name: "One tile per update (12)" }, { name: "8 newest + All versions" }],
  },
  {
    view: "mods",
    opts: [
      { name: "A · Side panel", desc: "Like the profile editor: your player glides left and mod tiles fill the right side. Your mods come first." },
      { name: "B · Full page", desc: "The player steps aside completely and the tiles use the whole window, four across." },
    ],
  },
];
const pick = [0, 0, 0, 0];
let sub = 0;
let tab = 0;
let view = "home";

// ---- frame ---------------------------------------------------------------------------------

const $ = (id: string) => document.getElementById(id)!;
const esc = (s: string) => s.replace(/[&<>"]/g, (c) => `&#${c.charCodeAt(0)};`);

function frameHTML() {
  return `<div class="fwrap"><div class="frame" id="frame">
    <div class="amb" id="amb"><i class="au a1"></i><i class="au a2"></i><canvas id="ambc"></canvas></div>
    <div class="mtop"><div class="brand big"><svg viewBox="0 0 16 16"><circle cx="8" cy="8" r="6.5" fill="none" stroke="#B9B4FF" stroke-width="1.5"/><circle cx="10" cy="7" r="5" fill="#07070A"/></svg>NOX</div>
      <div class="tb-r"><span class="acct">TatsuroTaira</span> ⚙ &nbsp; – &nbsp; ✕</div></div>
    <div class="hstage"><div class="scene hscene">
      <div class="floor"><div></div></div>
      <div class="cshadow"></div>
      <button class="fig" tabindex="-1"><div class="rig" id="rig"></div></button>
      <div class="pill-row"><button class="pill"><span id="plabel">PLAY</span></button></div>
    </div></div>
    <div class="hname"><div class="pn">Survival</div><div class="sub">1.21.11 · 3 mods</div></div>
    <div class="mstat" id="mstat">READY · CLICK YOUR PLAYER TO PLAY</div>
    <div class="nameedit">Survival</div>
    <div class="editpanel">
      <div class="eyebrow">EDIT PROFILE</div>
      <div class="f"><span>Minecraft version</span><div class="vtiles" id="vtiles"></div></div>
      <div class="ebar"><button class="btn danger">Delete profile</button><span></span><button class="btn">Cancel</button><button class="btn primary">Save</button></div>
    </div>
    <div class="modpanel">
      <div class="modhead"><div><div class="eyebrow">MODS</div><div class="sub">Survival · 1.21.11 · from Modrinth</div></div><button class="btn">Done</button></div>
      <div class="search">⌕ <span>Search mods</span></div>
      <div class="mhd">YOUR MODS · 3</div>
      <div class="mtiles" id="mine"></div>
      <div class="mhd">POPULAR ON MODRINTH</div>
      <div class="mtiles" id="popular"></div>
    </div>
  </div></div>`;
}

function modTile(m: (typeof MODS)[number]) {
  return `<div class="mtile" style="background:radial-gradient(120% 100% at 100% 0%, ${m.c[1]}44, transparent 60%), ${m.c[0]}">
    <span class="micon" style="background:${m.c[1]}">${esc(m.t[0])}</span>
    <div class="mt"><b>${esc(m.t)}</b><span>${m.auto ? "Needed by Mod Menu" : esc(m.d)}</span><em>${m.dl} downloads</em></div>
    <button class="madd ${m.added ? "on" : ""}">${m.added ? "✓" : "+"}</button>
  </div>`;
}

function renderTiles() {
  const list = sub === 0 ? PER_UPDATE : ALL.slice(0, 7);
  $("vtiles").innerHTML =
    list.map((v, i) => `<button class="vtile ${i === 1 ? "on" : ""}" style="${tileBg(v, pick[2])}"><b>${v}</b><span>${i === 0 ? "Newest" : NAMES[keyOf(v)] ?? (v.startsWith("26.") ? "2026 drop" : "")}</span></button>`).join("") +
    (sub === 1 ? `<button class="vtile more"><b>All versions</b><span>${ALL.length} releases</span></button>` : "");
}

let figInit = false;
function build() {
  $("stage").innerHTML = frameHTML();
  const fr = $("frame");
  $("rig").innerHTML = buildFigure(true, false);
  const t = turntable($("rig"));
  t.refresh();
  turnRef = t;
  $("mine").innerHTML = MODS.filter((m) => m.added).map(modTile).join("");
  $("popular").innerHTML = MODS.filter((m) => !m.added).map(modTile).join("");
  const fit = () => {
    const st = $("stage");
    const k = Math.min((st.clientWidth - 8) / 1200, 1);
    fr.style.transform = `scale(${k})`;
    const fw = st.querySelector<HTMLElement>(".fwrap")!;
    fw.style.width = `${1200 * k}px`;
    fw.style.height = `${760 * k}px`;
  };
  fit();
  window.addEventListener("resize", fit);
  figInit = true;
  ambient();
}
let turnRef: ReturnType<typeof turntable> | null = null;

function apply() {
  const fr = $("frame");
  fr.className = `frame font-${pick[0]} bg-${pick[1]} mods-${pick[3]} view-${view}`;
  renderTiles();
  document.querySelectorAll<HTMLElement>("#tabs button").forEach((b) => b.classList.toggle("on", Number(b.dataset.tab) === tab));
  document.querySelectorAll<HTMLElement>("#views [data-view]").forEach((b) => b.classList.toggle("on", b.dataset.view === view));
  const T = TABS[tab];
  $("opts").innerHTML =
    T.opts.map((o, i) => `<button data-i="${i}" class="${i === pick[tab] ? "on" : ""}">${o.name}</button>`).join("") +
    (T.sub ? `<span class="gap"></span>` + T.sub.map((o, i) => `<button data-sub="${i}" class="${i === sub ? "on" : ""}">${o.name}</button>`).join("") : "");
  $("desc").textContent = T.opts[pick[tab]].desc;
}

// ---- ambient background ---------------------------------------------------------------------

let ambT = 0;
function ambient() {
  const cv = document.getElementById("ambc") as HTMLCanvasElement | null;
  if (!cv) return;
  cv.width = 1200; cv.height = 760;
  const g = cv.getContext("2d")!;
  const r = rng(42);
  const dust = Array.from({ length: 38 }, () => ({ x: r() * 1200, y: r() * 760, s: 0.6 + r() * 1.4, v: 4 + r() * 10, a: 0.08 + r() * 0.25, w: r() * 6 }));
  const stars = Array.from({ length: 90 }, () => ({ x: r() * 1200, y: r() * 760, s: 0.4 + r() * 1.1, ph: r() * 6.28, sp: 0.3 + r() * 0.8 }));
  cancelAnimationFrame(ambT);
  let last = performance.now();
  const step = (now: number) => {
    const dt = (now - last) / 1000; last = now;
    g.clearRect(0, 0, 1200, 760);
    if (pick[1] === 0) {
      for (const d of dust) {
        d.y -= d.v * dt; d.w += dt * 0.5;
        if (d.y < -5) { d.y = 765; d.x = Math.random() * 1200; }
        g.fillStyle = `rgba(214,211,255,${d.a})`;
        g.beginPath(); g.arc(d.x + Math.sin(d.w) * 6, d.y, d.s, 0, 7); g.fill();
      }
    } else if (pick[1] === 2) {
      for (const s of stars) {
        s.x -= 3 * dt; if (s.x < 0) s.x = 1200;
        const a = 0.12 + 0.3 * (0.5 + 0.5 * Math.sin(now / 1000 * s.sp + s.ph));
        g.fillStyle = `rgba(214,211,255,${a})`;
        g.fillRect(s.x, s.y, s.s, s.s);
      }
    }
    ambT = requestAnimationFrame(step);
  };
  ambT = requestAnimationFrame(step);
}

// ---- pretend loading ------------------------------------------------------------------------

let loadTimer = 0;
function simulate() {
  view = "home"; apply();
  const fr = $("frame");
  const start = performance.now();
  cancelAnimationFrame(loadTimer);
  turnRef?.setBusy(true);
  const step = () => {
    const p = Math.min(1, (performance.now() - start) / 6000);
    fr.style.setProperty("--deg", `${p * 360}deg`);
    $("plabel").textContent = `${Math.round(p * 100)}%`;
    $("mstat").textContent = p < 0.3 ? "GETTING JAVA 21" : p < 0.55 ? "DOWNLOADING GAME" : p < 0.95 ? "DOWNLOADING ASSETS" : "STARTING";
    fr.classList.add("loading");
    if (p < 1) loadTimer = requestAnimationFrame(step);
    else setTimeout(() => {
      fr.classList.remove("loading"); fr.style.setProperty("--deg", "0deg");
      $("plabel").textContent = "PLAY"; $("mstat").textContent = "READY · CLICK YOUR PLAYER TO PLAY";
      turnRef?.setBusy(false);
    }, 1200);
  };
  step();
}

// ---- wire up --------------------------------------------------------------------------------

$("tabs").addEventListener("click", (e) => {
  const b = (e.target as HTMLElement).closest<HTMLElement>("button");
  if (!b) return;
  tab = Number(b.dataset.tab);
  view = TABS[tab].view;
  apply();
});
$("opts").addEventListener("click", (e) => {
  const b = (e.target as HTMLElement).closest<HTMLElement>("button");
  if (!b) return;
  if (b.dataset.sub) sub = Number(b.dataset.sub);
  else pick[tab] = Number(b.dataset.i);
  apply();
});
$("views").addEventListener("click", (e) => {
  const b = (e.target as HTMLElement).closest<HTMLElement>("[data-view]");
  if (!b) return;
  view = b.dataset.view!;
  apply();
});
$("sim").addEventListener("click", simulate);
build();
apply();
void figInit;
