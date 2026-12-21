# Nox — plan

A hyper-minimal Minecraft: Java Edition launcher. Dark and sleek, no bloat.

## The idea
- **One screen.** Opening Nox shows a single dark screen with a big **Play** button and the selected profile. That's it.
- **Everything else lives in hover menus:**
  - **Profiles** (hover the profile name): switch, create, rename, delete.
  - **Mods** (inside a profile's menu, Fabric profiles only): a small Modrinth search to add or remove mods.
  - **Settings** (hover the gear): memory, close-on-launch, open game folder.
  - **Account** (hover your head/skin): Microsoft sign-in and sign-out.
- **No bloat:** no news feed, no ads, no store, no telemetry, no background service. The app should be about 5 MB.

## Decisions
| Topic | Choice |
|---|---|
| Tech | Tauri v2: interface in TypeScript (plain, no framework), core in Rust (small and fast) |
| Login | Microsoft from the start (device-code sign-in: Nox never sees your password) |
| Profiles | Each profile = game version + loader + its **own folder** (separate saves, mods, settings) |
| Loaders | Vanilla and Fabric |
| Mods | Built-in Modrinth search for Fabric profiles; installs required dependencies (e.g. Fabric API) automatically |
| Java | Downloaded automatically (Mojang's own Java builds) |
| Performance | Automatic and invisible: sensible memory and Java flags picked for your PC, no tuning screens |
| Versions | Release versions that Fabric supports (1.14+); snapshots off |

## What you need to do (Microsoft login)
New launchers must be approved before they can sign in to Minecraft. Do these once, early, because approval can take days or weeks:
1. Register a free app in **Microsoft Entra / Azure** to get a *client ID* (I'll walk you through it).
2. Submit Mojang's **Minecraft API access form** with that client ID.

Until approval arrives, Nox can still be built and tested; only the final sign-in step will be refused.

## Phases
1. ✅ **Mockup.** Picked design D, "Eclipse + player": a spinning 3D player figure you click to play, profile name at the bottom.
2. ✅ **Setup.** Tauri project in `nox/`, the picked design built as the real screen (fake data).
3. 🟡 **Microsoft login.** Code built (`src-tauri/src/auth.rs`); the figure shows your real skin. Azure app done, Mojang form submitted 2026-12-21; waiting for approval to test it live. Sign-in code flow → Xbox → Minecraft token → ownership check → your name and skin. Stays signed in using Windows Credential Manager (Windows' safe password store).
4. 🟡 **Launch vanilla.** Built (`src-tauri/src/launcher/`): downloads Mojang's Java, the game, libraries and assets (16 at a time, checked by SHA-1), auto memory + G1 flags, starts the game, Stop, hides Nox while playing. Tested: 1.21.4 (Java 21) and 1.16.5 (Java 8) start, Nox hides and comes back when the game closes (offline test player). Signed-in launch waits on Mojang approval. Development builds only (`npm run tauri dev`) can play as offline "NoxTester" when signed out; release builds refuse it (Mojang rule).
5. ✅ **Profiles.** Built (`src-tauri/src/profiles.rs`, saved in `profiles.json`): create, edit (name, version 1.14+, loader), switch and delete profiles. Each has its own folder named by a fixed id, so renaming never moves worlds; deleting moves the folder to the Recycle Bin. "Open game folder" opens the current profile's folder.
6. ✅ **Fabric + mod search.** Done and tested in the real app: Fabric profiles start with Fabric's newest stable loader (`launcher/fabric.rs`); the Mods panel searches Modrinth for mods that fit the profile's version, installs them plus the mods they need, and removes mods that were only there for others (`mods.rs`, list in `mods/nox-mods.json`).
7. ✅ **Polish.** Done and tested: settings menu, app icon, Windows installer (`Nox_0.1.0_x64-setup.exe`, about 2 MB). Nox remembers its window's place and size (`tauri-plugin-window-state`). Changing a Fabric profile's version gets its mods again for the new version (`mods_update`); mods with no fitting version are switched off (`.jar.disabled`), not deleted, and retried on the next change.

## Not planned (on purpose)
Forge/NeoForge, CurseForge, modpack browser, skin editor, news, several accounts at once, themes. These can be added later only if you want them.
