// Placeholder data for phase 2. Real profiles, mods and accounts arrive in later phases.

export type Loader = "Vanilla" | "Fabric";

export interface Profile {
  id: string;
  name: string;
  version: string;
  loader: Loader;
}

export interface ModInfo {
  id: string;
  name: string;
  desc: string;
}

export const PROFILES: Profile[] = [
  { id: "survival", name: "Survival", version: "1.21.4", loader: "Vanilla" },
  { id: "modded", name: "Modded", version: "1.21.4", loader: "Fabric" },
  { id: "builds", name: "Creative builds", version: "1.20.1", loader: "Fabric" },
  { id: "classic", name: "Classic", version: "1.16.5", loader: "Vanilla" },
];

export const MODS: ModInfo[] = [
  { id: "sodium", name: "Sodium", desc: "Modern renderer, much higher FPS" },
  { id: "lithium", name: "Lithium", desc: "Faster game logic and ticking" },
  { id: "iris", name: "Iris Shaders", desc: "Shader packs, works with Sodium" },
  { id: "fabric-api", name: "Fabric API", desc: "Library most Fabric mods need" },
  { id: "modmenu", name: "Mod Menu", desc: "See and configure mods in game" },
  { id: "entityculling", name: "Entity Culling", desc: "Skips drawing what you can’t see" },
  { id: "continuity", name: "Continuity", desc: "Connected glass and textures" },
  { id: "appleskin", name: "AppleSkin", desc: "Shows food and saturation" },
];

export const ACCOUNT = { name: "YourName", detail: "Microsoft account · owns Java Edition" };
