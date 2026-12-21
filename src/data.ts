// Pretend mods for the browser preview only. The desktop app searches Modrinth.

export interface ModInfo {
  id: string;
  name: string;
  desc: string;
}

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
