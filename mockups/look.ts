// Mockup of Nox's new look: poster main screen, today's editor, today's mods screen, in-game bar.
import { api } from "../src/api";
import { buildFigure } from "../src/figure";
import { turntable } from "../src/turntable";
import { MODS } from "../src/data";
import { label, tileArt } from "../src/tileart";

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;
const esc = (s: string) => s.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);
const SCREENS = { main: "Main", edit: "Edit profile", mods: "Mods", game: "In game" };
const VERSIONS = ["26.4.1", "1.21.11", "1.20.6", "1.19.4", "1.18.2", "1.17.1", "1.16.5", "1.15.2", "1.14.4"];

type Mod = { id: string; name: string; desc: string; icon: string; downloads: number };
const plain: Mod[] = MODS.map((m, i) => ({ ...m, icon: "", downloads: 9e6 - i * 7e5 }));
const profiles = [
  { name: "Survival", v: "1.21.11", mods: plain.slice(2, 5), fast: true },
  { name: "Skyblock", v: "1.20.6", mods: plain.slice(3, 4), fast: true },
  { name: "Speedrun", v: "1.16.5", mods: [] as Mod[], fast: false },
];
const query = new URLSearchParams(location.search);
let screen = (query.get("screen") ?? "main") as keyof typeof SCREENS;
let sel = 0, progress = 1, loading = false, moving = true;
let images: Record<string, string> = {}, found: Mod[] = plain, typed = "";
const P = () => profiles[sel];
const has = (id: string) => P().mods.some((m) => m.id === id);

/* ---------- pictures ---------- */
const pic = (v: string) => {
  const u = images[v] ?? images[v.split(".").slice(0, 2).join(".")];
  return `background-image:linear-gradient(to top,rgba(7,7,10,.88),rgba(7,7,10,.05) 75%),${u && /^https:\/\/launchercontent\.mojang\.com\/[\w./-]+$/.test(u) ? `url(${u}),` : ""}url(${tileArt(v)})`;
};
const picture = (w: number, h: number, paint: (x: number, y: number) => string) => {
  const c = document.createElement("canvas"); c.width = w; c.height = h; const g = c.getContext("2d")!;
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) { g.fillStyle = paint(x, y); g.fillRect(x, y, 1, 1); }
  return `url(${c.toDataURL()})`;
};
let seed = 9; const rnd = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
// Slow pixel clouds that show through the letters of the profile name; the pattern repeats seamlessly.
document.documentElement.style.setProperty("--sky", picture(96, 48, (x, y) => {
  const u = (x / 96) * (2 * Math.PI), v = (y / 48) * 2 * Math.PI;
  const n = Math.sin(u * 2 + Math.sin(v) * 1.4) + Math.sin(v * 2 + Math.cos(u) * 1.7) + 0.7 * Math.sin(u * 4 - v * 3) + (rnd() - 0.5) * 0.35;
  return n > 1.25 ? "#d3cfff" : n > 0.3 ? "#c4bfff" : n > -0.9 ? "#b9b4ff" : "#a79fff";
}));

/* ---------- real mods from Modrinth ---------- */
type Hit = { slug: string; title: string; description: string; icon_url: string | null; downloads: number };
let asked = 0;
async function search(q: string) {
  const n = ++asked;
  const facets = JSON.stringify([["categories:fabric"], ["project_type:mod"], [`versions:${P().v}`]]);
  try {
    const r = await fetch(`https://api.modrinth.com/v2/search?limit=30&query=${encodeURIComponent(q)}&facets=${encodeURIComponent(facets)}`);
    const list = ((await r.json()).hits as Hit[]).map((h): Mod => ({ id: h.slug, name: h.title, desc: h.description, downloads: h.downloads, icon: /^https:\/\/cdn\.modrinth\.com\/[\w./%-]+$/.test(h.icon_url ?? "") ? h.icon_url! : "" }));
    if (n !== asked) return;
    found = list;
    for (const p of profiles) p.mods = p.mods.map((m) => list.find((x) => x.id === m.id) ?? m);
  } catch { if (n === asked) found = plain.filter((m) => m.name.toLowerCase().includes(q.toLowerCase())); }
  if (screen === "mods") drawList();
}

