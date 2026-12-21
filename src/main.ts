import { ACCOUNT, MODS, PROFILES, type Profile } from "./data";
import { buildFigure } from "./figure";

// ---- state ----------------------------------------------------------------
// Phase 2: everything here is placeholder data. Launching is simulated.

type Phase = "idle" | "busy" | "running";

interface Saved {
  profileId: string;
  closeOnLaunch: boolean;
  mods: Record<string, string[]>; // profile id → installed mod ids
}

const SAVE_KEY = "nox.ui.v1";
const DEFAULTS: Saved = {
  profileId: "modded",
  closeOnLaunch: true,
  mods: { modded: ["sodium", "lithium", "fabric-api", "modmenu"], builds: ["sodium", "fabric-api"] },
};

function load(): Saved {
  try {
    return { ...DEFAULTS, ...JSON.parse(localStorage.getItem(SAVE_KEY) ?? "{}") };
  } catch {
    return { ...DEFAULTS };
  }
}
const saved = load();
const save = () => localStorage.setItem(SAVE_KEY, JSON.stringify(saved));

let phase: Phase = "idle";
let pct = 0;
let timer: number | undefined;
let query = "";

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;
const esc = (s: string) => s.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

const current = (): Profile => PROFILES.find((p) => p.id === saved.profileId) ?? PROFILES[0];
const installed = (p: Profile) => saved.mods[p.id] ?? [];
const meta = (p: Profile) =>
  `${p.version} · ${p.loader}` + (p.loader === "Fabric" ? ` · ${installed(p).length} mods` : "");

// ---- rendering ------------------------------------------------------------

function renderProfile() {
  const cur = current();
  $("cur-name").textContent = cur.name;
  $("cur-meta").textContent = meta(cur);
  $("profile-list").innerHTML = PROFILES.map(
    (p) => `<button class="row" data-profile="${p.id}">
      <span><span class="name">${esc(p.name)}</span><span class="sub">${esc(meta(p))}</span></span>
      ${p.id === cur.id ? '<svg class="check" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" aria-hidden="true"><path d="m5 12 5 5 9-10"/></svg>' : ""}
    </button>`,
  ).join("");
  $("open-mods").hidden = cur.loader !== "Fabric";
  if (cur.loader !== "Fabric") $("mods").hidden = true;
  $("mods-sub").textContent = `${cur.name} · from Modrinth`;
}

function renderMods() {
  const cur = current();
  const have = new Set(installed(cur));
  const q = query.trim().toLowerCase();
  const list = MODS.filter((m) => !q || `${m.name} ${m.desc}`.toLowerCase().includes(q));
  $("mod-list").innerHTML = list.length
    ? list
        .map(
          (m) => `<div class="mod">
        <div><div class="name">${esc(m.name)}</div><div class="sub">${esc(m.desc)}</div></div>
        <button data-mod="${m.id}" class="${have.has(m.id) ? "on" : ""}">${have.has(m.id) ? "Installed" : "Add"}</button>
      </div>`,
        )
        .join("")
    : `<div class="empty">No mods match “${esc(query)}”</div>`;
}

function renderPlay() {
  const cur = current();
  const label = phase === "busy" ? `${pct}%` : phase === "running" ? "STOP" : "PLAY";
  $("play-label").textContent = label;
  $("pill-icon").style.display = phase === "idle" ? "" : "none";
  $("fig").setAttribute("aria-label", phase === "idle" ? `Play ${cur.name}` : label);
  document.documentElement.style.setProperty("--deg", `${Math.round(pct * 3.6)}deg`);
  document.body.classList.toggle("busy", phase === "busy");
  $("status").textContent =
    phase === "busy"
      ? pct < 25 ? "CHECKING JAVA 21" : pct < 75 ? "DOWNLOADING GAME FILES" : "STARTING MINECRAFT"
      : phase === "running"
        ? `RUNNING · ${cur.name.toUpperCase()} ${cur.version}`
        : "READY · CLICK YOUR PLAYER TO PLAY";
}

function renderSettings() {
  const t = $("close-toggle");
  t.textContent = saved.closeOnLaunch ? "On" : "Off";
  t.setAttribute("aria-pressed", String(saved.closeOnLaunch));
}

function renderAccount() {
  const initial = ACCOUNT.name.charAt(0).toUpperCase();
  $("avatar-small").textContent = initial;
  $("avatar-big").textContent = initial;
  $("account-name").textContent = ACCOUNT.name;
  $("account-name-2").textContent = ACCOUNT.name;
  $("account-detail").textContent = ACCOUNT.detail;
}

// ---- actions --------------------------------------------------------------

function play() {
  if (phase === "busy") return;
  if (phase === "running") {
    phase = "idle";
    pct = 0;
    renderPlay();
    return;
  }
  phase = "busy";
  pct = 0;
  renderPlay();
  timer = window.setInterval(() => {
    pct = Math.min(100, pct + 2);
    if (pct >= 100) {
      window.clearInterval(timer);
      phase = "running";
    }
    renderPlay();
  }, 60);
}

function pickProfile(id: string) {
  if (phase === "busy") return;
  saved.profileId = id;
  save();
  renderProfile();
  renderMods();
  renderPlay();
}

function toggleMod(id: string) {
  const cur = current();
  const list = installed(cur);
  saved.mods[cur.id] = list.includes(id) ? list.filter((m) => m !== id) : [...list, id];
  save();
  renderProfile();
  renderMods();
}

// ---- window controls (only inside the desktop app) -------------------------

const inTauri = "__TAURI_INTERNALS__" in window;

async function windowAction(action: "minimize" | "close") {
  if (!inTauri) return;
  const { getCurrentWindow } = await import("@tauri-apps/api/window");
  const win = getCurrentWindow();
  if (action === "minimize") await win.minimize();
  else await win.close();
}

// Shrink the scene to fit small windows.
function fitScene() {
  const stage = document.querySelector<HTMLElement>(".stage")!;
  const s = Math.min(1, stage.clientHeight / 540, stage.clientWidth / 420);
  $("scene").style.setProperty("--s", String(Math.max(0.5, s)));
}

// ---- wire up --------------------------------------------------------------

$("rig").innerHTML = buildFigure();
$("fig").addEventListener("click", play);
$("pill").addEventListener("click", play);
$("profile-list").addEventListener("click", (e) => {
  const b = (e.target as HTMLElement).closest<HTMLElement>("[data-profile]");
  if (b) pickProfile(b.dataset.profile!);
});
$("open-mods").addEventListener("click", () => {
  $("mods").hidden = false;
  (document.activeElement as HTMLElement | null)?.blur();
  $("mod-search").focus();
});
$("close-mods").addEventListener("click", () => {
  $("mods").hidden = true;
  query = "";
  ($("mod-search") as HTMLInputElement).value = "";
  renderMods();
});
$("mod-search").addEventListener("input", (e) => {
  query = (e.target as HTMLInputElement).value;
  renderMods();
});
$("mod-list").addEventListener("click", (e) => {
  const b = (e.target as HTMLElement).closest<HTMLElement>("[data-mod]");
  if (b) toggleMod(b.dataset.mod!);
});
$("close-toggle").addEventListener("click", () => {
  saved.closeOnLaunch = !saved.closeOnLaunch;
  save();
  renderSettings();
});
$("win-min").addEventListener("click", () => windowAction("minimize"));
$("win-close").addEventListener("click", () => windowAction("close"));
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape" && !$("mods").hidden) $("close-mods").click();
});
window.addEventListener("resize", fitScene);

renderAccount();
renderSettings();
renderProfile();
renderMods();
renderPlay();
fitScene();
