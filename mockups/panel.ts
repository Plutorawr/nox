// Clickable mockup of Nox's in-game side panel, over a stand-in block world.
import { block, createScene, dummy, lookedAt } from "./panel-scene";

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;

/* ---------- modules ---------- */
type Val = number | string;
type Ctl =
  | { k: string; label: string; t: "range"; min: number; max: number; step?: number; d: number; fmt?: (v: number) => string }
  | { k: string; label: string; t: "seg"; opts: string[]; d: string }
  | { k: string; label: string; t: "color"; opts: string[]; d: string }
  | { k: string; label: string; t: "try" };
type Mod = { id: string; name: string; key?: string; ctls: Ctl[]; note?: string };

const pct = (v: number) => `${v}%`;
const clock = (v: number) => `${String(Math.floor(v) % 24).padStart(2, "0")}:${String(Math.round((v % 1) * 60)).padStart(2, "0")}`;
const signed = (v: number) => (v > 0 ? `+${v}` : `${v}`);

const KINDS: { name: string; mods: Mod[] }[] = [
  { name: "World", mods: [
    { id: "time", name: "Time of day", ctls: [{ k: "hour", label: "Hour", t: "range", min: 0, max: 24, step: 0.25, d: 18, fmt: clock }] },
    { id: "weather", name: "Weather", ctls: [{ k: "kind", label: "Weather", t: "seg", opts: ["Clear", "Rain", "Thunder"], d: "Rain" }] },
    { id: "fog", name: "Fog", ctls: [
      { k: "thick", label: "Thickness", t: "range", min: 0, max: 100, d: 45, fmt: pct },
      { k: "color", label: "Colour", t: "color", opts: ["#dfe6f2", "#f2b48c", "#e8a9d8", "#9fb4ff", "#7d8a99"], d: "#dfe6f2" }] },
    { id: "sky", name: "Sky colour", ctls: [{ k: "color", label: "Colour", t: "color", opts: ["#8b7bff", "#ff9ec7", "#ffb06b", "#4fc3d9", "#2b3a8c"], d: "#8b7bff" }] },
    { id: "grade", name: "Grading", ctls: [
      { k: "sat", label: "Saturation", t: "range", min: 0, max: 200, d: 120, fmt: pct },
      { k: "con", label: "Contrast", t: "range", min: 50, max: 150, d: 110, fmt: pct },
      { k: "bri", label: "Brightness", t: "range", min: 70, max: 130, d: 100, fmt: pct },
      { k: "tint", label: "Tint strength", t: "range", min: 0, max: 100, d: 25, fmt: pct },
      { k: "color", label: "Tint", t: "color", opts: ["#ff9a4d", "#ff7ab8", "#8b7bff", "#3fa9ff", "#4dd6a0"], d: "#ff9a4d" }] },
  ] },
  { name: "Camera", mods: [
    { id: "blur", name: "Motion blur", ctls: [{ k: "amt", label: "Strength", t: "range", min: 5, max: 100, d: 50, fmt: pct }] },
    { id: "zoom", name: "Zoom", key: "C", ctls: [
      { k: "amt", label: "Zoom", t: "range", min: 2, max: 10, step: 0.5, d: 4, fmt: (v) => `${v}×` },
      { k: "ease", label: "Movement", t: "seg", opts: ["Instant", "Smooth"], d: "Smooth" }, { k: "zoom", label: "Hold to try", t: "try" }], note: "Some servers don't allow zoom." },
    { id: "cine", name: "Cinematic", ctls: [{ k: "amt", label: "Smoothness", t: "range", min: 5, max: 100, d: 50, fmt: pct }] },
    { id: "fov", name: "Steady view", ctls: [{ k: "fov", label: "Field of view", t: "range", min: 50, max: 110, d: 70, fmt: (v) => `${v}°` }] },
    { id: "shake", name: "Hurt shake", ctls: [{ k: "amt", label: "Shake", t: "range", min: 0, max: 100, d: 0, fmt: pct }, { k: "hurt", label: "Try it", t: "try" }] },
  ] },
  { name: "Hand", mods: [
    { id: "item", name: "Held item", ctls: [
      { k: "x", label: "Left / right", t: "range", min: -50, max: 50, d: 10, fmt: signed },
      { k: "y", label: "Down / up", t: "range", min: -50, max: 50, d: -10, fmt: signed },
      { k: "size", label: "Size", t: "range", min: 40, max: 150, d: 75, fmt: pct }] },
    { id: "swing", name: "Swing speed", ctls: [{ k: "spd", label: "Speed", t: "range", min: 25, max: 200, d: 60, fmt: pct }, { k: "swing", label: "Try it", t: "try" }] },
    { id: "hit", name: "Hit colour", ctls: [
      { k: "color", label: "Colour", t: "color", opts: ["#b9b4ff", "#ff5c5c", "#ffffff", "#57e0c2", "#ffc04d"], d: "#b9b4ff" },
      { k: "amt", label: "Strength", t: "range", min: 10, max: 100, d: 60, fmt: pct }, { k: "swing", label: "Try it", t: "try" }] },
    { id: "outline", name: "Block outline", ctls: [
      { k: "w", label: "Thickness", t: "range", min: 1, max: 6, d: 3, fmt: (v) => `${v}` },
      { k: "color", label: "Colour", t: "color", opts: ["#ffffff", "#b9b4ff", "#000000", "#57e0c2", "#ffc04d"], d: "#ffffff" }] },
    { id: "parts", name: "Particles", ctls: [
      { k: "amt", label: "Amount", t: "range", min: 0, max: 300, step: 10, d: 200, fmt: pct },
      { k: "size", label: "Size", t: "range", min: 50, max: 200, d: 100, fmt: pct }, { k: "swing", label: "Try it", t: "try" }], note: "Some servers limit extra particles." },
  ] },
  { name: "HUD", mods: [
    { id: "clean", name: "Clean screen", key: "H", ctls: [{ k: "cross", label: "Crosshair", t: "seg", opts: ["Hide", "Keep"], d: "Hide" }, { k: "clean", label: "Try it", t: "try" }] },
    { id: "cross", name: "Crosshair", ctls: [
      { k: "shape", label: "Shape", t: "seg", opts: ["Cross", "Gap", "Dot", "Ring"], d: "Gap" },
      { k: "size", label: "Size", t: "range", min: 2, max: 14, d: 6, fmt: (v) => `${v}` },
      { k: "color", label: "Colour", t: "color", opts: ["#ffffff", "#b9b4ff", "#57e0c2", "#ff5c5c", "#ffc04d"], d: "#ffffff" }] },
    { id: "keys", name: "Keystrokes", ctls: [{ k: "size", label: "Size", t: "range", min: 60, max: 150, d: 100, fmt: pct }], note: "Drag it on screen to move it." },
    { id: "fps", name: "FPS counter", ctls: [], note: "Drag it on screen to move it." },
    { id: "cps", name: "CPS counter", ctls: [], note: "Drag it on screen to move it." },
  ] },
];
// Ideas for Nox's own speed modules.
const SPEED: Mod[] = [
  { id: "auto", name: "Auto distance", ctls: [{ k: "fps", label: "Keep FPS above", t: "range", min: 30, max: 240, step: 5, d: 60 }, { k: "min", label: "Shortest view", t: "range", min: 4, max: 16, d: 6, fmt: (v) => `${v} chunks` }] },
  { id: "steady", name: "Steady FPS", ctls: [{ k: "fps", label: "Hold at", t: "range", min: 30, max: 240, step: 10, d: 60, fmt: (v) => `${v} FPS` }] },
  { id: "far", name: "Far details", ctls: [{ k: "dist", label: "Hide beyond", t: "range", min: 8, max: 64, step: 4, d: 32, fmt: (v) => `${v} blocks` }] },
  { id: "flat", name: "Flat drops", ctls: [] },
  { id: "still", name: "Still textures", ctls: [] },
];
const byId = (ids: string) => ids.split(" ").map((id) => KINDS.flatMap((g) => g.mods).find((m) => m.id === id)!);
const GROUPS: { name: string; mods: Mod[] }[] = [
  { name: "Hud", mods: byId("cross keys fps cps clean") },
  { name: "World", mods: byId("time weather fog sky grade outline hit parts") },
  { name: "Camera", mods: byId("blur zoom cine fov shake item swing") },
  { name: "Performance", mods: SPEED },
];
const MODS = GROUPS.flatMap((g) => g.mods);

