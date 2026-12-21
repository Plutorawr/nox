import { api, type AccountView } from "./api";
import { MODS, PROFILES, type Profile } from "./data";
import { buildFigure, defaultSkin, skinHeight } from "./figure";

// ---- state ----------------------------------------------------------------
// Profiles and mods are still placeholders (phases 5–6). Fabric profiles start plain
// Minecraft until phase 6 adds Fabric.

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

let account: AccountView | null = null;
let loginConfigured = true;
let loginOpen = false;
let phase: Phase = "idle";
let pct = 0;
let note = ""; // progress step, or the last launch error
let failed = false;
let stopping = false;
let devBuild = false; // development builds may play offline as a test player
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

const offlineTest = () => !account && devBuild;
const canPlay = () => !!account || devBuild;

function renderPlay() {
  const cur = current();
  const label = !canPlay() ? "SIGN IN" : phase === "busy" ? `${pct}%` : phase === "running" ? "STOP" : offlineTest() ? "TEST" : "PLAY";
  $("play-label").textContent = label;
  $("pill-icon").style.display = canPlay() && phase === "idle" ? "" : "none";
  $("fig").setAttribute("aria-label", !canPlay() ? "Sign in to play" : phase === "idle" ? `Play ${cur.name}` : label);
  document.documentElement.style.setProperty("--deg", `${Math.round(pct * 3.6)}deg`);
  document.body.classList.toggle("busy", phase === "busy");
  const s = $("status");
  s.classList.toggle("error", failed && phase === "idle");
  s.textContent = phase === "busy"
    ? note.toUpperCase()
    : phase === "running"
      ? `RUNNING · ${cur.name.toUpperCase()} ${cur.version}`
      : failed
        ? note
        : !canPlay()
          ? "SIGN IN WITH MICROSOFT TO PLAY"
          : offlineTest()
            ? "DEV BUILD · OFFLINE TEST PLAYER · NOT IN RELEASES"
            : "READY · CLICK YOUR PLAYER TO PLAY";
}

function renderSettings() {
  const t = $("close-toggle");
  t.textContent = saved.closeOnLaunch ? "On" : "Off";
  t.setAttribute("aria-pressed", String(saved.closeOnLaunch));
}

function renderAccount() {
  $("account-name").textContent = account ? account.name : "Sign in";
  $("account-name-2").textContent = account?.name ?? "";
  $("account-in").hidden = !account;
  $("account-out").hidden = !!account;
  const btn = $<HTMLButtonElement>("sign-in");
  btn.disabled = !loginConfigured;
  $("sign-in-note").textContent = loginConfigured
    ? "Use your Microsoft account. Nox never sees your password."
    : "Microsoft sign-in isn't set up yet: Nox still needs its client ID (see MICROSOFT-SETUP.md).";
}

/** Puts the account's skin (or Nox's default one) on the figure and avatars. */
async function applySkin() {
  const url = account?.skin ?? defaultSkin();
  const legacy = (await skinHeight(url)) === 32;
  document.documentElement.style.setProperty("--skin", `url("${url}")`);
  $("rig").innerHTML = buildFigure(account?.slim ?? false, legacy);
  for (const id of ["avatar-small", "avatar-big"]) $(id).classList.toggle("legacy", legacy);
}

async function setAccount(a: AccountView | null) {
  account = a;
  renderAccount();
  renderPlay();
  await applySkin();
}

// ---- sign-in --------------------------------------------------------------

function loginStatus(text: string, error = false) {
  const s = $("login-status");
  s.textContent = text;
  s.classList.toggle("error", error);
  $("login-retry").hidden = !error;
}

async function openLogin() {
  if (!loginConfigured) return;
  loginOpen = true;
  (document.activeElement as HTMLElement | null)?.blur();
  $("login").hidden = false;
  $("login-code-view").hidden = false;
  $("login-code").textContent = "· · · ·";
  loginStatus("Getting a sign-in code…");
  try {
    const code = await api.loginStart({
      step: (t) => {
        $("login-code-view").hidden = true;
        loginStatus(`${t}…`);
      },
      done: async (a) => {
        closeLogin(false);
        await setAccount(a);
      },
      failed: (msg) => {
        $("login-code-view").hidden = true;
        loginStatus(msg, true);
      },
    });
    if (!loginOpen) return;
    $("login-code").textContent = code.userCode;
    $("open-link").dataset.url = code.verificationUri;
    loginStatus("Waiting for you to enter the code…");
    $("open-link").focus();
  } catch (e) {
    loginStatus(String(e), true);
  }
}

