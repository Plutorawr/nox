// Mockup page only (not part of the app): try ideas for the main screen.
import { buildFigure, defaultSkin } from "../src/figure";

document.documentElement.style.setProperty("--skin", `url("${defaultSkin()}")`);

// ---- a turnable, lit figure -----------------------------------------------------------

type Light = "baked" | "lit" | "drama";
type Vec = [number, number, number];
interface Face { el: HTMLElement; n: Vec; base: number }
interface Fig {
  root: HTMLElement; rig: HTMLElement; faces: Face[];
  rx: number; ry: number; vy: number; idle: number; dragging: boolean; moved: number;
  busy: boolean; onClick?: () => void;
}
let light: Light = "lit";
const figs = new Set<Fig>();

function normalOf(t: string): Vec {
  if (t.includes("rotateY(180deg)")) return [0, 0, -1];
  if (t.includes("rotateY(90deg)")) return [1, 0, 0];
  if (t.includes("rotateY(-90deg)")) return [-1, 0, 0];
  if (t.includes("rotateX(90deg)")) return [0, -1, 0];
  if (t.includes("rotateX(-90deg)")) return [0, 1, 0];
  return [0, 0, 1];
}

/** Makes `.fig` inside `root` a turnable figure. */
function makeFig(root: HTMLElement, onClick?: () => void): Fig {
  const rig = root.querySelector<HTMLElement>(".rig")!;
  rig.innerHTML = buildFigure(false, false);
  const faces = [...rig.querySelectorAll<HTMLElement>("i")].map((el) => ({
    el, n: normalOf(el.style.transform), base: Number(/brightness\(([\d.]+)\)/.exec(el.style.filter)?.[1] ?? 1),
  }));
  const f: Fig = { root, rig, faces, rx: -10, ry: -28, vy: 0, idle: 9, dragging: false, moved: 0, busy: false, onClick };
  const btn = root.querySelector<HTMLElement>(".fig")!;
  let lx = 0, ly = 0, lt = 0;
  btn.addEventListener("pointerdown", (e) => {
    btn.setPointerCapture(e.pointerId);
    f.dragging = true; f.moved = 0; f.vy = 0;
    lx = e.clientX; ly = e.clientY; lt = performance.now();
  });
  btn.addEventListener("pointermove", (e) => {
    if (!f.dragging) return;
    const dx = e.clientX - lx, dy = e.clientY - ly, now = performance.now();
    f.moved += Math.abs(dx) + Math.abs(dy);
    f.ry += dx * 0.5;
    f.rx = Math.max(-40, Math.min(20, f.rx - dy * 0.3));
    f.vy = (dx * 0.5) / Math.max(1, now - lt) * 1000;
    lx = e.clientX; ly = e.clientY; lt = now;
    btn.classList.toggle("grabbing", f.moved > 4);
  });
  const end = () => {
    if (!f.dragging) return;
    f.dragging = false; f.idle = 0;
    btn.classList.remove("grabbing");
    if (f.moved <= 4) { f.vy = 0; f.onClick?.(); }
  };
  btn.addEventListener("pointerup", end);
  btn.addEventListener("pointercancel", end);
  figs.add(f);
  return f;
}

const L = norm([-0.45, -0.6, 0.66]); // light from upper left, in front
function norm(v: Vec): Vec { const l = Math.hypot(...v); return [v[0] / l, v[1] / l, v[2] / l]; }