/* ---------- state ---------- */
const START: Record<string, Record<string, Val>> = { time: { hour: 17.5 }, grade: { sat: 115, con: 112, tint: 25 }, blur: { amt: 35 }, fov: {}, fps: {} };
type State = Record<string, Record<string, Val | boolean>>;
const S: State = Object.fromEntries(MODS.map((m) => [m.id, {
  on: m.id in START, ...Object.fromEntries(m.ctls.flatMap((c) => (c.t === "try" ? [] : [[c.k, c.d]]))), ...START[m.id],
}]));
const on = (id: string) => S[id].on as boolean;
const num = (id: string, k: string) => S[id][k] as number;
const str = (id: string, k: string) => S[id][k] as string;
const TABS = [{ name: "All", mods: MODS }, ...GROUPS];
let tab = 0, opened = "";

/* ---------- panel ---------- */
const el = <K extends keyof HTMLElementTagNameMap>(tag: K, cls = "", text = "") => { const e = document.createElement(tag); e.className = cls; e.textContent = text; return e; };
const button = (text: string, cls: string, fn: () => void) => { const b = el("button", cls, text); b.type = "button"; b.onclick = fn; return b; };
const thumbs: Record<string, HTMLCanvasElement> = {};

// Resting the mouse on a category opens it; the line underneath glides along. Clicking works too.
let hover = 0;
function pickTab(i: number) {
  clearTimeout(hover); if (i === tab) return;
  tab = i; opened = ""; markTab(); drawMods(true); $("mods").scrollTop = 0;
}
function markTab() {
  const all = [...document.querySelectorAll<HTMLElement>("#tabs button")], b = all[tab], line = $("line");
  all.forEach((x, i) => x.setAttribute("aria-selected", String(i === tab)));
  line.style.transform = `translateX(${b.offsetLeft}px) scaleX(${b.offsetWidth / 100})`;
}
function drawTabs() {
  const line = el("i"); line.id = "line";
  $("tabs").replaceChildren(...TABS.map((g, i) => {
    const b = button(g.name, "", () => pickTab(i));
    b.setAttribute("role", "tab");
    // A short rest first, so sweeping the mouse past a category doesn't open it.
    b.onpointerenter = (e) => { clearTimeout(hover); if (e.pointerType === "mouse") hover = window.setTimeout(() => pickTab(i), 90); };
    b.onpointerleave = () => clearTimeout(hover);
    return b;
  }), line);
  markTab();
}
const light = (id: string) => {
  const t = document.querySelector(`[data-mod="${id}"]`);
  t?.classList.toggle("on", on(id)); t?.querySelector(".main")!.setAttribute("aria-pressed", String(on(id)));
};
// Click the picture to switch a module; the small corner button (or a right-click) opens its sliders.
function drawMods(fresh = false) {
  const list = TABS[tab].mods, top = $("mods").scrollTop, out: HTMLElement[] = [];
  list.forEach((m, i) => {
    const box = el("div", "mod"); box.dataset.mod = m.id;
    const main = button("", "main", () => { S[m.id].on = !on(m.id); light(m.id); });
    main.append(el("span", "", m.name)); box.append(thumbs[m.id] ?? el("canvas"), main);
    const open = () => { opened = opened === m.id ? "" : m.id; drawMods(); };
    if (m.ctls.length) {
      const more = button("", "more", open); more.setAttribute("aria-label", `${m.name} settings`); more.setAttribute("aria-expanded", String(opened === m.id));
      more.innerHTML = '<svg viewBox="0 0 18 18" fill="currentColor" aria-hidden="true"><path d="M1 4h7v2H1zM12 4h5v2h-5zM8 2h3v6H8zM1 12h3v2H1zM8 12h9v2H8zM4 10h3v6H4z"/></svg>';
      box.append(more); box.oncontextmenu = (e) => { e.preventDefault(); open(); };
    }
    out.push(box);
    // Sliders sit under the row of the module they belong to.
    const row = list.slice(i - (i % 2), i - (i % 2) + 2), mine = row.find((x) => x.id === opened);
    if (mine && (i % 2 === 1 || i === list.length - 1)) { const c = el("div"); c.id = "controls"; c.append(...mine.ctls.map((x) => control(mine, x))); out.push(c); }
  });
  $("mods").replaceChildren(...out);
  if (fresh) out.forEach((x, i) => x.animate([{ opacity: 0, transform: "translateY(10px)" }, { opacity: 1, transform: "none" }], { duration: 180, delay: Math.min(i, 9) * 16, fill: "backwards", easing: "ease-out" })); list.forEach((m) => light(m.id)); $("mods").scrollTop = top;
  if (opened) $("controls")?.scrollIntoView({ block: "nearest" });
  $("hud").classList.toggle("arrange", document.body.classList.contains("open"));
}
// Moving a slider switches its module on, so a change is always visible.
function change(m: Mod, k: string, v: Val) { S[m.id][k] = v; if (!on(m.id)) { S[m.id].on = true; light(m.id); } }

