import { api, type AccountView, type InstalledMod, type ModHit, type Profile } from "./api";
import { buildFigure, defaultSkin, skinHeight } from "./figure";
import { turntable } from "./turntable";
import { dust } from "./ambient";
import { family, label, perUpdate, tileArt } from "./tileart";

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

const BLANK: Profile = { id: "", name: "", version: "", loader: "Fabric", performance: true };
const current = (): Profile => profiles.find((p) => p.id === selected) ?? profiles[0] ?? BLANK;
const activeMods = () => installed.filter((m) => !m.disabled).length;
const meta = (p: Profile) =>
  p.version + (p.id === current().id ? ` · ${activeMods()} mod${activeMods() === 1 ? "" : "s"}` : "");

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
  $("mods-sub").textContent = `${cur.name} · ${cur.version} · from Modrinth`;
}

const fmtDownloads = (n: number) =>
  n >= 1e6 ? `${(n / 1e6).toFixed(n >= 1e7 ? 0 : 1)}M downloads` : n >= 1e3 ? `${Math.round(n / 1e3)}K downloads` : `${n} downloads`;

/** A mod's tile: its icon blurred as the background, the icon, text and a +/✓ button. */
function modTile(id: string, title: string, icon: string | null | undefined, lines: string, button: string) {
  const hue = [...id].reduce((a, ch) => a * 31 + ch.charCodeAt(0), 7) % 360;
  const img = icon ? `src="${esc(icon)}" alt="" loading="lazy" referrerpolicy="no-referrer"` : "";
  return `<div class="mtile" style="--hue:${hue}">
    ${icon ? `<img class="mbg" ${img}>` : ""}
    ${icon ? `<img class="micon" ${img}>` : `<span class="micon">${esc(title.slice(0, 1))}</span>`}
    <div class="mt"><b>${esc(title)}</b>${lines}</div>
    ${button}
  </div>`;
}

function modButton(id: string, title: string, locked = false) {
  const m = installed.find((x) => x.projectId === id);
  if (modBusy.has(id)) return `<button class="madd busy" disabled aria-label="${m ? "Removing" : "Adding"} ${esc(title)}">…</button>`;
  if (!m) return `<button class="madd" data-add="${esc(id)}" aria-label="Add ${esc(title)}" title="Add">+</button>`;
  if (locked) return `<button class="madd on" disabled aria-label="${esc(title)} is needed by another mod" title="Needed by another mod">✓</button>`;
  return `<button class="madd on" data-remove="${esc(id)}" aria-label="Remove ${esc(title)}" title="Remove"><i class="ok">✓</i><i class="x">✕</i></button>`;
}

function renderMods() {
  const q = query.trim();
  const neededBy = (id: string) =>
    installed.filter((m) => m.deps.includes(id)).map((m) => m.title).join(", ");
  const own = q ? [] : installed;
  const parts: string[] = [];
  if (modError) parts.push(`<div class="mod-error" role="alert">${esc(modError)}</div>`);
  if (own.length) {
    parts.push(`<div class="mhd">YOUR MODS · ${own.length}</div><div class="mtiles">`);
    for (const m of own) {
      const needer = m.auto ? neededBy(m.projectId) : "";
      const line = m.disabled
        ? `<span class="warn">Switched off · no version for ${esc(current().version)} yet</span>`
        : `<span>${m.auto ? `Needed by ${esc(needer || "another mod")}` : `Version ${esc(m.version)}`}</span>`;
      parts.push(modTile(m.projectId, m.title, m.icon, line, modButton(m.projectId, m.title, m.auto && !!needer)));
    }
    parts.push(`</div>`);
  }
  const shown = hits.filter((h) => q || !installed.some((m) => m.projectId === h.projectId));
  parts.push(`<div class="mhd">${q ? "RESULTS" : "POPULAR ON MODRINTH"}</div>`);
  if (searching && !shown.length) parts.push(`<div class="empty">Searching…</div>`);
  else if (!shown.length) parts.push(`<div class="empty">${q ? `No Fabric mods for this version match “${esc(q)}”` : "Nothing to show"}</div>`);
  else
    parts.push(
      `<div class="mtiles">${shown
        .map((h) => modTile(h.projectId, h.title, h.icon, `<span>${esc(h.description)}</span><em>${fmtDownloads(h.downloads)}</em>`, modButton(h.projectId, h.title)))
        .join("")}</div>`,
    );
  $("mod-list").innerHTML = parts.join("");
}