function draw(f: Fig) {
  f.rig.style.transform = `rotateX(${f.rx}deg) rotateY(${f.ry}deg)`;
  const a = (f.rx * Math.PI) / 180, b = (f.ry * Math.PI) / 180;
  const ca = Math.cos(a), sa = Math.sin(a), cb = Math.cos(b), sb = Math.sin(b);
  for (const face of f.faces) {
    if (light === "baked") { face.el.style.filter = `brightness(${face.base})`; continue; }
    const [x, y, z] = face.n;
    // rotateY then rotateX, the way CSS applies "rotateX() rotateY()".
    const x1 = cb * x + sb * z, z1 = -sb * x + cb * z;
    const y2 = ca * y - sa * z1, z2 = sa * y + ca * z1;
    if (z2 < -0.05) continue; // facing away, not visible
    const d = Math.max(0, x1 * L[0] + y2 * L[1] + z2 * L[2]);
    const v = light === "lit" ? 0.4 + 0.78 * d : 0.16 + 1.05 * d;
    face.el.style.filter = `brightness(${v.toFixed(3)})`;
  }
  // The floor shadow leans away from the light and stretches as the figure turns.
  const sh = f.root.querySelector<HTMLElement>(".cshadow");
  if (sh) sh.style.transform = light === "drama" ? `translate(34px, 6px) skewX(-38deg) scaleX(${1.25 + 0.15 * Math.abs(Math.sin(b))})` : "";
}

let last = performance.now();
function loop(now: number) {
  const dt = Math.min(0.05, (now - last) / 1000);
  last = now;
  for (const f of figs) {
    if (!f.root.isConnected) { figs.delete(f); continue; }
    if (!f.dragging) {
      f.idle += dt;
      if (Math.abs(f.vy) > 4) { f.ry += f.vy * dt; f.vy *= Math.pow(0.05, dt); }
      else if (f.idle > 1.2) {
        // after letting go, ease back into the slow spin
        const speed = f.busy ? 80 : 20;
        f.ry += speed * Math.min(1, (f.idle - 1.2) / 1.5) * dt;
        f.rx += (-10 - f.rx) * Math.min(1, dt * 1.5);
      }
    }
    draw(f);
  }
  requestAnimationFrame(loop);
}
requestAnimationFrame(loop);

// ---- page --------------------------------------------------------------------------------

const $ = (id: string) => document.getElementById(id)!;
interface Opt { name: string; desc: string; render: (stage: HTMLElement) => void }
let tab = 0;
const pick = [1, 0, 0];

const scene = (extra = "") => `
  <div class="scene mscene">
    ${extra}
    <div class="cshadow"></div>
    <button class="fig" aria-label="Play"><div class="rig"></div></button>
    <div class="pill-row"><button class="pill"><span class="plabel">PLAY</span></button></div>
  </div>
  <div class="mstatus">READY · CLICK YOUR PLAYER TO PLAY</div>`;

// Q1: shading + turning
const shading: Opt[] = [
  { name: "A · Soft", desc: "Today's fixed shading (the light turns with the player) plus a soft shadow on the floor under the feet.", render: () => (light = "baked") },
  { name: "B · Studio light", desc: "A real light from the upper left: sides darken as they turn away, like a lamp in a room. Soft floor shadow.", render: () => (light = "lit") },
  { name: "C · Dramatic", desc: "Strong light and deep shadows, a violet rim glow behind the player, and a long shadow cast across the floor.", render: () => (light = "drama") },
];

// Q2: loading ring
let launching: (() => void) | null = null;
const ringOpts: Opt[] = [
  { name: "A · Charge", desc: "The ring fills with a glowing comet head, sparks rise from it and light grows up the player from below.", render: (s) => ring(s, "charge") },
  { name: "B · Runes", desc: "A circle of marks lights up one by one while two thin rings turn in opposite directions, faster while loading.", render: (s) => ring(s, "runes") },
  { name: "C · Portal", desc: "The floor becomes a portal: ripples spread outward, a beam of light rises up the player as it loads, then a flash when the game starts.", render: (s) => ring(s, "portal") },
];

const STEPS = ["GETTING JAVA 21", "GETTING JAVA 21", "GETTING FABRIC", "DOWNLOADING GAME", "DOWNLOADING ASSETS", "DOWNLOADING ASSETS", "STARTING"];