function control(m: Mod, c: Ctl): HTMLElement {
  if (c.t === "try") {
    const b = button(c.label, "try", () => { if (c.k !== "zoom") actions[c.k](); });
    if (c.k === "zoom") { b.onpointerdown = () => { S.zoom.on = true; light("zoom"); zoomHeld = true; }; b.onpointerup = b.onpointerleave = () => { zoomHeld = false; }; }
    return b;
  }
  const row = el("div", "ctl"), out = el("output");
  row.append(el("span", "", c.label), out);
  if (c.t === "range") {
    const r = el("input"); r.type = "range"; r.min = `${c.min}`; r.max = `${c.max}`; r.step = `${c.step ?? 1}`; r.value = `${S[m.id][c.k]}`;
    r.setAttribute("aria-label", `${m.name}: ${c.label}`);
    const show = () => { out.textContent = (c.fmt ?? String)(+r.value); r.style.setProperty("--p", `${((+r.value - c.min) / (c.max - c.min)) * 100}%`); };
    r.oninput = () => { change(m, c.k, +r.value); show(); };
    show(); row.append(r);
  } else {
    const box = el("div", c.t === "seg" ? "seg" : "sws");
    const mark = () => box.querySelectorAll("button").forEach((b) => b.setAttribute("aria-pressed", String(b.dataset.v === S[m.id][c.k])));
    for (const o of c.opts) {
      const b = button(c.t === "seg" ? o : "", "", () => { change(m, c.k, o); mark(); });
      b.dataset.v = o;
      if (c.t === "color") { b.style.background = o; b.setAttribute("aria-label", `${c.label} ${o}`); }
      box.append(b);
    }
    if (c.t === "color") {
      const l = el("label"), i = el("input"); i.type = "color"; i.value = S[m.id][c.k] as string; i.setAttribute("aria-label", "Any colour");
      l.title = "Any colour"; i.oninput = () => { change(m, c.k, i.value); mark(); }; l.append(i); box.append(l);
    }
    mark(); row.append(box);
  }
  return row;
}

