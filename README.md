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
Phase 3 of 7: Microsoft sign-in is built but needs the app's client ID and Mojang's approval first ([MICROSOFT-SETUP.md](MICROSOFT-SETUP.md)). Profiles and mods are placeholders; launching is pretend. See [PLAN.md](PLAN.md).

In the browser preview (`npm run dev`), sign-in is simulated so the screens can be tried.