function ring(stage: HTMLElement, kind: "charge" | "runes" | "portal") {
  const svgFor = () => {
    if (kind === "charge") return `
      <circle cx="150" cy="150" r="142" class="r-track"/>
      <circle cx="150" cy="150" r="142" class="r-fill" pathLength="100" stroke-dasharray="0 100" transform="rotate(-90 150 150)"/>
      <circle cx="150" cy="8" r="9" class="r-head" transform="rotate(0 150 150)"/>
      <circle cx="150" cy="150" r="132" class="r-inner"/>`;
    if (kind === "runes") {
      let t = "";
      for (let i = 0; i < 48; i++) t += `<line x1="150" y1="6" x2="150" y2="${i % 4 ? 20 : 26}" class="tick" transform="rotate(${i * 7.5} 150 150)"/>`;
      return `<g class="spin a"><circle cx="150" cy="150" r="146" class="dash1"/></g>
        <g class="ticks">${t}</g>
        <g class="spin b"><circle cx="150" cy="150" r="112" class="dash2"/></g>
        <circle cx="150" cy="150" r="100" class="r-inner"/>`;
    }
    return `<circle cx="150" cy="150" r="146" class="p-disc"/>`;
  };
  stage.innerHTML = `<div class="mwrap ring-${kind}">${scene(`
    <div class="uplight"></div><div class="beam"></div>
    <div class="mfloor"><svg viewBox="0 0 300 300">${svgFor()}</svg>${kind === "portal" ? '<i class="rip"></i><i class="rip"></i><i class="rip"></i>' : ""}</div>
    <div class="sparks"></div><div class="flash"></div>`)}</div>`;
  const wrap = stage.querySelector<HTMLElement>(".mwrap")!;
  const f = makeFig(wrap, () => launching?.());
  const set = (pct: number, busy: boolean, text: string) => {
    wrap.style.setProperty("--p", String(pct / 100));
    wrap.classList.toggle("busy", busy);
    f.busy = busy;
    wrap.querySelector(".plabel")!.textContent = busy ? `${Math.round(pct)}%` : text === "RUN" ? "STOP" : "PLAY";
    wrap.querySelector(".mstatus")!.textContent = busy ? STEPS[Math.min(6, Math.floor(pct / 15))] : text === "RUN" ? "RUNNING · SURVIVAL 1.21.4" : "READY · CLICK YOUR PLAYER TO PLAY";
    const fill = wrap.querySelector(".r-fill");
    if (fill) fill.setAttribute("stroke-dasharray", `${pct} 100`);
    const head = wrap.querySelector(".r-head");
    if (head) { head.setAttribute("transform", `rotate(${pct * 3.6} 150 150)`); (head as SVGElement).style.opacity = busy && pct > 0 ? "1" : "0"; }
    wrap.querySelectorAll(".tick").forEach((t, i) => t.classList.toggle("lit", busy && i / 48 < pct / 100));
  };
  set(0, false, "");
  let timer = 0;
  launching = () => {
    if (wrap.classList.contains("busy")) return;
    const start = performance.now();
    const step = () => {
      if (!wrap.isConnected) return;
      const pct = Math.min(100, ((performance.now() - start) / 7000) * 100);
      set(pct, true, "");
      sparks(wrap, kind, pct);
      if (pct < 100) timer = requestAnimationFrame(step);
      else {
        wrap.classList.add("flashing");
        setTimeout(() => wrap.classList.remove("flashing"), 700);
        set(100, false, "RUN");
        setTimeout(() => wrap.isConnected && set(0, false, ""), 2500);
      }
    };
    cancelAnimationFrame(timer);
    step();
  };
}