function toggle(open = !document.body.classList.contains("open")) { document.body.classList.toggle("open", open); held.clear(); showKeys(); drawMods(); }
$("open").onclick = () => toggle(true);
$("close").onclick = () => toggle(false);

/* ---------- the stand-in game ---------- */
const scene = createScene();
const view = $<HTMLCanvasElement>("view"), vctx = view.getContext("2d")!;
const fx = $<HTMLCanvasElement>("fx"), fctx = fx.getContext("2d")!;
const cross = $<HTMLCanvasElement>("cross").getContext("2d")!;
const resize = () => {
  document.documentElement.style.setProperty("--z", `${Math.min(1, innerWidth / 860)}`); // like Minecraft's GUI scale
  scene.resize(); view.width = scene.canvas.width; view.height = scene.canvas.height; fx.width = innerWidth; fx.height = innerHeight;
};
addEventListener("resize", resize); resize();

const p = { x: 32.5, y: 11.62, z: 30.2 };
const want = { yaw: 0, pitch: -0.1 }, cam = { yaw: 0, pitch: -0.1 };
const held = new Set<string>();
let zoomHeld = false, zoom = 1, clean = false, fov = 70, hit = 0, hurt = 0, swing = 1, clicks: number[] = [];
let bits: { x: number; y: number; vx: number; vy: number; life: number; s: number }[] = [];

function attack() {
  swing = 0; clicks.push(performance.now());
  const t = lookedAt({ ...p, ...cam });
  if (t[0] !== dummy.x || t[2] !== dummy.z || t[1] < dummy.y) return;
  hit = 1;
  const n = on("parts") ? num("parts", "amt") / 100 : 1, s = on("parts") ? num("parts", "size") / 100 : 1;
  for (let i = 0; i < 14 * n; i++) { const a = Math.random() * 6.28, v = 60 + Math.random() * 260; bits.push({ x: innerWidth / 2, y: innerHeight / 2, vx: Math.cos(a) * v, vy: Math.sin(a) * v - 80, life: 0.5 + Math.random() * 0.5, s: 12 * s }); }
}
const actions: Record<string, () => void> = { hurt: () => { hurt = 1; }, swing: attack, clean: () => { S.clean.on = true; light("clean"); clean = !clean; } };

const typing = (e: KeyboardEvent) => e.target instanceof HTMLInputElement && e.target.type !== "range";
const showKeys = () => document.querySelectorAll<HTMLElement>("#w-keys b").forEach((b) => b.classList.toggle("down", held.has(b.dataset.k!)));
addEventListener("keydown", (e) => {
  if (e.code === "ShiftRight" && !e.repeat) return toggle();
  if (typing(e)) return;
  if (e.code === "Escape") return toggle(false);
  held.add(e.code); showKeys();
  if (e.code === "KeyH" && !e.repeat && on("clean")) clean = !clean;
});
addEventListener("keyup", (e) => { held.delete(e.code); showKeys(); });
addEventListener("blur", () => { held.clear(); showKeys(); zoomHeld = false; });

let dragging = false, moved = 0, idle = 0;
$("game").oncontextmenu = (e) => e.preventDefault();
$("game").onpointerdown = (e) => { dragging = true; moved = 0; held.add(`M${e.button}`); showKeys(); };
addEventListener("pointermove", (e) => {
  if (!dragging) return;
  moved += Math.abs(e.movementX) + Math.abs(e.movementY); idle = 0;
  want.yaw -= (e.movementX * 0.004) / zoom;
  want.pitch = Math.max(-1.4, Math.min(1.4, want.pitch + (e.movementY * 0.004) / zoom));
});
addEventListener("pointerup", (e) => {
  if (dragging && e.button === 0 && moved < 6) attack();
  dragging = false; held.delete("M0"); held.delete("M2"); showKeys();
});

