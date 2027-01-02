import { api, type Accounts, type AccountView, type InstalledMod, type Kind, type ModHit, type Profile, type Site } from "./api";
import { buildFigure, defaultSkin, skinHeight } from "./figure";
import { turntable } from "./turntable";
import { dust } from "./ambient";
import { idle } from "./idle";
import { motion } from "./motion";
import { poster } from "./poster";
import { family, label, perUpdate, tileArt } from "./tileart";

// ---- state ----------------------------------------------------------------

type Phase = "idle" | "busy" | "running";

interface Saved {
  closeOnLaunch: boolean;
  animations: boolean;
}

const SAVE_KEY = "nox.ui.v1";
const DEFAULTS: Saved = {
  closeOnLaunch: true,
  animations: true,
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

let account: AccountView | null = null; // the one who plays
let accounts: AccountView[] = [];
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
let site: Site = "modrinth";
let kind: Kind = "mod";
const KINDS = {
  mod: { own: "Your mods", none: "Fabric mods", find: "Search mods" },
  resourcepack: { own: "Your resource packs", none: "resource packs", find: "Search resource packs" },
  shader: { own: "Your shaders", none: "shaders", find: "Search shaders" },
};
let nextHits: number | null = null; // where the next part of the site's list starts
let loadingMore = false;
let curseReady = false; // the player has added a CurseForge key
let askKey = false; // the field for the key is open
let keyText = "";
let keyBusy = false;
const modBusy = new Set<string>();
let searchSeq = 0;
let searchTimer: number | undefined;

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;
const esc = (s: string) => s.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

const BLANK: Profile = { id: "", name: "", version: "", loader: "Fabric", performance: true };
const current = (): Profile => profiles.find((p) => p.id === selected) ?? profiles[0] ?? BLANK;
const activeMods = () => installed.filter((m) => !m.disabled && (m.kind ?? "mod") === "mod").length;
const modCount = (n: number) => (n ? `${n} mod${n === 1 ? "" : "s"}` : "no mods");
/** A text button that rolls up to a lavender copy of itself. */
const roll = (text: string, attrs: string) => `<button class="roll" ${attrs}><span data-t="${esc(text)}">${esc(text)}</span></button>`;

// ---- rendering ------------------------------------------------------------

function renderProfile() {
  const cur = current();
  if (cur.name) word.set(cur.name);
  const short = (n: string) => (n.length > 20 ? `${n.slice(0, 19).trimEnd()}…` : n);
  // Profiles that share a name also show their version, so they can be told apart.
  const title = (p: Profile) => short(p.name) + (profiles.some((o) => o.id !== p.id && o.name === p.name) ? ` ${p.version}` : "");
  $("profile-list").innerHTML = profiles.filter((p) => p.id !== cur.id).map((p) => roll(title(p), `data-profile="${esc(p.id)}" aria-label="${esc(`${p.name}, ${p.version}`)}"`)).join("");
  $("mods-sub").textContent = `${cur.name}, ${cur.version}`;
  renderMeta();
}

/** The line above Edit and Mods: what's going on, or the version and mods. */
function renderMeta() {
  const cur = current();
  $("cur-meta").textContent = !cur.id
    ? ""
    : phase === "busy"
      ? note
      : phase === "running"
        ? `Playing ${cur.version}`
        : updatingMods
          ? `Updating mods for ${cur.version}`
          : `${cur.version}, ${modCount(activeMods())}${offlineTest() ? ", test player" : ""}`;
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

/** CurseForge only answers with a key of one's own. */
function keyBox() {
  return `<form class="keybox" id="key-form">
    <p>CurseForge only works with your own free key. Nox keeps it in Windows Credential Manager.</p>
    <div class="search"><input id="key-text" type="password" placeholder="Paste your key" aria-label="CurseForge key" autocomplete="off" spellcheck="false" value="${esc(keyText)}" ${keyBusy ? "disabled" : ""} /></div>
    <div class="keys">
      <button class="btn primary" type="submit" ${keyBusy ? "disabled" : ""}>${keyBusy ? "Checking…" : "Save"}</button>
      ${curseReady ? '<button class="btn" type="button" data-key="back">Cancel</button><button class="btn danger" type="button" data-key="remove">Remove key</button>' : '<button class="btn" type="button" data-key="get">Get a key</button>'}
    </div>
  </form>`;
}

async function setKey(key: string) {
  if (keyBusy) return;
  keyBusy = true;
  modError = "";
  renderMods();
  try {
    curseReady = await api.setCurseKey(key);
    askKey = false;
    keyText = "";
  } catch (e) {
    modError = String(e);
  }
  keyBusy = false;
  hits = [];
  if (curseReady && !askKey) search(0);
  else renderMods();
}

function setSite(to: Site, what: Kind = "mod") {
  site = to;
  // From CurseForge only mods.
  kind = what;
  askKey = false;
  keyText = "";
  modError = "";
  hits = [];
  for (const b of $("mod-sites").querySelectorAll<HTMLElement>("[data-site]")) b.setAttribute("aria-pressed", String(b.dataset.site === to));
  for (const b of $("mod-kinds").querySelectorAll<HTMLElement>("[data-kind]")) b.setAttribute("aria-pressed", String(b.dataset.kind === what));
  $("mod-kinds").hidden = to !== "modrinth";
  const field = $("mod-search") as HTMLInputElement;
  field.placeholder = KINDS[what].find;
  field.setAttribute("aria-label", KINDS[what].find);
  $("mod-list").scrollTop = 0;
  search(0);
}

/** What's installed is already at the top, except while searching. */
const visibleHits = (list: ModHit[]) => list.filter((h) => query.trim() || !installed.some((m) => m.projectId === h.projectId));
const hitTile = (h: ModHit) =>
  modTile(h.projectId, h.title, h.icon, `<span>${esc(h.description)}</span><em>${fmtDownloads(h.downloads)}</em>`, modButton(h.projectId, h.title));

/** Close to the end of the list, the next part of it is added. */
async function moreHits() {
  const list = $("mod-list"), cur = current();
  if (loadingMore || searching || nextHits === null || !modsOpen() || list.scrollHeight - list.scrollTop - list.clientHeight > 900) return;
  const seq = searchSeq;
  loadingMore = true;
  try {
    const r = await api.searchMods(cur.id, query, site, kind, nextHits);
    if (seq === searchSeq) {
      // The order can shift in between, so some may come twice.
      const fresh = r.hits.filter((h) => !hits.some((o) => o.projectId === h.projectId));
      hits.push(...fresh);
      nextHits = r.next;
      if ($("mod-list").querySelector("#mod-hits")) $("mod-hits").insertAdjacentHTML("beforeend", visibleHits(fresh).map(hitTile).join(""));
      else renderMods();
    }
  } catch {
    // Offline for a moment: scrolling on tries again.
    loadingMore = false;
    return;
  }
  loadingMore = false;
  moreHits();
}

function renderMods() {
  const q = query.trim();
  const neededBy = (id: string) =>
    installed.filter((m) => m.deps.includes(id)).map((m) => m.title).join(", ");
  const own = q ? [] : installed.filter((m) => (m.kind ?? "mod") === kind);
  const parts: string[] = [];
  if (modError) parts.push(`<div class="mod-error" role="alert">${esc(modError)}</div>`);
  if (own.length) {
    parts.push(`<div class="mhd">${KINDS[kind].own}</div><div class="mtiles">`);
    for (const m of own) {
      const needer = m.auto ? neededBy(m.projectId) : "";
      const line = m.disabled
        ? `<span class="warn">Switched off, no version for ${esc(current().version)} yet</span>`
        : `<span>${m.auto ? `Needed by ${esc(needer || "another mod")}` : (m.projectId.startsWith("cf:") ? esc(m.version) : `Version ${esc(m.version)}`)}</span>`;
      parts.push(modTile(m.projectId, m.title, m.icon, line, modButton(m.projectId, m.title, m.auto && !!needer)));
    }
    parts.push(`</div>`);
  }
  const shown = visibleHits(hits);
  const curse = site === "curseforge", asking = curse && (askKey || !curseReady);
  const change = curse && curseReady && !asking ? roll("Change key", 'data-key="change"') : "";
  parts.push(`<div class="mhd"><span>${asking ? "Your CurseForge key" : q ? "Results" : `Popular on ${curse ? "CurseForge" : "Modrinth"}`}</span>${change}</div>`);
  if (asking) {
    parts.push(keyBox());
    $("mod-list").innerHTML = parts.join("");
    return;
  }
  if (searching && !shown.length) parts.push(`<div class="empty">Searching…</div>`);
  else if (!shown.length) parts.push(`<div class="empty">${q ? `No ${KINDS[kind].none} for this version match “${esc(q)}”` : "Nothing to show"}</div>`);
  else
    parts.push(
      `<div class="mtiles" id="mod-hits">${shown.map(hitTile).join("")}</div>`,
    );
  $("mod-list").innerHTML = parts.join("");
}

const modsOpen = () => document.body.classList.contains("modding");
function setModsOpen(open: boolean) {
  document.body.classList.toggle("modding", open);
  $("mods").inert = !open;
  $("foot").inert = $("others").inert = open;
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
  nextHits = null;
  searching = site === "modrinth" || curseReady;
  if (!searching) return renderMods();
  renderMods();
  searchTimer = window.setTimeout(async () => {
    try {
      const r = await api.searchMods(cur.id, query, site, kind, 0);
      if (seq !== searchSeq) return;
      hits = r.hits;
      nextHits = r.next;
      modError = "";
    } catch (e) {
      if (seq !== searchSeq) return;
      hits = [];
      nextHits = null;
      modError = String(e);
    }
    searching = false;
    renderMods();
    moreHits();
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
  $("play-label").textContent = !canPlay() ? "Sign in" : phase === "busy" ? `${pct}%` : phase === "running" ? "Stop" : "Play";
  // The name fills as the game loads.
  word.fill(phase === "busy" ? pct : 100);
  turn.face(phase !== "idle");
  life.watch(phase !== "idle");
  motion.asleep = phase === "running";
  document.body.classList.toggle("asleep", motion.asleep);
  const s = $("status");
  s.classList.toggle("error", failed && phase === "idle");
  s.textContent = phase !== "idle" || updatingMods ? "" : failed ? note : notice;
  renderMeta();
}

/** True while profiles can't be changed; tells the player why in the status line. */
let busyTimer = 0;
function isBusy(): boolean {
  if (phase === "idle" && !updatingMods) return false;
  $("status").textContent =
    phase === "running" ? "Close Minecraft first." : phase === "busy" ? "Wait until Minecraft has started." : "Wait until the mods are updated.";
  clearTimeout(busyTimer);
  busyTimer = window.setTimeout(renderPlay, 4000);
  return true;
}

function renderSettings() {
  for (const [id, on] of [["close-toggle", saved.closeOnLaunch], ["motion-toggle", saved.animations]] as const) {
    $(id).textContent = on ? "On" : "Off";
    $(id).setAttribute("aria-pressed", String(on));
  }
  motion.on = saved.animations;
  document.body.classList.toggle("still", !motion.on);
}

function renderAccount() {
  $("account-name").textContent = account ? account.name : "Sign in";
  // Everyone signed in: the one who plays is lavender, the others switch with a click.
  $("people").innerHTML = accounts
    .map((a) => {
      const on = a.uuid === account?.uuid;
      return `<div class="person${on ? " on" : ""}"><button class="pick" data-pick="${esc(a.uuid)}" aria-pressed="${on}"><span class="avatar" data-face="${esc(a.uuid)}"></span><span>${esc(a.name)}</span></button><button class="out" data-out="${esc(a.uuid)}" aria-label="Sign out ${esc(a.name)}">Sign out</button></div>`;
    })
    .join("");
  drawFaces();
  $("account-in").hidden = !account;
  $("account-out").hidden = !!account;
  const btn = $<HTMLButtonElement>("sign-in");
  btn.disabled = !loginConfigured;
  $("sign-in-note").textContent = loginConfigured
    ? "Use your Microsoft account. Nox never sees your password."
    : "Microsoft sign-in isn't set up yet: Nox still needs its client ID (see MICROSOFT-SETUP.md).";
}

/** Each account's own face in the list. */
async function drawFaces() {
  for (const el of document.querySelectorAll<HTMLElement>("[data-face]")) {
    const url = accounts.find((a) => a.uuid === el.dataset.face)?.skin ?? (await signedOutSkin()).skin;
    el.style.setProperty("--skin", `url("${url}")`);
    el.classList.toggle("legacy", (await skinHeight(url)) === 32);
  }
}

/** Signed out, the player wears Steve's skin (or Nox's drawn one when offline the first time). */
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
  life.rejoin();
  turn.refresh();
  $("avatar-small").classList.toggle("legacy", legacy);
}

async function setAccounts(all: Accounts) {
  accounts = all.accounts;
  account = accounts.find((a) => a.uuid === all.selected) ?? null;
  renderAccount();
  renderPlay();
  await applySkin();
}

/** Quietly re-checks who plays online (name or skin may have changed). */
function recheckAccount() {
  if (account) api.refreshAccount().then(setAccounts).catch(() => {});
}

// ---- sign-in --------------------------------------------------------------

function loginStatus(text: string, error = false) {
  const s = $("login-status");
  s.textContent = text;
  s.classList.toggle("error", error);
  $("login-retry").hidden = !error;
  $("open-link").hidden = error || !$("open-link").dataset.url;
}

async function openLogin() {
  if (!loginConfigured) return;
  loginOpen = true;
  (document.activeElement as HTMLElement | null)?.blur();
  $("login").hidden = false;
  delete $("open-link").dataset.url;
  loginStatus("Opening your browser…");
  try {
    const url = await api.loginStart({
      step: (t) => {
        delete $("open-link").dataset.url;
        loginStatus(`${t}…`);
      },
      done: async (all) => {
        closeLogin(false);
        await setAccounts(all);
      },
      failed: (msg) => loginStatus(msg, true),
    });
    if (!loginOpen) return;
    $("open-link").dataset.url = url;
    loginStatus("Sign in on Microsoft's page in your browser. Nox carries on by itself.");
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
  $("foot").inert = $("others").inert = true;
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

/** Says so when the chosen version has few speed mods or none. */
let perfSeq = 0;
function loadPerfInfo(v: string) {
  const seq = ++perfSeq;
  const show = (text: string) => seq === perfSeq && ($("ed-perf-list").textContent = text);
  show("");
  // Wait a moment, so clicking through the tiles doesn't ask Modrinth for each one.
  setTimeout(() => {
    if (seq !== perfSeq || !v) return;
    api.perfInfo(v).then(
      (names) => show(!names.length ? `Not available for ${v} yet` : names.includes("Sodium") ? "" : `Little gain on ${v}`),
      () => {},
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
  $("foot").inert = $("others").inert = false;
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
            cur.performance && startedAt && Date.now() - startedAt < 90_000 ? "If it keeps happening, turn off Nox Performance in the profile's settings. " : ""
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
  (document.activeElement as HTMLElement | null)?.blur();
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

// Sizes the player and the buttons to the window; styles.css uses these numbers.
function fitWindow() {
  const u = Math.min(window.innerWidth / 1200, window.innerHeight / 760);
  document.documentElement.style.setProperty("--u", u.toFixed(3));
  document.documentElement.style.setProperty("--k", Math.max(0.85, Math.min(1.5, u)).toFixed(3));
  word.fit();
}

// ---- wire up --------------------------------------------------------------

const word = poster($("word"));
const turn = turntable($("rig"), () => !motion.on);
const life = idle($("rig"), $("word"));
dust($<HTMLCanvasElement>("dust"));
$("fig").addEventListener("click", play);
$("play").addEventListener("click", play);
$("profile-list").addEventListener("click", (e) => {
  const b = (e.target as HTMLElement).closest<HTMLElement>("[data-profile]");
  if (b) pickProfile(b.dataset.profile!);
});
$("new-profile").addEventListener("click", () => openEditor(null));
$("edit-profile").addEventListener("click", () => current().id && openEditor(current()));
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
  if (editing || !current().id || isBusy()) return;
  setModsOpen(true);
  (document.activeElement as HTMLElement | null)?.blur();
  $("mod-search").focus();
  // The key may have been added in an earlier session.
  api.curseReady().then((ready) => {
    if (ready === curseReady) return;
    curseReady = ready;
    if (site === "curseforge") search(0);
  }, () => {});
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
$("mod-sites").addEventListener("click", (e) => {
  const to = (e.target as HTMLElement).closest<HTMLElement>("[data-site]")?.dataset.site as Site | undefined;
  if (to && to !== site) setSite(to);
});
$("mod-kinds").addEventListener("click", (e) => {
  const to = (e.target as HTMLElement).closest<HTMLElement>("[data-kind]")?.dataset.kind as Kind | undefined;
  if (to && to !== kind) setSite(site, to);
});
$("mod-list").addEventListener("scroll", moreHits, { passive: true });
$("mod-list").addEventListener("input", (e) => {
  const t = e.target as HTMLInputElement;
  if (t.id === "key-text") keyText = t.value;
});
$("mod-list").addEventListener("submit", (e) => {
  e.preventDefault();
  if (keyText.trim()) setKey(keyText.trim());
});
$("mod-list").addEventListener("click", (e) => {
  const t = e.target as HTMLElement;
  const key = t.closest<HTMLElement>("[data-key]")?.dataset.key;
  if (key === "get") api.openUrl("https://console.curseforge.com/");
  else if (key === "remove") setKey("");
  else if (key) {
    askKey = key === "change";
    keyText = modError = "";
    renderMods();
  }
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
$("motion-toggle").addEventListener("click", () => {
  saved.animations = !saved.animations;
  save();
  renderSettings();
});
$("sign-in").addEventListener("click", openLogin);
$("add-account").addEventListener("click", openLogin);
$("people").addEventListener("click", async (e) => {
  const { pick, out } = (e.target as HTMLElement).closest<HTMLElement>("[data-pick], [data-out]")?.dataset ?? {};
  // While Minecraft starts, Nox is signing in: don't change who plays.
  if ((!pick && !out) || pick === account?.uuid || (phase === "busy" && isBusy())) return;
  (document.activeElement as HTMLElement | null)?.blur();
  const switched = pick ?? (out === account?.uuid ? "next" : "");
  await setAccounts(pick ? await api.selectAccount(pick) : await api.removeAccount(out!));
  if (switched) recheckAccount();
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
window.addEventListener("resize", fitWindow);
document.fonts.load("900 40px Archivo").then(fitWindow); // the name's size depends on the font

async function start() {
  renderSettings();
  fitWindow();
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
  loginConfigured = await api.loginConfigured();
  devBuild = await api.devBuild();
  api.memoryPlan().then((m) => ($("memory").textContent = `Auto, ${m.gameGb} GB`));
  await setAccounts(await api.accounts());
  recheckAccount();
}
start();