function sparks(wrap: HTMLElement, kind: string, pct: number) {
  if (kind === "runes" || Math.random() > (kind === "portal" ? 0.5 : 0.35)) return;
  const box = wrap.querySelector(".sparks")!;
  const s = document.createElement("i");
  const a = kind === "charge" ? ((pct * 3.6 - 90) * Math.PI) / 180 + (Math.random() - 0.5) * 0.4 : Math.random() * Math.PI * 2;
  const r = kind === "charge" ? 1 : Math.sqrt(Math.random()) * 0.6;
  s.style.left = `${200 + Math.cos(a) * 146 * r}px`;
  s.style.top = `${388 + Math.sin(a) * 38 * r}px`;
  s.style.animationDuration = `${1 + Math.random() * 1.2}s`;
  box.appendChild(s);
  setTimeout(() => s.remove(), 2300);
}

// Q3: profile screen
const VERSIONS = ["1.21.4", "1.21.3", "1.21.1", "1.20.6", "1.20.4", "1.20.1", "1.19.4", "1.18.2", "1.17.1", "1.16.5"];
const loaderCards = `
  <div class="lcards">
    <button class="lcard" data-l="Vanilla"><b>Vanilla</b><span>The game exactly as Mojang made it</span></button>
    <button class="lcard on" data-l="Fabric"><b>Fabric</b><span>Add mods from Modrinth</span></button>
  </div>`;
const versionList = `<div class="vlist">${VERSIONS.map((v, i) => `<button class="${i === 0 ? "on" : ""}">${v}${i === 0 ? "<em>newest</em>" : ""}</button>`).join("")}</div>`;
const versionChips = `<div class="vchips">${VERSIONS.slice(0, 6).map((v, i) => `<button class="${i === 0 ? "on" : ""}">${v}</button>`).join("")}<button class="more">All versions…</button></div>`;
const editBar = `<div class="ebar"><button class="btn danger">Delete profile</button><span></span><button class="btn back">Cancel</button><button class="btn primary back">Save</button></div>`;

const home = `
  <div class="mtop"><div class="brand"><svg width="16" height="16" viewBox="0 0 16 16"><circle cx="8" cy="8" r="6.5" fill="none" stroke="#B9B4FF" stroke-width="1.5"/><circle cx="10" cy="7" r="5" fill="#07070A"/></svg>NOX</div><span class="tb-r">⚙ &nbsp; – &nbsp; ✕</span></div>
  <div class="hstage"><div class="hscene">${scene('<div class="mfloor plain"></div>')}</div></div>
  <div class="hname"><div class="pn">Survival</div><div class="sub">1.21.4 · Fabric · 3 mods</div><button class="btn go">✎ Edit profile</button></div>`;

const screens: Opt[] = [
  {
    name: "A · Slide", desc: "The whole screen slides left and the profile page slides in. Your player stands on the left and shows the name as you type.",
    render: (s) => frame(s, "slide", `
      <div class="ed">
        <div class="ed-left">${scene('<div class="mfloor plain"></div>')}<div class="live"><div class="pn" data-live>Survival</div><div class="sub">1.21.4 · Fabric</div></div></div>
        <div class="ed-right">
          <div class="eyebrow">EDIT PROFILE</div>
          <label class="f"><span>Name</span><input class="big" value="Survival" data-name maxlength="32"></label>
          <div class="f"><span>Minecraft version</span>${versionList}</div>
          <div class="f"><span>Loader</span>${loaderCards}</div>
          ${editBar}
        </div>
      </div>`),
  },
  {
    name: "B · Focus", desc: "The main screen sinks back and blurs; a calm centred page appears. The name is the big title you type into.",
    render: (s) => frame(s, "focus", `
      <div class="ed">
        <div class="eyebrow">EDIT PROFILE</div>
        <input class="huge" value="Survival" data-name maxlength="32" aria-label="Name">
        <div class="f c"><span>Minecraft version</span>${versionChips}</div>
        <div class="f c"><span>Loader</span>${loaderCards}</div>
        ${editBar}
      </div>`),
  },
  {
    name: "C · Stage", desc: "Nothing leaves: your player glides left, its name under it becomes a text box, and the settings slide in on the right.",
    render: (s) => frame(s, "stage", `
      <div class="ed">
        <div class="eyebrow">EDIT PROFILE</div>
        <div class="f"><span>Minecraft version</span>${versionList}</div>
        <div class="f"><span>Loader</span>${loaderCards}</div>
        ${editBar}
      </div>`),
  },
];

