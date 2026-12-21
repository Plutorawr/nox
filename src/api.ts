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

  async openUrl(url: string): Promise<void> {
    if (inTauri) {
      const { openUrl } = await import("@tauri-apps/plugin-opener");
      return openUrl(url);
    }
    window.open(url, "_blank", "noopener");
  },
};