/* ---------- screens ---------- */
const roll = (t: string, attrs: string, cls = "") => `<button class="roll ${cls}" ${attrs}><span data-t="${esc(t)}">${esc(t)}</span></button>`;
const count = (n: number) => (n ? `${n} mod${n > 1 ? "s" : ""}` : "no mods");
const UI: Record<string, () => string> = {
  main: () => `<div class="foot"><button class="play" data-do="play"><b>Play</b></button>
    <div class="about">${P().v}, ${count(P().mods.length)}<div>${roll("Edit", 'data-go="edit"')}${roll("Mods", 'data-go="mods"')}</div></div><span class="sp"></span>
    <div class="others">${profiles.map((p, i) => (i === sel ? "" : roll(p.name, `data-sel="${i}"`))).join("")}${roll("New profile", "", "new")}</div></div>`,
  edit: () => `<input class="nameedit" aria-label="Profile name" value="${esc(P().name)}" maxlength="24"><div class="side"><h2 class="title">Edit profile</h2>
    <div class="vtiles" role="radiogroup" aria-label="Minecraft version">${VERSIONS.map((v, i) => `<button class="vtile" role="radio" aria-checked="${v === P().v}" data-v="${v}" style="${pic(v)}"><b>${v}</b><span>${label(v, i === 0)}</span></button>`).join("")}</div>
    <div class="perf row"><span>Performance</span><span class="sp"></span><button class="${P().fast ? "on" : ""}" data-do="fast" aria-pressed="${P().fast}">${P().fast ? "On" : "Off"}</button></div>
    <div class="ends row"><button class="btn danger">Delete profile</button><span class="sp"></span><button class="btn" data-go="main">Cancel</button><button class="btn go" data-go="main">Save</button></div></div>`,
  mods: () => `<div class="side" style="padding-bottom:0"><div class="modhead"><div><h2 class="title">Mods</h2><div class="sub">${esc(P().name)}, ${P().v}</div></div><button class="btn" data-go="main">Done</button></div>
    <label class="search"><svg viewBox="0 0 24 24" fill="none" stroke="#9a99a8" stroke-width="2" aria-hidden="true"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg><input id="find" placeholder="Search mods" aria-label="Search mods" value="${esc(typed)}"></label>
    <div class="mod-list scroll" id="list"></div></div>`,
  game: () => "",
};
const big = (n: number) => (n >= 1e6 ? `${(n / 1e6).toFixed(n >= 1e7 ? 0 : 1)}M` : `${Math.round(n / 1e3)}K`);
function tile(m: Mod) {
  const hue = [...m.id].reduce((a, ch) => a * 31 + ch.charCodeAt(0), 7) % 360, on = has(m.id), img = `src="${esc(m.icon)}" alt="" loading="lazy" referrerpolicy="no-referrer"`;
  return `<div class="mtile" style="--hue:${hue}">${m.icon ? `<img class="mbg" ${img}><img class="micon" ${img}>` : `<span class="micon">${esc(m.name.slice(0, 1))}</span>`}
    <div class="mt"><b>${esc(m.name)}</b><span>${esc(m.desc)}</span><em>${big(m.downloads)} downloads</em></div>
    <button class="madd ${on ? "on" : ""}" data-mod="${esc(m.id)}" aria-label="${on ? "Remove" : "Add"} ${esc(m.name)}">${on ? '<i class="ok">&#10003;</i><i class="x">&#10005;</i>' : "+"}</button></div>`;
}
function drawList() {
  const list = $("list"), top = list.scrollTop, q = typed.trim(), rest = found.filter((m) => q || !has(m.id));
  list.innerHTML = (!q && P().mods.length ? `<div class="mhd">Your mods</div><div class="mtiles">${P().mods.map(tile).join("")}</div>` : "")
    + `<div class="mhd">${q ? "Results" : "Popular on Modrinth"}</div>${rest.length ? `<div class="mtiles">${rest.map(tile).join("")}</div>` : '<div class="empty">Nothing found. Try another word.</div>'}`;
  list.scrollTop = top;
}
const find = (id: string) => found.find((m) => m.id === id) ?? P().mods.find((m) => m.id === id);