function frame(stage: HTMLElement, kind: string, editor: string) {
  stage.innerHTML = `<div class="fwrap"><div class="frame f-${kind}">
    <div class="home">${home}${kind === "stage" ? '<input class="nameedit" value="Survival" data-name maxlength="32" aria-label="Name">' : ""}</div>
    <div class="editor">${editor}</div>
  </div></div>`;
  const fr = stage.querySelector<HTMLElement>(".frame")!;
  const fit = () => {
    const w = stage.clientWidth - 8, h = stage.clientHeight - 8;
    const k = Math.min(w / 1200, h / 760, 1);
    fr.style.transform = `scale(${k})`;
    const fw = stage.querySelector<HTMLElement>(".fwrap")!;
    fw.style.width = `${1200 * k}px`;
    fw.style.height = `${760 * k}px`;
  };
  fit();
  window.onresize = fit;
  fr.querySelectorAll<HTMLElement>(".mscene").forEach((sc) => makeFig(sc.parentElement!));
  fr.querySelector(".go")!.addEventListener("click", () => fr.classList.add("editing"));
  fr.querySelectorAll(".back").forEach((b) => b.addEventListener("click", () => fr.classList.remove("editing")));
  fr.querySelectorAll<HTMLInputElement>("[data-name]").forEach((inp) =>
    inp.addEventListener("input", () => fr.querySelectorAll(".pn, [data-live]").forEach((n) => (n.textContent = inp.value || "Untitled"))),
  );
  fr.querySelectorAll(".lcards, .vlist, .vchips").forEach((g) =>
    g.addEventListener("click", (e) => {
      const b = (e.target as HTMLElement).closest("button");
      if (!b || b.classList.contains("more")) return;
      g.querySelectorAll("button").forEach((x) => x.classList.toggle("on", x === b));
    }),
  );
}

const TABS = [shading, ringOpts, screens];

function render() {
  document.querySelectorAll<HTMLElement>("#tabs button").forEach((b) => b.classList.toggle("on", Number(b.dataset.tab) === tab));
  const opts = TABS[tab];
  $("opts").innerHTML = opts.map((o, i) => `<button data-i="${i}" class="${i === pick[tab] ? "on" : ""}">${o.name}</button>`).join("");
  $("desc").textContent = opts[pick[tab]].desc;
  const stage = $("stage");
  if (tab === 0) {
    if (!stage.querySelector(".q1")) {
      stage.innerHTML = `<div class="mwrap q1">${scene('<div class="mfloor plain"></div>')}</div>`;
      makeFig(stage.querySelector(".mwrap")!, () => {
        const st = stage.querySelector(".mstatus")!;
        st.textContent = "CLICK = PLAY · DRAG = TURN";
        setTimeout(() => (st.textContent = "READY · CLICK YOUR PLAYER TO PLAY"), 1500);
      });
    }
    stage.querySelector(".q1")!.className = `mwrap q1 light-${["baked", "lit", "drama"][pick[0]]}`;
  }
  opts[pick[tab]].render(stage);
  document.body.dataset.light = light;
}

$("tabs").addEventListener("click", (e) => {
  const b = (e.target as HTMLElement).closest<HTMLElement>("button");
  if (!b) return;
  tab = Number(b.dataset.tab);
  $("stage").innerHTML = "";
  if (tab === 1 || tab === 2) light = (["baked", "lit", "drama"] as Light[])[pick[0]];
  render();
});
$("opts").addEventListener("click", (e) => {
  const b = (e.target as HTMLElement).closest<HTMLElement>("button");
  if (!b) return;
  pick[tab] = Number(b.dataset.i);
  render();
});
render();
