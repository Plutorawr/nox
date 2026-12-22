# Nox

A minimal, dark Minecraft: Java Edition launcher for Windows. One screen: your player, your profile, Play.

## About
- **Sign-in:** players sign in with their own Microsoft account using Microsoft's device-code sign-in (they type a code on microsoft.com/link; Nox never sees their password). Nox then gets an Xbox Live and a Minecraft token and loads the player's profile and skin.
- **Ownership:** playing requires signing in with an account that owns Minecraft: Java Edition. Nox has no way to play without a signed-in, owning account.
- **Privacy:** the sign-in is kept in Windows Credential Manager on the player's PC. Nox has no servers, no analytics and sends nothing anywhere except Microsoft, Mojang and Modrinth (for mods).
- **Small:** about 5 MB, built with Tauri (Rust + TypeScript).

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.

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
- `src/poster.ts`: the giant profile name
- `src/figure.ts`, `src/turntable.ts`, `src/idle.ts`: the 3D player, its lighting and its movement
- `src/data.ts`: pretend mods for the browser preview
- `src-tauri/`: the Rust side (window, later: login, downloads, launching)

## Status
Profiles, Fabric, mods and automatic speed mods work. Microsoft sign-in is built and waiting for Mojang's approval ([MICROSOFT-SETUP.md](MICROSOFT-SETUP.md)). See [PLAN.md](PLAN.md) for what's next.

In the browser preview (`npm run dev`), sign-in is simulated so the screens can be tried.