// Counters can be dragged while the HUD tab is open.
const place: Record<string, [number, number]> = { "w-fps": [16, 16], "w-cps": [104, 16], "w-keys": [16, 72] };
for (const [id, pos] of Object.entries(place)) {
  const w = $(id), put = () => { w.style.left = `${pos[0]}px`; w.style.top = `${pos[1]}px`; };
  put();
  w.onpointerdown = (e) => w.setPointerCapture(e.pointerId);
  w.onpointermove = (e) => {
    if (!w.hasPointerCapture(e.pointerId)) return;
    const r = w.getBoundingClientRect();
    pos[0] = Math.max(0, Math.min(innerWidth - r.width, pos[0] + e.movementX)); pos[1] = Math.max(0, Math.min(innerHeight - r.height, pos[1] + e.movementY)); put();
  };
}

// Own art: an original pixel sword and hearts.
{
  const h = $<HTMLCanvasElement>("hand").getContext("2d")!;
  const px = (x: number, y: number, c: string) => { h.fillStyle = c; h.fillRect(x, y, 1, 1); };
  for (let i = 0; i < 10; i++) { px(5 + i, 10 - i, "#e9ecf5"); px(4 + i, 10 - i, "#aab4cc"); px(5 + i, 11 - i, "#7e89a6"); }
  for (const [x, y] of [[2, 8], [3, 9], [4, 11], [5, 12], [6, 13], [3, 10], [4, 10], [5, 11]]) px(x, y, "#6f68c9");
  for (const [x, y] of [[3, 12], [2, 13], [1, 14]]) { px(x, y, "#5a4231"); px(x + 1, y, "#3d2c20"); }
  document.querySelector(".hearts")!.innerHTML = Array(10).fill('<svg width="16" height="16" viewBox="0 0 8 8" shape-rendering="crispEdges"><path fill="#140508" d="M1 0h2v1h2V0h2v1h1v3H7v1H6v1H5v1H3V6H2V5H1V4H0V1h1z"/><path fill="#d8344a" d="M1 1h2v1h2V1h2v3H6v1H5v1H3V5H2V4H1z"/></svg>').join("");
  document.querySelector(".hotbar")!.innerHTML = "<i></i>".repeat(9);
}

const rgba = (hex: string, a: number) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255).concat(a);
let aside = 0, last = performance.now(), fps = 60, fpsAt = 0;