const modsOpen = () => document.body.classList.contains("modding");
function setModsOpen(open: boolean) {
  document.body.classList.toggle("modding", open);
  $("mods").inert = !open;
}

async function loadInstalled() {
  const cur = current();
  installed = cur.id ? await api.installedMods(cur.id).catch(() => []) : [];
  renderProfile();
  renderMods();
}

function search(delay = 300) {
  window.clearTimeout(searchTimer);
  const cur = current();
  if (!cur.id || !modsOpen()) return;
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
  // The ring under the player fills as the game loads.
  document.documentElement.style.setProperty("--deg", `${phase === "busy" ? Math.round(pct * 3.6) : 0}deg`);
  document.body.classList.toggle("busy", phase === "busy");
  turn.setBusy(phase === "busy");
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

/** True while profiles can't be changed; tells the player why in the status line. */
let busyTimer = 0;
function isBusy(): boolean {
  if (phase === "idle" && !updatingMods) return false;
  $("status").textContent =
    phase === "running" ? "CLOSE MINECRAFT TO CHANGE PROFILES" : phase === "busy" ? "WAIT UNTIL MINECRAFT HAS STARTED" : "WAIT UNTIL THE MODS ARE UPDATED";
  clearTimeout(busyTimer);
  busyTimer = window.setTimeout(renderPlay, 4000);
  return true;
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

/** Signed out, the player wears TatsuroTaira's skin (or Nox's drawn one when offline the first time). */
let fallbackSkin: Promise<{ skin: string; slim: boolean }> | null = null;
const signedOutSkin = () =>
  (fallbackSkin ??= api.defaultSkin().then((s) => s ?? { skin: defaultSkin(), slim: false }));

/** Puts the account's skin (or the signed-out one) on the figure and avatars. */
let skinSeq = 0;
async function applySkin() {
  const seq = ++skinSeq;
  const { skin: url, slim } = account?.skin ? { skin: account.skin, slim: account.slim } : await signedOutSkin();
  const legacy = (await skinHeight(url)) === 32;
  if (seq !== skinSeq) return; // a newer account change got here first
  document.documentElement.style.setProperty("--skin", `url("${url}")`);
  $("rig").innerHTML = buildFigure(slim, legacy);
  turn.refresh();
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
  if (isBusy()) return;
  (document.activeElement as HTMLElement | null)?.blur();
  editing = p ? { ...p } : { ...BLANK, version: versions[0] ?? "" };
  const isNew = !p;
  $("editor-title").textContent = isNew ? "NEW PROFILE" : "EDIT PROFILE";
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
  // One tile per update (its newest release), plus the profile's own version if it's an older patch.
  let list = perUpdate(versions, editing.version);
  if (editing.version && !list.includes(editing.version)) list = [editing.version, ...list];
  $("ed-version").innerHTML = list
    .map(
      (v) => `<button type="button" class="vtile" role="radio" data-version="${esc(v)}" style="background-image:${tileBg(v)}">
        <b>${esc(v)}</b><span>${esc(label(v, v === versions[0]))}</span></button>`,
    )
    .join("");
  setVersion(editing.version);
  setPerformance(editing.performance);
  loadTileImages();
  setModsOpen(false);
  $("editor-form").inert = false;
  name.inert = false;
  document.body.classList.add("editing");
  $("ed-version").scrollTop = 0;
  $<HTMLElement>(`[data-version="${CSS.escape(editing.version)}"]`)?.scrollIntoView({ block: "nearest" });
  name.focus();
  if (!isNew) name.select();
}

// Each tile shows Mojang's official picture for that release (or for its update),
// loaded from Mojang's server. Until it arrives, or when offline, a pixel scene shows.
let versionImages: Promise<Record<string, string>> | null = null;
const SHADE = "linear-gradient(to top, rgba(7,7,10,.88), rgba(7,7,10,.05) 75%)";
function tileBg(v: string, images: Record<string, string> = {}) {
  const official = images[v] ?? images[family(v)];
  const safe = official && /^https:\/\/launchercontent\.mojang\.com\/[\w./-]+$/.test(official) ? official : "";
  return `${SHADE},${safe ? `url("${safe}"),` : ""}url(${tileArt(v)})`;
}
function loadTileImages() {
  versionImages ??= api.versionImages();
  versionImages.then((images) => {
    if (!Object.keys(images).length) versionImages = null; // offline: try again next time
    document.querySelectorAll<HTMLElement>("#ed-version [data-version]").forEach((b) => {
      const v = b.dataset.version!;
      b.style.backgroundImage = tileBg(v, images);
      b.classList.toggle("official", !!(images[v] ?? images[family(v)]));
    });
  });
}

function setPerformance(on: boolean) {
  if (editing) editing.performance = on;
  $("ed-perf").setAttribute("aria-pressed", String(on));
  $("ed-perf").textContent = on ? "On" : "Off";
}

/** Lists which speed mods the chosen version gets. */
let perfSeq = 0;
function loadPerfInfo(v: string) {
  const seq = ++perfSeq;
  const show = (text: string) => seq === perfSeq && ($("ed-perf-list").textContent = text);
  show("Speed mods picked for this version");
  // Wait a moment, so clicking through the tiles doesn't ask Modrinth for each one.
  setTimeout(() => {
    if (seq !== perfSeq || !v) return;
    api.perfInfo(v).then(
      (names) =>
        show(!names.length ? `No speed mods exist for ${v}` : names.includes("Sodium") ? `${names.length} speed mods: ${names.join(", ")}` : `Only ${names.join(", ")} for ${v}, so expect little gain`),
      () => show("Couldn't reach Modrinth to list the speed mods"),
    );
  }, 350);
}

function setVersion(v: string) {
  if (editing) editing.version = v;
  loadPerfInfo(v);
  document.querySelectorAll<HTMLElement>("[data-version]").forEach((b) => b.setAttribute("aria-checked", String(b.dataset.version === v)));
}

function closeEditor() {
  editing = null;
  document.body.classList.remove("editing");
  $("editor-form").inert = true;
  $("ed-name").inert = true;
}

async function saveEditor(e: Event) {
  e.preventDefault();
  if (!editing) return;
  editing.name = $<HTMLInputElement>("ed-name").value.trim();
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
    if (before && before.version !== current().version && installed.length) await updateMods();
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
  if (editing || modsOpen()) return;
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
  let startedAt = 0;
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
          note = failed ? `Minecraft closed with an error (code ${code}). ${
            cur.performance && startedAt && Date.now() - startedAt < 90_000 ? "If it keeps happening, turn off Performance in the profile's settings. " : ""
          }Details: nox-launch.log in the profile folder.` : "";
          stopping = false;
          renderPlay();
          if (saved.closeOnLaunch) windowAction("show");
        },
      },
    );
    startedAt = Date.now();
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
  if (id === selected || isBusy()) return;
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

const turn = turntable($("rig"));
dust($<HTMLCanvasElement>("dust"));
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
$("ed-perf").addEventListener("click", () => editing && setPerformance(!editing.performance));
$("ed-version").addEventListener("click", (e) => {
  const b = (e.target as HTMLElement).closest<HTMLElement>("[data-version]");
  if (b) setVersion(b.dataset.version!);
});
$("open-folder").addEventListener("click", () => {
  (document.activeElement as HTMLElement | null)?.blur();
  if (current().id) api.openProfileFolder(current().id);
});
$("open-mods").addEventListener("click", () => {
  if (phase !== "idle" || editing) return;
  setModsOpen(true);
  (document.activeElement as HTMLElement | null)?.blur();
  $("mod-search").focus();
  search(0);
});
$("close-mods").addEventListener("click", () => {
  setModsOpen(false);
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
  else if (modsOpen()) $("close-mods").click();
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