let shown = "";
function draw() {
  document.body.dataset.screen = screen;
  const nav = (id: string, o: Record<string, string>, cur: string) => { $(id).innerHTML = Object.entries(o).map(([k, t]) => `<button data-k="${k}" aria-pressed="${k === cur}">${t}</button>`).join(""); };
  nav("screens", SCREENS, screen);
  $("motion").textContent = `Animations: ${moving ? "on" : "off"}`;
  const game = screen === "game", frame = $<HTMLIFrameElement>("ingame");
  frame.hidden = !game; $("fig").hidden = game;
  if (game) { if (!frame.getAttribute("src")) frame.src = "./panel.html"; } else frame.removeAttribute("src");
  document.querySelector<HTMLElement>(".head")!.hidden = game;
  $("ui").innerHTML = UI[screen]();
  if (screen === "mods") drawList();
  const w = $("word"), key = screen + P().name;
  if (screen === "main" && key !== shown) {
    w.querySelectorAll("span").forEach((s) => { s.textContent = P().name; });
    w.style.fontSize = "100px"; w.style.fontSize = `${Math.min(560, (1150 / w.offsetWidth) * 100)}px`;
    w.classList.remove("in"); void w.offsetWidth; w.classList.add("in");
  }
  shown = key; showProgress();
}

/* ---------- the player: breathes, and looks toward the mouse ---------- */
const rig = $("rig");
const nativeMedia = window.matchMedia.bind(window);
window.matchMedia = (q) => (q.includes("reduced-motion") ? ({ get matches() { return !moving; } } as MediaQueryList) : nativeMedia(q));
const table = turntable(rig);
document.documentElement.style.setProperty("--skin", 'url("https://textures.minecraft.net/texture/1ac6fdd16389af1de511377942823c361bbd7f5d0bb3331ffe6a1ddc16d7f753")');
rig.innerHTML = buildFigure(true, false);
const faces = [...rig.children];
const limb = (parts: number[], ox: number, oy: number) => {
  const g = document.createElement("u"); g.style.transformOrigin = `${ox}px ${oy}px 0`;
  parts.forEach((p) => g.append(...faces.slice(p * 6, p * 6 + 6))); rig.append(g); return g;
};
const headG = limb([0, 6], 0, -80), armL = limb([2, 8], -50, -76), armR = limb([3, 9], 50, -76);
limb([1, 7, 4, 5, 10, 11], 0, 0); table.refresh();

const mouse = { x: 600, y: 300, at: 0 }, gaze = { x: 0, y: 0 };
addEventListener("pointermove", (e) => { const r = $("win").getBoundingClientRect(); mouse.x = ((e.clientX - r.left) / r.width) * 1200; mouse.y = ((e.clientY - r.top) / r.height) * 760; mouse.at = performance.now(); });

const dust = $<HTMLCanvasElement>("dust").getContext("2d")!;
const motes = Array.from({ length: 46 }, () => ({ x: rnd() * 1200, y: rnd() * 760, z: 0.3 + rnd() ** 2, w: rnd() * 9 }));
let before = performance.now(), painted = 0;
function frame(now: number) {
  requestAnimationFrame(frame);
  const dt = Math.min(0.1, (now - before) / 1000); before = now;
  if (screen === "game" || document.hidden) return;
  const t = moving ? now / 1000 : 0;
  // With no mouse movement for a while, glance around on its own.
  const alone = now - mouse.at > 5000, fx = screen === "main" ? 730 : 300, fy = screen === "main" ? 400 : 250;
  const tx = !moving ? 0 : alone ? Math.sin(t * 0.5) * 16 * Math.sin(t * 0.21) : Math.max(-38, Math.min(38, (mouse.x - fx) / 14)) + 10;
  const ty = !moving ? 0 : alone ? Math.sin(t * 0.37) * 4 : Math.max(-20, Math.min(16, (fy - mouse.y) / 22));
  const k = 1 - Math.exp(-dt * 6); gaze.x += (tx - gaze.x) * k; gaze.y += (ty - gaze.y) * k;
  headG.style.transform = `rotateY(${gaze.x.toFixed(2)}deg) rotateX(${gaze.y.toFixed(2)}deg)`;
  const a = 3 + Math.cos(t * 1.8) * 2.4, b = Math.sin(t * 1.34) * 3;
  armL.style.transform = `rotateZ(${a.toFixed(2)}deg) rotateX(${b.toFixed(2)}deg)`; armR.style.transform = `rotateZ(${(-a).toFixed(2)}deg) rotateX(${(-b).toFixed(2)}deg)`;
  // The name slides a little against the mouse, which gives the poster depth.
  $("word").style.translate = moving ? `${((600 - mouse.x) / 70).toFixed(1)}px ${((380 - mouse.y) / 90).toFixed(1)}px` : "";
  if (now - painted < 33) return;
  const step = (now - painted) / 1000; painted = now;
  dust.clearRect(0, 0, 1200, 760);
  for (const m of motes) {
    if (moving) { m.y -= Math.min(step, 0.1) * 16 * m.z; m.x += Math.sin(t * 0.4 + m.w) * 0.12; }
    if (m.y < -8) { m.y = 768; m.x = Math.random() * 1200; }
    const s = Math.max(2, Math.round(m.z * 6)); dust.fillStyle = `rgba(214,211,255,${(0.16 + 0.3 * m.z * (0.6 + 0.4 * Math.sin(t + m.w))).toFixed(2)})`;
    dust.fillRect(Math.round(m.x), Math.round(m.y), s, s);
  }
}