function frame(now: number) {
  const dt = Math.min(0.05, (now - last) / 1000), real = (now - last) / 1000; last = now;
  fps += (1 / Math.max(real, 0.001) - fps) * 0.05;

  // Walk, and drift the view a little when nothing is touched.
  const f = +held.has("KeyW") - +held.has("KeyS"), s = +held.has("KeyD") - +held.has("KeyA");
  if (f || s) {
    idle = 0;
    const v = 4.6 * dt, nx = p.x + (Math.sin(cam.yaw) * f + Math.cos(cam.yaw) * s) * v, nz = p.z + (-Math.cos(cam.yaw) * f + Math.sin(cam.yaw) * s) * v;
    let g = Math.floor(p.y - 1.62 + 0.01);
    if (block(Math.floor(nx), g, Math.floor(nz))) g++;
    if (!block(Math.floor(nx), g, Math.floor(nz)) && !block(Math.floor(nx), g + 1, Math.floor(nz))) {
      while (!block(Math.floor(nx), g - 1, Math.floor(nz))) g--;
      p.x = nx; p.z = nz; p.y += (g + 1.62 - p.y) * Math.min(1, dt * 14);
    }
  }
  idle += dt;
  if (idle > 1.5 && !dragging) want.yaw += Math.cos(now / 2600) * 0.05 * dt;
  const k = on("cine") ? 1 - Math.exp(-dt * (14 - num("cine", "amt") * 0.125)) : 1;
  cam.yaw += (want.yaw - cam.yaw) * k; cam.pitch += (want.pitch - cam.pitch) * k;

  const zTo = on("zoom") && (zoomHeld || held.has("KeyC")) ? num("zoom", "amt") : 1;
  zoom = str("zoom", "ease") === "Instant" ? zTo : zoom + (zTo - zoom) * Math.min(1, dt * 12);
  const base = on("fov") ? num("fov", "fov") : f > 0 ? 82 : 70;
  fov += (base - fov) * Math.min(1, dt * 10);
  hit = Math.max(0, hit - dt * 2.4); hurt = Math.max(0, hurt - dt * 2.6);
  swing = Math.min(1, swing + dt * 3.4 * (on("swing") ? num("swing", "spd") / 100 : 1));

  const wet = on("weather") ? str("weather", "kind") : "Clear";
  scene.draw({
    ...p, ...cam, fov: (2 * Math.atan(Math.tan((fov * Math.PI) / 360) / zoom) * 180) / Math.PI, clock: on("still") ? 0 : now / 1000,
    time: on("time") ? num("time", "hour") : 10, storm: wet === "Rain" ? 0.75 : wet === "Thunder" ? 1 : 0,
    fog: on("fog") ? num("fog", "thick") / 100 : 0, fogCol: rgba(str("fog", "color"), on("fog") ? 0.8 : 0), skyCol: rgba(str("sky", "color"), on("sky") ? 0.85 : 0),
    hit: hit > 0 ? 1 : 0, hitCol: rgba(on("hit") ? str("hit", "color") : "#ff3030", on("hit") ? num("hit", "amt") / 100 : 0.45),
    outline: on("outline") ? num("outline", "w") : 1.2, outlineCol: rgba(on("outline") ? str("outline", "color") : "#101010", 1).slice(0, 3), target: lookedAt({ ...p, ...cam }),
  });
  const keep = on("blur") ? Math.pow(0.55 + 0.4 * (num("blur", "amt") / 100), dt * 60) : 0;
  vctx.globalAlpha = 1 - keep; vctx.drawImage(scene.canvas, 0, 0);

  // Whole-picture effects sit under the HUD, so text stays sharp.
  const tilt = hurt * (on("shake") ? num("shake", "amt") / 100 : 1);
  $("game").style.transform = tilt ? `rotate(${-Math.sin(tilt * Math.PI) * 7}deg) scale(1.08)` : "";
  $("game").style.filter = on("grade") ? `saturate(${num("grade", "sat")}%) contrast(${num("grade", "con")}%) brightness(${num("grade", "bri")}%)` : "";
  $("tint").style.opacity = on("grade") ? `${num("grade", "tint") / 100}` : "0";
  $("tint").style.background = str("grade", "color");

  const hidden = clean && on("clean");
  const sw = Math.sin(swing * Math.PI), it = on("item");
  // The bar would cover the held item, so it moves aside while the bar is open.
  aside += (+document.body.classList.contains("open") - aside) * Math.min(1, dt * 10);
  $("hand").style.transform = `translate(${-aside * 270 * Math.min(1, innerWidth / 860)}px, 0) translate(${(it ? num("item", "x") * 0.5 : 0) - sw * 16}vh, ${(it ? -num("item", "y") * 0.5 : 0) + sw * 5}vh) rotate(${-18 - sw * 48}deg) scale(${it ? num("item", "size") / 100 : 1})`;
  $("hand").style.visibility = hidden || zoom > 1.6 ? "hidden" : "";

  fctx.clearRect(0, 0, fx.width, fx.height);
  if (wet !== "Clear") {
    fctx.strokeStyle = "rgba(170,190,235,.45)"; fctx.lineWidth = 2; fctx.beginPath();
    for (let i = 0; i < 170; i++) { const x = (i * 97.3) % fx.width, y = ((i * 61.7 + now * (1.1 + (i % 5) * 0.12)) % (fx.height + 60)) - 60; fctx.moveTo(x, y); fctx.lineTo(x - 2, y + 34); }
    fctx.stroke();
    if (wet === "Thunder" && now % 5200 < 90) { fctx.fillStyle = "rgba(225,230,255,.35)"; fctx.fillRect(0, 0, fx.width, fx.height); }
  }
  bits = bits.filter((b) => (b.life -= dt) > 0);
  fctx.fillStyle = "#fff3c4";
  for (const b of bits) { b.vy += 420 * dt; b.x += b.vx * dt; b.y += b.vy * dt; const z = b.s * Math.min(1, b.life * 2); fctx.fillRect(b.x - z / 2, b.y - z / 2, z, z); }

  drawCross(!(hidden && str("clean", "cross") === "Hide"));
  $("vanilla").style.visibility = hidden ? "hidden" : "";
  for (const [id, w] of [["fps", "w-fps"], ["cps", "w-cps"], ["keys", "w-keys"]]) $(w).style.display = on(id) && !hidden ? "" : "none";
  $("w-keys").style.transform = `scale(${num("keys", "size") / 100})`; $("w-keys").style.transformOrigin = "0 0";
  clicks = clicks.filter((t) => now - t < 1000);
  $("w-cps").firstElementChild!.textContent = `${clicks.length} CPS`;
  if (now - fpsAt > 400) { fpsAt = now; $("w-fps").firstElementChild!.textContent = `${Math.round(fps)} FPS`; }
  requestAnimationFrame(frame);
}

function drawCross(show: boolean) {
  const c = cross; c.clearRect(0, 0, 80, 80);
  if (!show) return;
  const own = on("cross"), shape = own ? str("cross", "shape") : "Cross", r = own ? num("cross", "size") : 8;
  c.fillStyle = c.strokeStyle = own ? str("cross", "color") : "rgba(255,255,255,.85)";
  if (shape === "Dot") { c.beginPath(); c.arc(40, 40, r / 2, 0, 7); c.fill(); }
  else if (shape === "Ring") { c.lineWidth = 2; c.beginPath(); c.arc(40, 40, r, 0, 7); c.stroke(); }
  else { const g = shape === "Gap" ? 4 : 0; for (const [x, y, w, h] of [[40 + g, 39, r, 2], [40 - g - r, 39, r, 2], [39, 40 + g, 2, r], [39, 40 - g - r, 2, r]]) c.fillRect(x, y, w, h); }
}