function closeLogin(cancel = true) {
  loginOpen = false;
  $("login").hidden = true;
  if (cancel) api.loginCancel();
}

// ---- actions --------------------------------------------------------------

async function play() {
  if (!canPlay()) {
    openLogin();
    return;
  }
  if (phase === "busy") return;
  if (phase === "running") {
    stopping = true;
    await api.stopGame();
    return;
  }
  const cur = current();
  phase = "busy";
  pct = 0;
  failed = false;
  note = "Getting ready";
  renderPlay();
  try {
    await api.launch(
      { profileId: cur.id, version: cur.version, offline: offlineTest() },
      {
        progress: (p, text) => {
          if (phase !== "busy") return;
          pct = Math.max(pct, p);
          note = text;
          renderPlay();
        },
        exited: (code) => {
          phase = "idle";
          pct = 0;
          failed = code !== 0 && code !== null && !stopping;
          note = failed ? `Minecraft closed with an error (code ${code}). Details: nox-launch.log in the profile folder.` : "";
          stopping = false;
          renderPlay();
          if (saved.closeOnLaunch) windowAction("show");
        },
      },
    );
    phase = "running";
    pct = 100;
    renderPlay();
    if (saved.closeOnLaunch) windowAction("hide");
  } catch (e) {
    phase = "idle";
    pct = 0;
    failed = true;
    note = String(e);
    renderPlay();
  }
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

async function windowAction(action: "minimize" | "close" | "hide" | "show") {
  if (!("__TAURI_INTERNALS__" in window)) return;
  const { getCurrentWindow } = await import("@tauri-apps/api/window");
  const win = getCurrentWindow();
  if (action === "minimize") await win.minimize();
  else if (action === "hide") await win.hide();
  else if (action === "show") {
    await win.show();
    await win.unminimize();
    await win.setFocus();
  } else await win.close();
}

// Shrink the scene to fit small windows.
function fitScene() {
  const stage = document.querySelector<HTMLElement>(".stage")!;
  const s = Math.min(1, stage.clientHeight / 540, stage.clientWidth / 420);
  $("scene").style.setProperty("--s", String(Math.max(0.5, s)));
}

// ---- wire up --------------------------------------------------------------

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
$("sign-in").addEventListener("click", openLogin);
$("sign-out").addEventListener("click", async () => {
  (document.activeElement as HTMLElement | null)?.blur();
  await api.logout();
  await setAccount(null);
});
$("copy-code").addEventListener("click", async () => {
  try {
    await navigator.clipboard.writeText($("login-code").textContent ?? "");
    $("copy-code").textContent = "Copied";
    setTimeout(() => ($("copy-code").textContent = "Copy code"), 1500);
  } catch {
    /* clipboard blocked: the code can still be selected and copied by hand */
  }
});
$("open-link").addEventListener("click", () => {
  const url = $("open-link").dataset.url;
  if (url?.startsWith("https://")) api.openUrl(url);
});
$("login-cancel").addEventListener("click", () => closeLogin());
$("login-retry").addEventListener("click", () => {
  api.loginCancel();
  openLogin();
});
$("win-min").addEventListener("click", () => windowAction("minimize"));
$("win-close").addEventListener("click", () => windowAction("close"));
document.addEventListener("keydown", (e) => {
  if (e.key !== "Escape") return;
  if (loginOpen) closeLogin();
  else if (!$("mods").hidden) $("close-mods").click();
});
window.addEventListener("resize", fitScene);

async function start() {
  renderSettings();
  renderProfile();
  renderMods();
  fitScene();
  loginConfigured = await api.loginConfigured();
  devBuild = await api.devBuild();
  api.memoryPlan().then((m) => ($("memory").textContent = `Auto · ${m.gameGb} GB`));
  await setAccount(await api.account());
  // Quietly re-check the account online (name or skin may have changed).
  if (account) {
    api.refreshAccount().then((a) => { if (a) setAccount(a); }).catch(() => {});
  }
}
start();
