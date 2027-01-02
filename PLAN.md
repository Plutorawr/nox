# Nox — plan

A hyper-minimal Minecraft: Java Edition launcher. Dark and sleek, no bloat.

## The idea
- **One screen.** Opening Nox shows the selected profile's name in giant letters, your player and a big **Play** button. That's it.
- **Profiles** are listed bottom right: click one to switch, or make a new one. **Edit** and **Mods** next to Play open beside the player.
- **Everything else lives in hover menus:**
  - **Settings**: memory, hide while playing, animations, open game folder.
  - **Account** (hover your head/skin): Microsoft sign-in and sign-out.
- **No bloat:** no news feed, no ads, no store, no telemetry, no background service. The app should be about 5 MB.

## Decisions
| Topic | Choice |
|---|---|
| Tech | Tauri v2: interface in TypeScript (plain, no framework), core in Rust (small and fast) |
| Login | Microsoft from the start (on Microsoft's own page in the browser: Nox never sees your password); several accounts, one click to switch |
| Profiles | Each profile = game version + loader + its **own folder** (separate saves, mods, settings) |
| Loaders | Fabric only (Vanilla was dropped 2026-12-21; old Vanilla profiles become Fabric) |
| Mods | Built-in search on Modrinth and CurseForge (with the player's own key) for Fabric profiles; installs required dependencies (e.g. Fabric API) automatically |
| Java | Downloaded automatically (Mojang's own Java builds) |
| Performance | Automatic: memory, Java flags and speed mods picked for your PC and version. One on/off switch per profile, no tuning screens |
| Versions | Release versions that Fabric supports (1.14+); snapshots off. The editor shows one tile per update with Mojang's official picture, loaded from Mojang's server (never stored in Nox) |

## What you need to do (Microsoft login)
New launchers must be approved before they can sign in to Minecraft. Do these once, early, because approval can take days or weeks:
1. Register a free app in **Microsoft Entra / Azure** to get a *client ID* (I'll walk you through it).
2. Submit Mojang's **Minecraft API access form** with that client ID.

Until approval arrives, Nox can still be built and tested; only the final sign-in step will be refused.

## Phases
1. ✅ **Mockup.** Picked design D, "Eclipse + player": a spinning 3D player figure you click to play, profile name at the bottom.
2. ✅ **Setup.** Tauri project in `nox/`, the picked design built as the real screen (fake data).
3. ✅ **Microsoft login.** Done and tested with a real account. Code (`src-tauri/src/auth.rs`); the figure shows your real skin. Azure app done, Mojang form submitted 2026-12-21, approved 2026-12-23. Microsoft's page in the browser (since 2026-12-23; a typed code before that) → Xbox → Minecraft token → ownership check → your name and skin. Stays signed in using Windows Credential Manager (Windows' safe password store).
4. ✅ **Launch vanilla.** Done (`src-tauri/src/launcher/`): downloads Mojang's Java, the game, libraries and assets (16 at a time, checked by SHA-1), auto memory + G1 flags, starts the game, Stop, hides Nox while playing. Tested: 1.21.4 (Java 21) and 1.16.5 (Java 8) start, Nox hides and comes back when the game closes (offline test player). Signed-in launch tested 2026-12-23 on 1.21.11. Development builds only (`npm run tauri dev`) can play as offline "NoxTester" when signed out; release builds refuse it (Mojang rule).
5. ✅ **Profiles.** Built (`src-tauri/src/profiles.rs`, saved in `profiles.json`): create, edit (name, version 1.14+, loader), switch and delete profiles. Each has its own folder named by a fixed id, so renaming never moves worlds; deleting moves the folder to the Recycle Bin. "Open game folder" opens the current profile's folder.
6. ✅ **Fabric + mod search.** Done and tested in the real app: Fabric profiles start with Fabric's newest stable loader (`launcher/fabric.rs`); the Mods panel searches Modrinth for mods that fit the profile's version, installs them plus the mods they need, and removes mods that were only there for others (`mods.rs`, list in `mods/nox-mods.json`).
7. ✅ **Polish.** Done and tested: settings menu, app icon, Windows installer (`Nox_0.1.0_x64-setup.exe`, about 2 MB). Nox remembers its window's place and size (`tauri-plugin-window-state`). Changing a Fabric profile's version gets its mods again for the new version (`mods_update`); mods with no fitting version are switched off (`.jar.disabled`), not deleted, and retried on the next change.
8. ✅ **Main screen polish.** Done and tested: Outfit font (bundled, `src/fonts`), bigger logo, faint drifting dust (`src/ambient.ts`). The player stands still with studio lighting and only spins while loading (`src/turntable.ts`); the ring under it fills as the game loads. Signed out, it wears Steve's skin, loaded from Mojang's texture server and cached (`skin.rs`). Profile editor and Mods slide in beside the player: version tiles (one per update, official pictures, pixel-art fallback in `src/tileart.ts`) and mod tiles with Modrinth icons. Design mockups are in `mockups/`.
9. ✅ **Performance.** Done, measured and tested. `src-tauri/src/perf.rs` gets nine speed mods from Modrinth (Sodium, Lithium, FerriteCore, Entity Culling, ImmediatelyFast, More Culling, BadOptimizations, ScalableLux, Dynamic FPS), only finished releases, skipping any a version lacks. Kept in `perf/<version>/`, apart from the player's mods, and refreshed daily. Measured 2026-12-22 on 1.21.11 (i5-1135G7, Iris Xe, 1600x900, view distance 10, standing still, three one-minute runs each): median 158 → 224 FPS, 1% low 80 → 114. Simpler Java flags made no real difference, so the current ones stay. C2ME left out: no measured benefit.
10. ✅ **New look, then Nox's in-game mod.**
    - **New look (done 2026-12-23):** a poster-style main screen in Archivo (`src/fonts`). The profile's name fills the background (`src/poster.ts`), lights up while loading, and has pixel clouds drifting through it. The player sways and follows the mouse (`src/idle.ts`). Settings has an Animations switch, on by default whatever Windows says (`src/motion.ts`); everything holds still while Minecraft runs. Mockup: `mockups/look.html`.
    - **In-game bar (done 2026-12-23):** `mod/` (Java, 1.21.11 only). Right Shift opens a bar on the right with a picture tile per module. Categories open on hover: All, Hud, World, Camera, Performance. The launcher adds the mod and Fabric API by itself (`src-tauri/src/ingame.rs`). Choices are kept in `nox-modules.json` and shared by all profiles. Mockup: `mockups/panel.html`. Replaced by the menu in 14.
11. ✅ **Modules.** Done, measured and tested (2026-12-23). Visual only, for PvP servers. All off at first; switched off, they were 1 of 757 profiler samples.
    - **Hud:** crosshair, keystrokes, FPS counter (the CPS counter and clean screen were removed again, see 14)
    - **World:** time of day, weather, fog, sky colour, grading, block outline, hit colour, particles. Fog and sky pause while an Iris shader pack is on.
    - **Camera:** motion blur, zoom (C), cinematic, steady view, hurt shake, held item, swing speed. Motion blur and grading together cost about 11% FPS.
    - **Performance (FPS in a scene made for each one):** auto distance (view 16: 178 → 235), far details (150 armour stands and a wall of signs: 127 → 215), flat drops (260 dropped stacks: 104 → 152). Dropped after measuring: still textures (no gain) and steady FPS (no better than Minecraft's own limit).
12. 🟡 **Lunar comparison, release.** Presets were dropped for now; revisit later.
    - **First try (2026-12-23), not a fair result:** Nox 169 FPS (142 to 196, five runs), Lunar 163 (143 to 183, two runs), 1% low 54 and 53. Nox's own window was animating behind both games, so the numbers are low and noisy. Repeat with Nox closed, in turns L N N L L N, and keep full-screen control until Lunar's last run ends. Test world and scripts: `.tools/bench` (not in Git).
    - **Fixed on the way:** Minecraft's speaker check froze the game for 50 to 220 ms (`SoundEngineMixin.java`): 10 freezes in four flights before, none in three after. The launcher's animations share one clock (`src/motion.ts`): about half a processor core on the main screen, 2% of one while Minecraft runs.
    - **Ixeris** (Lunar has it) made no clear difference, so it's left out.
    - **Released:** Nox 0.1.0 is public (2026-12-23): https://github.com/Plutorawr/nox/releases/tag/v0.1.0. Installed and tried with a real account first.
    - **Released:** Nox 0.2.0 (2026-12-30): https://github.com/Plutorawr/nox/releases/tag/v0.2.0. Accounts, Nox Performance and the settings at every start.
    - **Left:** the rematch.
13. ✅ **Nox Performance and PvP settings.** Done, measured and tested (2026-12-23, Ryzen 5 5600, RTX 3060, 1.21.11).
    - **Engine:** stays Sodium with the other speed mods, all unmodified from Modrinth. VulkanMod was tried and dropped: 620 FPS against 990 in flight, and Nox's grading and motion blur crash under it. Sodium's licence forbids using its code in a competing product; Nox's own features are original code.
    - **Every start** (2026-12-30, `always_settings` in `launch.rs`), whatever the player changed: windowed full screen, V-Sync off, unlimited FPS, music off, Minecraft's Fast graphics, clouds, vignette, chunk fade and menu blur off, view distance at most 8. The Fast parts are set one by one: "Fast" itself brings clouds back and hides players sooner. Left alone: simulation distance (no gain, changes single player) and how far players are visible.
    - **New profiles only:** narrator off, sound 20%, FOV effects and view bobbing off.
    - **Windowed full screen:** one row taller than the screen, or the graphics driver takes the screen over. `WindowMixin.java` on 1.21.11, the game's own on newer versions, and `window.rs` in the launcher for older ones and for a profile's first start with Sodium 0.9, which switches the game's own off once. Tested on 1.14.4, 1.16.5, 1.20.6, 1.21.11 and 26.4.1. With `window.rs`, F11 still gives exclusive full screen.
    - **New modules, on from the start:** flat far items (thin edges of items in others' hands go beyond 16 blocks: 503 to 556 FPS with 120 in view) and calm particles (scenery particles off, at most 2000 at once: 568 to 1070 FPS in a burst of 12,000). Both 1.21.11 only; other versions use "decreased" particles.
    - **Together,** in a crowd of 120: 511 to 618 FPS, 1% low 253 to 333.
    - **Dropped after profiling:** animating far mobs less often and redrawing the HUD less often (too little to gain).
14. 🟡 **In-game menu and more modules.**
    - **Menu (done 2026-12-30, not released yet):** full screen instead of the bar: dark glass (45%) over the blurred game, sidebar, category tabs, search, sorting, and a tile with a line icon per module. Design: `mockups/menu.html`. Clicking a tile switches it; its sliders icon (or a right click) opens the settings beside the list. While a slider is held or something is tried, everything else steps aside so the change is visible in the game.
    - **Other pages:** Move HUD (drag the counters over the sharp game), Keys (change or remove Nox's keys, warns when the game uses the same one), Settings (darkness and blur).
    - **How it's drawn:** `Shapes.java` makes corners and icons at the exact pixel size; the icons' shapes are in `mod/icons.mjs` (`node mod/icons.mjs` after changing one). `Glass.java` blurs a quarter-size copy. In one test the open menu ran at about 230 to 340 FPS, 146 with Minecraft's own blur (measured in a separate run); closed it costs nothing measurable (610 FPS with and without counters).
    - **Modules from the user's list (done 2026-12-30, not released yet), all tested in the game:** a PvP tab with Hurtcam (old or new style, 0 to 200%), Damage tint, Saturation (food, as an edge around the hunger icons), Toggle sprint (Left Control, on = always sprinting when the game allows it, off = never), Hitboxes, Shield status (blocking, going up, disabled) and FOV (30 to 170). Hud: Status effects (timers inside the game's own boxes), Armour status, Ping counter, Coordinates, more crosshair options. Camera and world (one tab now): Colour saturation (moved out of Grading), Gamma, and Sky with horizon, stars, sun and moon.
    - **Fair on servers:** hitboxes and coordinates stay hidden when a server switches them off, hitboxes never show through walls or around invisible players, and sprinting follows the game's own rules. Three modules are the exception, by the user's own choice (2027-01-02): Freecam and the map work everywhere without limits, and Fog can hide fog; many servers forbid such things.
    - **Good to know:** BadOptimizations keeps the old brightness unless Minecraft's own setting changes, so Gamma asks for a refresh itself (`LightTextureMixin`). Shield colours use spare rows of the game's hit tint picture (`Pvp.java`).
    - **Measured (Ryzen 5 5600, RTX 3060, 1600x900):** nothing on 585 to 595 FPS, hitboxes 574 to 586, all counters 559, Colour saturation 532. FOV 130 with five others: 477, probably because more of the world is in view.
    - **Second round after the user's own test (2026-12-30, tested in the game, not released):**
        - Sodium Extra is one of the speed mods. Its newer versions accept only one exact Sodium, so `perf.rs` compares the files (also the player's own mods and Fabric) and leaves it out when they don't fit. Otherwise the game wouldn't start.
        - Calmer standard settings: white hitboxes, Shield status colours only a disabled shield, short motion blur (at 100% it fades in 40 ms, standard is 20%). `Config.java` has a version number now: values that are still the old standard become the new one, the player's own stay.
        - HUD: counters start top left below each other, Toggle sprint bottom left, armour right of the hotbar and drawn with the hotbar's own picture. "Move HUD" has a Reset button. Every counter has background settings (`Back.java`).
        - Crosshair: 16 presets in our own drawings (`Crosshair.java`), after the shapes most common in other clients and YouTube packs; lines, dot and frame can be mixed.
        - Keystrokes: clicks per second are in the mouse keys (the CPS counter is gone), and there are many more settings. Clean screen is gone. F3+B switches Hitboxes.
        - Motion blur, Strength Auto (standard): averages the FPS over about a second and picks the percentage whose trail looks the same (Light: 17% at 56 FPS, 10% at 137, 5% at 800). Look: Light, Medium, Strong. Light matches the 5% the user had chosen at high FPS. Manual keeps the slider.
        - Measured in a small flat test area (1600x900, after warming up): nothing on 1341 FPS, the whole HUD 1006 (about 0.25 ms per picture), motion blur 1288.
    - **Third round (2026-12-31, tested in the game, not released):**
        - Auto distance and Particles are gone (Calm particles stays). Swing speed is a setting of Held item, standard 100%.
        - Status effects: the timer and the icon stay inside the edge of the box.
        - Waypoints (`Waypoints.java`, `NewWaypoint.java`, page in `Menu.java`): B marks the place, U opens the list, H shows or hides them. A dot, with name and distance when aimed at. A world keeps its list in its own folder (`nox-waypoints.json`), servers in `waypoints/<address>.json` beside the settings, shared by all profiles.
        - 13 markers cost about 0.06 ms per picture. The list for a real server is saved (seen on the user's PC).
        - New (in the list, or B) shows a 9x9 grid of the blocks around the player, seen from above with the view direction up. The chosen blocks are highlighted in the world as one body, also while choosing; walls hide them. Older waypoints get the block below them. Slabs are highlighted as a whole block. Two waypoints with 11 blocks cost 0.1 to 0.2 ms per picture, markers included.
        - The middle of the grid can be changed with X, Y and Z (typing, arrow keys or the wheel; Tab goes to the next one). The chosen squares move along. Y is where someone would stand; a solid block at exactly that place is taken itself. Servers that hide coordinates get no numbers.
        - Settings has "Module font": Nox (standard) or Minecraft, for all text modules show on the HUD (`Draw.hud`). The menu keeps its own. Minecraft's letters are drawn in whole screen pixels, so they come in steps. Checked from 854x480 to 2560x1440.
        - Freecam (`Freecam.java`, key N): the view flies off, through blocks too; the player stands still and can't click. It goes back after a hit (can be changed), on death and when the world changes.
        - Minimap (`Minimap.java`, `Mesh.java`, key M to show or hide): one pixel for each block, at most 8 chunks per tick. Shows all entities within a distance, also behind walls, and the waypoints, which wait at the edge when they're further away. Under a roof (Nether) it shows the floor at the player's height. No measurable cost in FPS.
        - Pack skies (`Skies.java`, on from the start): skies in OptiFine's and MCPatcher's format, all blend modes, fading, turning, weather, biomes, heights and days. Checked with two real packs; one with stars has a faint line in its own picture. Pauses with shaders.
        - Packs (`Mixer.java`, `PackPage.java`, page in the menu): takes single textures from the installed packs, with their models and animations, as if that pack was the only one. They're copied into `resourcepacks/Nox mix`, which goes on top; the packs themselves never change. Without choices that folder is removed again. A pack that's updated needs Apply once more.
        - Shield status has "Shield opacity" (0 to 100%), for the same shields as the colours, patterned ones included.
    - **Left:** the user picks from the suggestions for performance and other modules.

15. ✅ **CurseForge beside Modrinth** (2027-01-02, `src-tauri/src/curse.rs`). The Mods panel has a switch between the two sites; one profile can mix mods from both.
    - **Key:** CurseForge only answers, and only gives files, with a personal key that may not be passed on to anyone. So there's none in the code or the installer: each player pastes their own. It's checked, kept in Windows Credential Manager and only ever sent to CurseForge's servers. For a key that works for every player, Nox would need CurseForge's permission first.
    - **The same mod from both sites** is recognised by the id inside its file, so Fabric API and the like are never there twice.
    - Mods whose authors only allow downloads on CurseForge's website aren't shown.
    - **Tested:** against a pretend CurseForge with the documented answers (`cargo test` in `src-tauri`), Modrinth for real. **Not tested:** the real CurseForge with a key.

16. ✅ **Maps, fog and all of Modrinth** (2027-01-02).
    - **World map** (`WorldMap.java`, `Atlas.java`, key J or the menu): everything seen so far, also after a restart. Drag, zoom, click for a new waypoint. The Map module records all loaded chunks, also while the small map is hidden (M). Saved as pictures of 512x512 blocks: in the world's own folder (`nox-map`), for servers in `maps` beside Nox's settings, apart for each world behind one address. No measurable FPS cost (on 1000/953, off 963/955).
    - **Death waypoints:** the last 3 (0 to 10) are kept. One that's renamed stays for good.
    - **Fog:** switched on, it hides water, lava and powder snow fog (each can be shown again). Distance fog can be Custom, Normal or Off (the Nether's too). By the user's choice this can show more than other players see. Blindness and darkness always stay.
    - **Freecam** flies 30 blocks a second from the start (was 12), up to 120.
    - **Mods panel:** the whole list for the profile's version, loaded while scrolling, and also resource packs and shaders (Modrinth only). A shader brings Iris along. After a version change, packs and shaders just stay.
    - **Speed mods** that the Performance switch adds aren't offered in the list. With the switch off they are.
    - A saved CurseForge key is now found again after a restart.

## Not planned (on purpose)
Forge/NeoForge, modpack browser, skin editor, news, several accounts at once, themes. These can be added later only if you want them.