/* ---------- a picture for every module, made with the same little world ---------- */
function makeThumbs() {
  const small = createScene(); small.resize(340, 200);
  const base = { x: 32.5, y: 11.62, z: 30.2, yaw: 0, pitch: -0.12, fov: 70, time: 10, clock: 12, storm: 0, fog: 0, fogCol: [0, 0, 0, 0], skyCol: [0, 0, 0, 0], hit: 0, hitCol: [0, 0, 0, 0], outline: 0, outlineCol: [0, 0, 0], target: [0, -99, 0] };
  const wide = { y: 21, pitch: -0.12, fov: 62 }, close = { z: 28.9, y: 11.7, pitch: -0.08 };
  const sword = $<HTMLCanvasElement>("hand");
  const blade = (g: CanvasRenderingContext2D, x: number, y: number, turn: number, size: number, a = 1) => { g.save(); g.imageSmoothingEnabled = false; g.globalAlpha = a; g.translate(x, y); g.rotate(turn); g.drawImage(sword, -size * 0.2, -size * 0.85, size, size); g.restore(); };
  const text = (g: CanvasRenderingContext2D, t: string) => { g.fillStyle = "rgba(7,7,10,.35)"; g.fillRect(0, 0, 340, 200); g.fillStyle = "#fff"; g.font = "900 150px Archivo"; g.fontStretch = "extra-condensed"; g.textAlign = "center"; g.fillText(t, 170, 138); };
  // Look down at the widest bit of water.
  let lake = { ...wide }, most = -1;
  for (let x = 0; x < 64; x += 2) for (let z = 0; z < 64; z += 2) {
    let n = 0; for (let a = -5; a <= 5; a++) for (let b = -4; b <= 4; b++) if (block(x + a, 7, z + b) === 7 && !block(x + a, 8, z + b)) n++;
    if (n > most) { most = n; lake = { x, z: z + 6, y: 13, pitch: -0.8, fov: 50 } as typeof lake; }
  }
  type Pic = { v?: Partial<Parameters<typeof small.draw>[0]>; css?: string; top?: (g: CanvasRenderingContext2D) => void };
  const pics: Record<string, Pic> = {
    time: { v: { ...wide, yaw: -0.5, time: 17.4 } },
    weather: { v: { ...wide, yaw: 0.9, storm: 1 }, top: (g) => { g.strokeStyle = "rgba(190,205,245,.6)"; g.lineWidth = 2; g.beginPath(); for (let i = 0; i < 70; i++) { const x = (i * 61.3) % 340, y = (i * 37.7) % 200; g.moveTo(x, y); g.lineTo(x - 3, y + 24); } g.stroke(); } },
    fog: { v: { ...wide, y: 17, yaw: 0.9, fog: 0.75, fogCol: [0.8, 0.84, 0.93, 0.9] } },
    sky: { v: { ...wide, yaw: 2.4, pitch: 0.22, skyCol: [0.55, 0.42, 1, 0.95] } },
    grade: { v: { ...wide, yaw: 0.4 }, top: (g) => { g.save(); g.beginPath(); g.moveTo(190, 0); g.lineTo(340, 0); g.lineTo(340, 200); g.lineTo(130, 200); g.clip(); g.filter = "saturate(2.1) contrast(1.25) hue-rotate(-14deg)"; g.drawImage(small.canvas, 0, 0); g.restore(); g.strokeStyle = "#fff"; g.lineWidth = 3; g.beginPath(); g.moveTo(190, 0); g.lineTo(130, 200); g.stroke(); } },
    blur: { top: (g) => { for (let i = 1; i < 14; i++) { small.draw({ ...base, yaw: 0.9 + i * 0.022 }); g.globalAlpha = 1 / (i + 1); g.drawImage(small.canvas, 0, 0); } g.globalAlpha = 1; } },
    zoom: { v: { fov: 24, pitch: 0.02 } },
    cine: { v: { ...wide, yaw: -0.4, time: 7 }, top: (g) => { g.fillStyle = "#000"; g.fillRect(0, 0, 340, 26); g.fillRect(0, 174, 340, 26); } },
    fov: { v: { yaw: 0.5, fov: 118, y: 13 } },
    shake: { css: "rotate", top: (g) => { const r = g.createRadialGradient(170, 100, 60, 170, 100, 200); r.addColorStop(0, "rgba(255,30,40,0)"); r.addColorStop(1, "rgba(255,30,40,.75)"); g.fillStyle = r; g.fillRect(0, 0, 340, 200); } },
    item: { v: { yaw: 0.8 }, top: (g) => blade(g, 150, 220, -0.05, 230) },
    swing: { v: { yaw: 0.8 }, top: (g) => { for (let i = 0; i < 5; i++) blade(g, 190, 215, 0.35 - (4 - i) * 0.3 + 0.2, 210, 0.14 + i * i * 0.054); } },
    hit: { v: { ...close, hit: 1, hitCol: [0.73, 0.7, 1, 0.75], target: [32, 11, 26] } },
    outline: { v: { x: 34.1, z: 28.6, y: 12.7, yaw: -0.67, pitch: -0.38, fov: 62, outline: 6, outlineCol: [1, 1, 1], target: [32, 11, 26] } },
    parts: { v: { ...close }, top: (g) => { let s = 5; const r = () => (s = (s * 16807) % 2147483647) / 2147483647; for (let i = 0; i < 46; i++) { const a = r() * 6.28, d = 20 + r() * 130, z = 5 + r() * 11; g.fillStyle = ["#fff3c4", "#ffd75e", "#fff"][i % 3]; g.fillRect(170 + Math.cos(a) * d, 95 + Math.sin(a) * d * 0.7, z, z); } } },
    clean: { v: { ...wide, yaw: 2.2, time: 9 } },
    cross: { v: { yaw: 1.2 }, top: (g) => { g.fillStyle = "rgba(7,7,10,.25)"; g.fillRect(0, 0, 340, 200); g.fillStyle = "#fff"; for (const [x, y, w, h] of [[182, 82, 40, 8], [118, 82, 40, 8], [166, 98, 8, 40], [166, 34, 8, 40]]) g.fillRect(x, y, w, h); } },
    keys: { v: { yaw: 1.8 }, top: (g) => { g.fillStyle = "rgba(7,7,10,.3)"; g.fillRect(0, 0, 340, 200); g.font = "800 32px Archivo"; g.textAlign = "center"; for (const [t, x, y] of [["W", 142, 14], ["A", 80, 76], ["S", 142, 76], ["D", 204, 76]] as const) { g.fillStyle = t === "W" ? "#b9b4ff" : "rgba(10,10,15,.8)"; g.fillRect(x, y, 56, 56); g.fillStyle = t === "W" ? "#0b0b11" : "#fff"; g.fillText(t, x + 28, y + 39); } } },
    fps: { v: { ...wide, yaw: 1.4 }, top: (g) => text(g, "240") },
    cps: { v: { ...close }, top: (g) => text(g, "12") },
    auto: { v: { ...wide, y: 23, yaw: 0.9, pitch: -0.42 }, top: (g) => { g.strokeStyle = "#fff"; g.lineWidth = 4; g.setLineDash([14, 9]); for (const k of [1, 0.55]) { g.beginPath(); g.ellipse(170, 118, 138 * k, 58 * k, 0, 0, 7); g.stroke(); } } },
    steady: { v: { ...wide, yaw: 1.7 }, top: (g) => { g.fillStyle = "rgba(7,7,10,.4)"; g.fillRect(0, 0, 340, 200); g.lineWidth = 6; g.strokeStyle = "#b9b4ff"; g.beginPath(); g.moveTo(0, 90); [30, 130, 50, 120, 62, 104, 80, 90].forEach((y, i) => g.lineTo(18 + i * 20, y)); g.lineTo(340, 90); g.stroke(); } },
    far: { v: { ...wide, y: 17, yaw: 0.9 }, top: (g) => { const s = el("canvas"); s.width = 34; s.height = 12; s.getContext("2d")!.drawImage(small.canvas, 0, 0, 340, 118, 0, 0, 34, 12); g.imageSmoothingEnabled = false; g.drawImage(s, 0, 0, 340, 118); g.imageSmoothingEnabled = true; } },
    flat: { v: { yaw: 0.8, pitch: -0.75 }, top: (g) => { for (const [x, y, s, t] of [[90, 150, 90, 0.5], [215, 95, 62, 0.9], [225, 185, 110, 0.35]]) { g.save(); g.translate(x, y); g.scale(1, 0.62); blade(g, 0, 0, t, s); g.restore(); } } },
    still: { v: lake },
  };
  for (const [id, p] of Object.entries(pics)) {
    small.draw({ ...base, ...p.v });
    const c = el("canvas"); c.width = 340; c.height = 200; const g = c.getContext("2d")!;
    if (p.css) { g.save(); g.translate(170, 100); g.rotate(-0.2); g.scale(1.3, 1.3); g.drawImage(small.canvas, -170, -100); g.restore(); } else g.drawImage(small.canvas, 0, 0);
    p.top?.(g); thumbs[id] = c;
  }
}
document.fonts.load("900 40px Archivo").finally(() => { makeThumbs(); drawTabs(); toggle(true); requestAnimationFrame(frame); });
