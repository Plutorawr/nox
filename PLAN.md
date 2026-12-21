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
1. ✅ **Mockup.** Picked design D, "Eclipse + player": a spinning 3D player figure you click to play, profile name at the bottom. Canvas: https://claude.ai/artifact/EMuy3ztLAZMRrrU5qCF6kb
2. ✅ **Setup.** Tauri project in `nox/`, the picked design built as the real screen (fake data).
3. 🟡 **Microsoft login.** Code built (`src-tauri/src/auth.rs`); the figure shows your real skin. Waiting on your Azure client ID + Mojang approval (see MICROSOFT-SETUP.md) to test it live. Sign-in code flow → Xbox → Minecraft token → ownership check → your name and skin. Stays signed in using Windows Credential Manager (Windows' safe password store).
4. **Launch vanilla.** Download the game, assets and Java; start Minecraft signed in.
5. **Profiles.** Create, switch, rename and delete profiles, each with its own folder.
6. **Fabric + mod search.** Fabric profiles, Modrinth search, install/remove mods with dependencies.
7. **Polish.** Settings menu, remember window, app icon, Windows installer.

## Not planned (on purpose)
Forge/NeoForge, CurseForge, modpack browser, skin editor, news, several accounts at once, themes. These can be added later only if you want them.
