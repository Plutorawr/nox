// Talks to the Rust side inside the desktop app. In a plain browser (the design
// preview) it uses a pretend version so the screens can be tried without Tauri.

export interface AccountView {
  uuid: string;
  name: string;
  slim: boolean;
  skin: string | null; // data: image, or null for no custom skin
}

export interface DeviceCode {
  userCode: string;
  verificationUri: string;
  expiresIn: number;
}

export interface LoginEvents {
  step: (text: string) => void;
  done: (account: AccountView) => void;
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

export type Loader = "Vanilla" | "Fabric";

export interface Profile {
  id: string; // fixed; also the folder name. Empty when creating.
  name: string;
  version: string;
  loader: Loader;
}

export interface Profiles {
  profiles: Profile[];
  selected: string;
}

// Browser preview only.
const FAKE_PROFILES = "nox.dev.profiles";
const FAKE_VERSIONS = ["1.21.4", "1.21.3", "1.21.1", "1.21", "1.20.6", "1.20.4", "1.20.1", "1.19.4", "1.18.2", "1.17.1", "1.16.5", "1.15.2", "1.14.4", "1.14"];
function fakeProfiles(): Profiles {
  const saved = localStorage.getItem(FAKE_PROFILES);
  return saved
    ? JSON.parse(saved)
    : { profiles: [{ id: "survival", name: "Survival", version: "1.21.4", loader: "Vanilla" }], selected: "survival" };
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
const FAKE_KEY = "nox.dev.account";
let fakeTimers: number[] = [];

export const api = {
  async loginConfigured(): Promise<boolean> {
    return inTauri ? invoke<boolean>("login_configured") : true;
  },

  async account(): Promise<AccountView | null> {
    if (inTauri) return invoke<AccountView | null>("account_get");
    const saved = localStorage.getItem(FAKE_KEY);
    return saved ? JSON.parse(saved) : null;
  },

  async refreshAccount(): Promise<AccountView | null> {
    if (inTauri) return invoke<AccountView | null>("account_refresh");
    return this.account();
  },

  async loginStart(on: LoginEvents): Promise<DeviceCode> {
    if (inTauri) {
      const { listen } = await import("@tauri-apps/api/event");
      const offs = await Promise.all([
        listen<string>("login-step", (e) => on.step(e.payload)),
        listen<AccountView>("login-done", (e) => { offs.forEach((f) => f()); on.done(e.payload); }),
        listen<string>("login-failed", (e) => { offs.forEach((f) => f()); on.failed(e.payload); }),
      ]);
      try {
        return await invoke<DeviceCode>("login_start");
      } catch (e) {
        offs.forEach((f) => f());
        throw e;
      }
    }
    // Pretend: walk through the steps, then sign in as a demo player.
    fakeTimers.forEach(clearTimeout);
    const steps = ["Signing in to Xbox Live", "Signing in to Minecraft", "Loading your profile"];
    fakeTimers = steps.map((s, i) => window.setTimeout(() => on.step(s), 2500 + i * 700));
    fakeTimers.push(
      window.setTimeout(() => {
        const a: AccountView = { uuid: "00000000000000000000000000000000", name: "DemoPlayer", slim: false, skin: null };
        localStorage.setItem(FAKE_KEY, JSON.stringify(a));
        on.done(a);
      }, 2500 + steps.length * 700),
    );
    return { userCode: "NOX-DEMO", verificationUri: "https://www.microsoft.com/link", expiresIn: 900 };
  },

  async loginCancel(): Promise<void> {
    if (inTauri) return invoke("login_cancel");
    fakeTimers.forEach(clearTimeout);
  },

  async logout(): Promise<void> {
    if (inTauri) return invoke("logout");
    localStorage.removeItem(FAKE_KEY);
  },

  async profiles(): Promise<Profiles> {
    if (inTauri) return invoke<Profiles>("profiles_get");
    return fakeProfiles();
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

  /** True in development builds, where an offline test player may play (never in releases). */
  async devBuild(): Promise<boolean> {
    return inTauri ? invoke<boolean>("dev_build") : false;
  },

  async memoryPlan(): Promise<MemoryPlan> {
    return inTauri ? invoke<MemoryPlan>("memory_plan") : { totalGb: 16, gameGb: 4 };
  },

  /** Downloads what's needed and starts the game. Resolves once Minecraft is running. */
  async launch(req: { profileId: string; version: string; offline?: boolean }, on: LaunchEvents): Promise<void> {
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
