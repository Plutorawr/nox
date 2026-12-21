import { api, type AccountView, type InstalledMod, type Loader, type ModHit, type Profile } from "./api";
import { buildFigure, defaultSkin, skinHeight } from "./figure";

// ---- state ----------------------------------------------------------------

type Phase = "idle" | "busy" | "running";

interface Saved {
  closeOnLaunch: boolean;
}

const SAVE_KEY = "nox.ui.v1";
const DEFAULTS: Saved = {
  closeOnLaunch: true,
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
let profiles: Profile[] = [];
let selected = "";
let versions: string[] = [];
let editing: Profile | null = null; // profile in the editor (id "" = new)
let loginConfigured = true;
let loginOpen = false;
let phase: Phase = "idle";
let pct = 0;
let note = ""; // progress step, or the last launch error
let failed = false;
let notice = ""; // a short message for the status line, e.g. after updating mods
let updatingMods = false;
let stopping = false;
let devBuild = false; // development builds may play offline as a test player
let query = "";
let installed: InstalledMod[] = []; // mods of the current profile
let hits: ModHit[] = [];
let searching = false;
let modError = "";
const modBusy = new Set<string>();
let searchSeq = 0;
let searchTimer: number | undefined;

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;
const esc = (s: string) => s.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

const BLANK: Profile = { id: "", name: "", version: "", loader: "Vanilla" };
const current = (): Profile => profiles.find((p) => p.id === selected) ?? profiles[0] ?? BLANK;
const activeMods = () => installed.filter((m) => !m.disabled).length;
const meta = (p: Profile) =>
  `${p.version} · ${p.loader}` + (p.loader === "Fabric" && p.id === current().id ? ` · ${activeMods()} mod${activeMods() === 1 ? "" : "s"}` : "");

// ---- rendering ------------------------------------------------------------

function renderProfile() {
  const cur = current();
  $("cur-name").textContent = cur.name;
  $("cur-meta").textContent = meta(cur);
  $("profile-list").innerHTML = profiles.map(
    (p) => `<div class="prow">
      <button class="row" data-profile="${esc(p.id)}">
        <span><span class="name">${esc(p.name)}</span><span class="sub">${esc(meta(p))}</span></span>
        ${p.id === cur.id ? '<svg class="check" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" aria-hidden="true"><path d="m5 12 5 5 9-10"/></svg>' : ""}
      </button>
      <button class="ib icon edit" data-edit="${esc(p.id)}" aria-label="Edit ${esc(p.name)}"><svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 20h4L19 9l-4-4L4 16z"/><path d="m13.5 6.5 4 4"/></svg></button>
    </div>`,
  ).join("");
  $("open-mods").hidden = cur.loader !== "Fabric";
  if (cur.loader !== "Fabric") $("mods").hidden = true;
  $("mods-sub").textContent = `${cur.name} · ${cur.version} · from Modrinth`;
}

const ICON_BLANK = `<span class="mod-icon"></span>`;
const fmtDownloads = (n: number) =>
  n >= 1e6 ? `${(n / 1e6).toFixed(n >= 1e7 ? 0 : 1)}M downloads` : n >= 1e3 ? `${Math.round(n / 1e3)}K downloads` : `${n} downloads`;

function modButton(id: string) {
  const busy = modBusy.has(id);
  const m = installed.find((x) => x.projectId === id);
  if (busy) return `<button disabled class="on">${m ? "Removing…" : "Adding…"}</button>`;
  return m
    ? `<button data-remove="${esc(id)}" class="on" aria-label="Remove ${esc(m.title)}">Remove</button>`
    : `<button data-add="${esc(id)}">Add</button>`;
}

function renderMods() {
  const q = query.trim();
  const neededBy = (id: string) =>
    installed.filter((m) => m.deps.includes(id)).map((m) => m.title).join(", ");
  const own = q ? [] : installed;
  const parts: string[] = [];
  if (modError) parts.push(`<div class="mod-error" role="alert">${esc(modError)}</div>`);
  if (own.length) {
    parts.push(`<div class="mod-head">Installed · ${own.length}</div>`);
    parts.push(
      ...own.map(
        (m) => `<div class="mod">${ICON_BLANK}
        <div class="mod-text"><div class="name">${esc(m.title)}</div>${
          m.disabled
            ? `<div class="sub warn">Switched off · no version for ${esc(current().version)} yet</div>`
            : `<div class="sub">${m.auto ? `Needed by ${esc(neededBy(m.projectId) || "another mod")}` : `Version ${esc(m.version)}`}</div>`
        }</div>
        ${m.auto && neededBy(m.projectId) ? "" : modButton(m.projectId)}
      </div>`,
      ),
    );
  }
  const shown = hits.filter((h) => q || !installed.some((m) => m.projectId === h.projectId));
  parts.push(`<div class="mod-head">${q ? "Results" : "Popular on Modrinth"}</div>`);
  if (searching && !shown.length) parts.push(`<div class="empty">Searching…</div>`);
  else if (!shown.length) parts.push(`<div class="empty">${q ? `No Fabric mods for this version match “${esc(q)}”` : "Nothing to show"}</div>`);
  parts.push(
    ...shown.map(
      (h) => `<div class="mod">${h.icon ? `<img class="mod-icon" src="${esc(h.icon)}" alt="" loading="lazy" referrerpolicy="no-referrer">` : ICON_BLANK}
      <div class="mod-text"><div class="name">${esc(h.title)}</div><div class="sub">${esc(h.description)}</div><div class="sub dim">${fmtDownloads(h.downloads)}</div></div>
      ${modButton(h.projectId)}
    </div>`,
    ),
  );
  $("mod-list").innerHTML = parts.join("");
}

async function loadInstalled() {
  const cur = current();
  installed = cur.id && cur.loader === "Fabric" ? await api.installedMods(cur.id).catch(() => []) : [];
  renderProfile();
  renderMods();
}

function search(delay = 300) {
  window.clearTimeout(searchTimer);
  const cur = current();
  if (cur.loader !== "Fabric" || $("mods").hidden) return;
  const seq = ++searchSeq;
  searching = true;
  renderMods();
  searchTimer = window.setTimeout(async () => {
    try {
      const r = await api.searchMods(cur.id, query);
      if (seq !== searchSeq) return;
      hits = r;
      modError = "";
    } catch (e) {
      if (seq !== searchSeq) return;
      hits = [];
      modError = String(e);
    }
    searching = false;
    renderMods();
  }, delay);
}

async function modAction(id: string, add: boolean) {
  const cur = current();
  if (modBusy.has(id)) return;
  modBusy.add(id);
  modError = "";
  renderMods();
  try {
    installed = add ? await api.installMod(cur.id, id) : await api.removeMod(cur.id, id);
  } catch (e) {
    modError = String(e);
  }
  modBusy.delete(id);
  if (current().id === cur.id) {
    renderProfile();
    renderMods();
  }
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
      : updatingMods
        ? `UPDATING MODS FOR ${cur.version}…`
      : failed || notice
        ? failed ? note : notice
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

// ---- profile editor -------------------------------------------------------

function setLoader(l: Loader) {
  if (editing) editing.loader = l;
  document.querySelectorAll<HTMLElement>("[data-loader]").forEach((b) => b.setAttribute("aria-checked", String(b.dataset.loader === l)));
}

function confirmMode(on: boolean) {
  $("editor-fields").hidden = on;
  $("ed-actions").hidden = on;
  $("ed-confirm").hidden = !on;
  $("ed-confirm-actions").hidden = !on;
  if (on) {
    $("ed-confirm").innerHTML = `Delete <b>${esc(editing?.name ?? "")}</b>? Its folder, including worlds and settings, goes to the Recycle Bin, so you can still get it back from there.`;
    $("ed-keep").focus();
  }
}

async function openEditor(p: Profile | null) {
  if (phase !== "idle" || updatingMods) return;
  (document.activeElement as HTMLElement | null)?.blur();
  editing = p ? { ...p } : { ...BLANK, version: versions[0] ?? "" };
  const isNew = !p;
  $("editor-title").textContent = isNew ? "New profile" : "Edit profile";
  $("ed-save").textContent = isNew ? "Create" : "Save";
  $("ed-delete").hidden = isNew || profiles.length <= 1;
  $("ed-error").textContent = "";
  confirmMode(false);
  const name = $<HTMLInputElement>("ed-name");
  name.value = editing.name;
  if (!versions.length) {
    try {
      versions = await api.versions();
    } catch (e) {
      $("ed-error").textContent = `Couldn't load the version list: ${e}`;
    }
    if (!editing.version) editing.version = versions[0] ?? "";
  }
  const list = versions.includes(editing.version) || !editing.version ? versions : [editing.version, ...versions];
  $("ed-version").innerHTML = list.map((v) => `<option value="${esc(v)}">${esc(v)}</option>`).join("");
  $<HTMLSelectElement>("ed-version").value = editing.version;
  setLoader(editing.loader);
  $("editor").hidden = false;
  name.focus();
}

function closeEditor() {
  editing = null;
  $("editor").hidden = true;
}

async function saveEditor(e: Event) {
  e.preventDefault();
  if (!editing) return;
  editing.name = $<HTMLInputElement>("ed-name").value.trim();
  editing.version = $<HTMLSelectElement>("ed-version").value;
  if (!editing.name) {
    $("ed-error").textContent = "Give the profile a name.";
    $("ed-name").focus();
    return;
  }
  const before = profiles.find((p) => p.id === editing!.id);
  try {
    const all = await api.saveProfile(editing);
    profiles = all.profiles;
    selected = all.selected;
    closeEditor();
    renderPlay();
    await loadInstalled();
    if (before && current().loader === "Fabric" && before.version !== current().version && installed.length) await updateMods();
    search(0);
  } catch (err) {
    $("ed-error").textContent = String(err);
  }
}

/** The profile's Minecraft version changed: get its mods again for the new version. */
async function updateMods() {
  const cur = current();
  updatingMods = true;
  failed = false;
  note = notice = "";
  renderPlay();
  try {
    const r = await api.updateMods(cur.id);
    if (current().id === cur.id) installed = r.mods;
    notice = r.missing.length
      ? `Mods updated for ${cur.version}. Switched off for now (no version yet): ${r.missing.join(", ")}`
      : `Mods updated for ${cur.version}`;
  } catch (e) {
    failed = true;
    note = String(e);
  }
  updatingMods = false;
  renderProfile();
  renderMods();
  renderPlay();
}

async function deleteEditing() {
  if (!editing?.id) return;
  const id = editing.id;
  try {
    const all = await api.deleteProfile(id);
    profiles = all.profiles;
    selected = all.selected;
    closeEditor();
    renderPlay();
    await loadInstalled();
  } catch (err) {
    confirmMode(false);
    $("ed-error").textContent = String(err);
  }
}

// ---- actions --------------------------------------------------------------

async function play() {
  if (!canPlay()) {
    openLogin();
    return;
  }
  if (phase === "busy" || updatingMods) return;
  notice = "";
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
      { profileId: cur.id, offline: offlineTest() },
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
  if (phase !== "idle" || updatingMods) return;
  selected = id;
  failed = false;
  notice = "";
  api.selectProfile(id);
  installed = [];
  hits = [];
  renderProfile();
  renderPlay();
  loadInstalled();
  search(0);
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
  const t = e.target as HTMLElement;
  const edit = t.closest<HTMLElement>("[data-edit]");
  if (edit) {
    openEditor(profiles.find((p) => p.id === edit.dataset.edit) ?? null);
    return;
  }
  const b = t.closest<HTMLElement>("[data-profile]");
  if (b) pickProfile(b.dataset.profile!);
});
$("new-profile").addEventListener("click", () => openEditor(null));
$("editor-form").addEventListener("submit", saveEditor);
$("ed-cancel").addEventListener("click", closeEditor);
$("ed-delete").addEventListener("click", () => confirmMode(true));
$("ed-keep").addEventListener("click", () => confirmMode(false));
$("ed-really-delete").addEventListener("click", deleteEditing);
document.querySelectorAll<HTMLElement>("[data-loader]").forEach((b) =>
  b.addEventListener("click", () => setLoader(b.dataset.loader as Loader)),
);
$("editor").addEventListener("mousedown", (e) => {
  if (e.target === $("editor")) closeEditor();
});
$("open-folder").addEventListener("click", () => {
  (document.activeElement as HTMLElement | null)?.blur();
  if (current().id) api.openProfileFolder(current().id);
});
$("open-mods").addEventListener("click", () => {
  $("mods").hidden = false;
  (document.activeElement as HTMLElement | null)?.blur();
  $("mod-search").focus();
  search(0);
});
$("close-mods").addEventListener("click", () => {
  $("mods").hidden = true;
  query = "";
  ($("mod-search") as HTMLInputElement).value = "";
  renderMods();
});
$("mod-search").addEventListener("input", (e) => {
  query = (e.target as HTMLInputElement).value;
  search();
});
$("mod-list").addEventListener("click", (e) => {
  const t = e.target as HTMLElement;
  const add = t.closest<HTMLElement>("[data-add]");
  const remove = t.closest<HTMLElement>("[data-remove]");
  if (add) modAction(add.dataset.add!, true);
  else if (remove) modAction(remove.dataset.remove!, false);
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
  else if (editing) closeEditor();
  else if (!$("mods").hidden) $("close-mods").click();
});
window.addEventListener("resize", fitScene);

async function start() {
  renderSettings();
  try {
    const all = await api.profiles();
    profiles = all.profiles;
    selected = all.selected;
  } catch (e) {
    failed = true;
    note = `Couldn't load profiles: ${e}`;
  }
  renderProfile();
  loadInstalled();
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
