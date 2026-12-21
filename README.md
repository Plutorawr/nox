# Nox

A minimal, dark Minecraft: Java Edition launcher. One screen: your player, your profile, Play.

## Run it while developing
In PowerShell, inside this folder:

```powershell
$env:PATH = "$env:USERPROFILE\.cargo\bin;$env:PATH"
npm run tauri dev
```

## Build the app and installer
```powershell
$env:PATH = "$env:USERPROFILE\.cargo\bin;$env:PATH"
npm run tauri build
```
- App: `src-tauri\target\release\nox.exe`
- Installer: `src-tauri\target\release\bundle\nsis\Nox_0.1.0_x64-setup.exe`

## Where things are
- `index.html`, `src/styles.css`: the one screen and its hover menus
- `src/main.ts`: what the buttons do
- `src/figure.ts`: the 3D player figure
- `src/data.ts`: placeholder profiles, mods and account (replaced in later phases)
- `src-tauri/`: the Rust side (window, later: login, downloads, launching)

## Status
Phase 2 of 7: the screen works with placeholder data. Launching is pretend. See [PLAN.md](PLAN.md).