/* ---------- playing (pretend), mods ---------- */
function showProgress() {
  $("word").style.setProperty("--p", `${progress * 100}%`);
  const b = document.querySelector<HTMLElement>("[data-do=play] b"); if (b) b.textContent = loading ? "Stop" : "Play";
}
function play() {
  if (loading) { loading = false; progress = 1; table.face(false); return showProgress(); }
  loading = true; progress = 0; table.face(true); const t0 = performance.now();
  const step = (t: number) => {
    if (!loading) return;
    progress = Math.min(1, Math.max(0, t - t0) / 6000);
    if (progress === 1) { loading = false; table.face(false); }
    showProgress(); if (loading) requestAnimationFrame(step);
  };
  requestAnimationFrame(step); showProgress();
}
const toggleMod = (id: string) => { const m = find(id); if (m) { P().mods = has(id) ? P().mods.filter((x) => x.id !== id) : [...P().mods, m]; drawList(); } };

let wait = 0;
$("ui").oninput = (e) => { const i = e.target as HTMLInputElement; if (i.id === "find") { typed = i.value; clearTimeout(wait); wait = window.setTimeout(() => search(typed.trim()), 300); } };
$("fig").onclick = () => { if (screen === "main") play(); };
$("win").onclick = (e) => {
  const b = (e.target as Element).closest<HTMLElement>("[data-go],[data-sel],[data-v],[data-mod],[data-do]"); if (!b) return;
  const d = b.dataset, name = document.querySelector<HTMLInputElement>(".nameedit")?.value.trim(); if (name) P().name = name;
  if (d.do === "play") return play();
  if (d.mod) return toggleMod(d.mod);
  if (d.v) { P().v = d.v; document.querySelectorAll<HTMLElement>(".vtile").forEach((x) => x.setAttribute("aria-checked", String(x.dataset.v === d.v))); search(typed); return; }
  if (d.do === "fast") { P().fast = !P().fast; b.className = P().fast ? "on" : ""; b.textContent = P().fast ? "On" : "Off"; b.setAttribute("aria-pressed", String(P().fast)); return; }
  if (d.go) screen = d.go as typeof screen;
  if (d.sel) { sel = +d.sel; if (loading) play(); search(typed); }
  draw();
};
$("screens").onclick = (e) => { const k = (e.target as HTMLElement).dataset.k; if (k) { screen = k as typeof screen; draw(); } };
$("motion").onclick = () => { moving = !moving; document.body.classList.toggle("still", !moving); draw(); };

const fit = () => { const f = $("fit"); $("win").style.transform = `translate(-50%, -50%) scale(${Math.min(f.clientWidth / 1200, f.clientHeight / 760)})`; };
addEventListener("resize", fit);
draw(); fit(); requestAnimationFrame(frame); search("");
api.versionImages().then((i) => { images = i; if (screen === "edit") draw(); });
document.fonts.load("900 40px Archivo").then(() => { shown = ""; draw(); });
