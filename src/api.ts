// Talks to the Rust side inside the desktop app. In a plain browser (the design
// preview) it uses a pretend version so the screens can be tried without Tauri.

export interface AccountView {
  uuid: string;
  name: string;
  slim: boolean;
  skin: string | null; // data: image, or null for no custom skin
}

export interface Accounts {
  selected: string; // uuid of the one who plays; empty when signed out
  accounts: AccountView[];
}

export interface LoginEvents {
  step: (text: string) => void;
  done: (all: Accounts) => void;
  failed: (message: string) => void;
}

export interface LaunchEvents {
  progress: (pct: number, text: string) => void;
  exited: (code: number | null, logPath: string) => void;
}

export interface MemoryPlan {
  totalGb: number;
  gameGb: number;
}

export type Loader = "Fabric"; // Nox is Fabric-only

export interface Profile {
  id: string; // fixed; also the folder name. Empty when creating.
  name: string;
  version: string;
  loader: Loader;
  performance: boolean; // adds Nox's speed mods
}

export interface Profiles {
  profiles: Profile[];
  selected: string;
}

export type Site = "modrinth" | "curseforge";
export type Kind = "mod" | "resourcepack" | "shader";

/** A part of a site's list, and where the next part starts if there's more. */
export interface Hits {
  hits: ModHit[];
  next: number | null;
}

export interface ModHit {
  projectId: string;
  title: string;
  description: string;
  icon: string | null;
  downloads: number;
}

export interface InstalledMod {
  projectId: string;
  title: string;
  version: string;
  filename: string;
  auto: boolean; // added because another mod needs it
  deps: string[];
  disabled?: boolean; // switched off: no version for the profile's Minecraft version
  icon?: string | null;
  kind?: Kind; // a mod if it isn't there
}

export interface ModsUpdate {
  mods: InstalledMod[];
  missing: string[]; // titles of mods switched off
}

// Browser preview only.
const FAKE_PROFILES = "nox.dev.profiles";
const FAKE_MODS = "nox.dev.mods";
const fakeMods = (id: string): InstalledMod[] => JSON.parse(localStorage.getItem(`${FAKE_MODS}.${id}`) ?? "[]");
const storeFakeMods = (id: string, l: InstalledMod[]) => (localStorage.setItem(`${FAKE_MODS}.${id}`, JSON.stringify(l)), l);
const FAKE_VERSIONS = ["1.21.4", "1.21.3", "1.21.1", "1.21", "1.20.6", "1.20.4", "1.20.1", "1.19.4", "1.18.2", "1.17.1", "1.16.5", "1.15.2", "1.14.4", "1.14"];
function fakeProfiles(): Profiles {
  const saved = localStorage.getItem(FAKE_PROFILES);
  return saved
    ? JSON.parse(saved)
    : { profiles: [{ id: "survival", name: "Survival", version: "1.21.4", loader: "Fabric", performance: true }], selected: "survival" };
}
function storeFake(p: Profiles): Profiles {
  localStorage.setItem(FAKE_PROFILES, JSON.stringify(p));
  return p;
}

let offLaunch: (() => void)[] = [];
let fakeExit: (() => void) | null = null;

export const inTauri = "__TAURI_INTERNALS__" in window;

async function invoke<T>(cmd: string, args?: Record<string, unknown>): Promise<T> {
  const { invoke } = await import("@tauri-apps/api/core");
  return invoke<T>(cmd, args);
}

// ---- pretend versions for the browser preview ----
const FAKE_KEY = "nox.dev.accounts";
const fakeAccounts = (): Accounts => JSON.parse(localStorage.getItem(FAKE_KEY) ?? '{"selected":"","accounts":[]}');
const storeFakeAccounts = (a: Accounts) => (localStorage.setItem(FAKE_KEY, JSON.stringify(a)), a);
let fakeTimers: number[] = [];
let offLogin: (() => void)[] = [];

export const api = {
  async loginConfigured(): Promise<boolean> {
    return inTauri ? invoke<boolean>("login_configured") : true;
  },

  async accounts(): Promise<Accounts> {
    return inTauri ? invoke<Accounts>("accounts_get") : fakeAccounts();
  },

  /** Re-checks the selected account online (name or skin may have changed). */
  async refreshAccount(): Promise<Accounts> {
    return inTauri ? invoke<Accounts>("account_refresh") : fakeAccounts();
  },

  async selectAccount(uuid: string): Promise<Accounts> {
    return inTauri ? invoke<Accounts>("account_select", { uuid }) : storeFakeAccounts({ ...fakeAccounts(), selected: uuid });
  },

  /** Signs one account out. */
  async removeAccount(uuid: string): Promise<Accounts> {
    if (inTauri) return invoke<Accounts>("account_remove", { uuid });
    const all = fakeAccounts();
    const accounts = all.accounts.filter((a) => a.uuid !== uuid);
    return storeFakeAccounts({ accounts, selected: all.selected === uuid ? (accounts[0]?.uuid ?? "") : all.selected });
  },

  /** Opens Microsoft's sign-in page in the browser; resolves with its address. */
  async loginStart(on: LoginEvents): Promise<string> {
    if (inTauri) {
      const { listen } = await import("@tauri-apps/api/event");
      offLogin.forEach((f) => f());
      offLogin = await Promise.all([
        listen<string>("login-step", (e) => on.step(e.payload)),
        listen<Accounts>("login-done", (e) => on.done(e.payload)),
        listen<string>("login-failed", (e) => on.failed(e.payload)),
      ]);
      return invoke<string>("login_start");
    }
    // Pretend: walk through the steps, then sign in as the next demo player.
    fakeTimers.forEach(clearTimeout);
    const steps = ["Signing in to Xbox Live", "Signing in to Minecraft", "Loading your profile"];
    fakeTimers = steps.map((s, i) => window.setTimeout(() => on.step(s), 2500 + i * 700));
    fakeTimers.push(
      window.setTimeout(() => {
        const { accounts } = fakeAccounts();
        const n = accounts.length + 1;
        const uuid = String(Date.now());
        on.done(storeFakeAccounts({ selected: uuid, accounts: [...accounts, { uuid, name: `DemoPlayer${n}`, slim: false, skin: null }] }));
      }, 2500 + steps.length * 700),
    );
    return "https://login.microsoftonline.com/";
  },

  async loginCancel(): Promise<void> {
    if (inTauri) return invoke("login_cancel");
    fakeTimers.forEach(clearTimeout);
  },

  async profiles(): Promise<Profiles> {
    if (inTauri) return invoke<Profiles>("profiles_get");
    return fakeProfiles();
  },

  /** Mojang's official picture for each release (version → address); empty when offline. */
  async versionImages(): Promise<Record<string, string>> {
    if (inTauri) return invoke<Record<string, string>>("version_images").catch(() => ({}));
    try {
      const feed = await (await fetch("https://launchercontent.mojang.com/v2/javaPatchNotes.json")).json();
      return Object.fromEntries(
        (feed.entries as { version: string; type: string; image?: { url: string } }[])
          .filter((e) => e.type === "release" && e.image?.url.startsWith("/v2/images/"))
          .map((e) => [e.version, `https://launchercontent.mojang.com${e.image!.url}`]),
      );
    } catch {
      return {};
    }
  },

  async versions(): Promise<string[]> {
    if (inTauri) return invoke<string[]>("versions_list");
    return FAKE_VERSIONS;
  },

  /** Creates (empty id) or updates a profile; it becomes the selected one. */
  async saveProfile(profile: Profile): Promise<Profiles> {
    if (inTauri) return invoke<Profiles>("profile_save", { profile });
    const all = fakeProfiles();
    const p = { ...profile, name: profile.name.trim() };
    if (!p.id) {
      p.id = `p${Date.now().toString(16)}`;
      all.profiles.push(p);
    } else all.profiles = all.profiles.map((x) => (x.id === p.id ? p : x));
    all.selected = p.id;
    return storeFake(all);
  },

  /** Names of the speed mods the Performance switch adds for a version. */
  async perfInfo(version: string): Promise<string[]> {
    if (inTauri) return invoke<string[]>("perf_info", { version });
    await new Promise((r) => setTimeout(r, 300));
    return /^1\.1[45](\.|$)/.test(version) ? ["Dynamic FPS"] : ["Sodium", "Sodium Extra", "Lithium", "FerriteCore", "Entity Culling", "ImmediatelyFast", "More Culling", "BadOptimizations", "ScalableLux", "Dynamic FPS"];
  },

  async selectProfile(id: string): Promise<void> {
    if (inTauri) return invoke("profile_select", { id });
    storeFake({ ...fakeProfiles(), selected: id });
  },

  /** Removes a profile; its folder goes to the Recycle Bin. */
  async deleteProfile(id: string): Promise<Profiles> {
    if (inTauri) return invoke<Profiles>("profile_delete", { id });
    const all = fakeProfiles();
    if (all.profiles.length <= 1) throw "Nox needs at least one profile.";
    all.profiles = all.profiles.filter((p) => p.id !== id);
    if (all.selected === id) all.selected = all.profiles[0].id;
    return storeFake(all);
  },

  async openProfileFolder(id: string): Promise<void> {
    if (inTauri) return invoke("profile_open_folder", { id });
  },

  /** Whether the player has added a CurseForge key. */
  async curseReady(): Promise<boolean> {
    return inTauri ? invoke<boolean>("curse_ready") : !!localStorage.getItem("nox.dev.curse");
  },

  /** Checks and saves the player's CurseForge key; an empty one removes it. Returns whether there is one now. */
  async setCurseKey(key: string): Promise<boolean> {
    if (inTauri) return invoke<boolean>("curse_key", { key });
    await new Promise((r) => setTimeout(r, 400));
    if (key === "wrong") throw "CurseForge didn't accept your key.";
    localStorage.setItem("nox.dev.curse", key && "1");
    return !!key;
  },

  async searchMods(profileId: string, query: string, site: Site, kind: Kind, from: number): Promise<Hits> {
    if (inTauri) return invoke<Hits>("mods_search", { profileId, query, site, kind, from });
    const { MODS } = await import("./data");
    await new Promise((r) => setTimeout(r, 250));
    const q = query.trim().toLowerCase();
    const fast = fakeProfiles().profiles.find((p) => p.id === profileId)?.performance ? await api.perfInfo("1.21.4") : [];
    const other = { mod: "Mod", resourcepack: "Pack", shader: "Shader" }[kind];
    const all = [...(kind === "mod" ? MODS.filter((m) => !fast.includes(m.name)) : []), ...Array.from({ length: 180 }, (_, i) => ({ id: `${kind}-${i + 1}`, name: `${other} ${i + 1}`, desc: "Only in this preview" }))]
      .filter((m) => !q || `${m.name} ${m.desc}`.toLowerCase().includes(q));
    const hits = all.slice(from, from + 50).map((m, i) => ({
      projectId: site === "curseforge" ? `cf:${m.id}` : m.id, title: m.name, description: m.desc, icon: null, downloads: Math.round(9_000_000 / (from + i + 1)),
    }));
    return { hits, next: from + 50 < all.length ? from + 50 : null };
  },

  async installedMods(profileId: string): Promise<InstalledMod[]> {
    if (inTauri) return invoke<InstalledMod[]>("mods_installed", { profileId });
    return fakeMods(profileId);
  },

  /** Installs a mod and every mod it needs; returns the new installed list. */
  async installMod(profileId: string, projectId: string): Promise<InstalledMod[]> {
    if (inTauri) return invoke<InstalledMod[]>("mod_install", { profileId, projectId });
    const { MODS } = await import("./data");
    await new Promise((r) => setTimeout(r, 600));
    const list = fakeMods(profileId);
    const add = (id: string, auto: boolean, deps: string[]) => {
      const found = list.find((x) => x.projectId === id);
      if (found) { if (!auto) found.auto = false; return; }
      const m = MODS.find((x) => x.id === id.replace("cf:", ""));
      const kind = (/^(resourcepack|shader)-/.exec(id)?.[1] ?? "mod") as Kind;
      list.push({ projectId: id, title: m?.name ?? id, version: "1.0.0", filename: `${id}.jar`, auto, deps, kind });
    };
    const deps = projectId.startsWith("shader-") ? ["iris"] : projectId === "iris" ? ["sodium"] : projectId === "modmenu" ? ["fabric-api"] : [];
    add(projectId, false, deps);
    deps.forEach((d) => add(d, true, []));
    return storeFakeMods(profileId, list);
  },

  async removeMod(profileId: string, projectId: string): Promise<InstalledMod[]> {
    if (inTauri) return invoke<InstalledMod[]>("mod_remove", { profileId, projectId });
    let list = fakeMods(profileId).filter((m) => m.projectId !== projectId);
    const needed = new Set(list.flatMap((m) => m.deps));
    list = list.filter((m) => !m.auto || needed.has(m.projectId));
    return storeFakeMods(profileId, list);
  },

  /** After a version change: gets the profile's mods again for its new version. */
  async updateMods(profileId: string): Promise<ModsUpdate> {
    if (inTauri) return invoke<ModsUpdate>("mods_update", { profileId });
    // Preview: pretend Iris has no version for anything older than 1.17.
    await new Promise((r) => setTimeout(r, 1200));
    const ver = fakeProfiles().profiles.find((p) => p.id === profileId)?.version ?? "";
    const tooOld = /^1\.(14|15|16)(\.|$)/.test(ver);
    const missing: string[] = [];
    const list = fakeMods(profileId).map((m) => {
      const off = m.projectId === "iris" && tooOld;
      if (off && !m.auto) missing.push(m.title);
      return { ...m, disabled: off, deps: off ? [] : m.deps, version: off ? m.version : "1.0.1" };
    });
    const needed = new Set(list.flatMap((m) => m.deps));
    return { mods: storeFakeMods(profileId, list.filter((m) => !m.auto || needed.has(m.projectId))), missing };
  },

  /** The skin shown when signed out (Steve), or null if it can't be had. */
  async defaultSkin(): Promise<{ skin: string; slim: boolean } | null> {
    if (inTauri) return invoke<{ skin: string; slim: boolean }>("default_skin").catch(() => null);
    return { skin: "https://textures.minecraft.net/texture/31f477eb1a7beee631c2ca64d06f8f68fa93a3386d04452ab27f43acdf1b60cb", slim: false };
  },

  /** True in development builds, where an offline test player may play (never in releases). */
  async devBuild(): Promise<boolean> {
    return inTauri ? invoke<boolean>("dev_build") : false;
  },

  async memoryPlan(): Promise<MemoryPlan> {
    return inTauri ? invoke<MemoryPlan>("memory_plan") : { totalGb: 16, gameGb: 4 };
  },

  /** Downloads what's needed and starts the game. Resolves once Minecraft is running. */
  async launch(req: { profileId: string; offline?: boolean }, on: LaunchEvents): Promise<void> {
    if (inTauri) {
      const { listen } = await import("@tauri-apps/api/event");
      offLaunch.forEach((f) => f());
      offLaunch = await Promise.all([
        listen<{ pct: number; text: string }>("launch-progress", (e) => on.progress(e.payload.pct, e.payload.text)),
        listen<{ code: number | null; log: string }>("game-exited", (e) => on.exited(e.payload.code, e.payload.log)),
      ]);
      return invoke("launch", { req });
    }
    // Pretend: a progress bar, then a "game" that runs until Stop.
    const steps: [number, string][] = [[5, "Getting Java 21"], [30, "Downloading the game"], [55, "Downloading sounds and textures"], [96, "Starting Minecraft"]];
    for (let p = 0; p <= 100; p += 2) {
      const text = [...steps].reverse().find(([at]) => p >= at)?.[1] ?? "Signing in";
      on.progress(p, text);
      await new Promise((r) => setTimeout(r, 50));
    }
    fakeExit = () => on.exited(0, "");
  },

  async stopGame(): Promise<void> {
    if (inTauri) return invoke("stop_game");
    fakeExit?.();
    fakeExit = null;
  },

  async openUrl(url: string): Promise<void> {
    if (inTauri) {
      const { openUrl } = await import("@tauri-apps/plugin-opener");
      return openUrl(url);
    }
    window.open(url, "_blank", "noopener");
  },
};
