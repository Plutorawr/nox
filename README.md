# Nox

A minimal, dark Minecraft: Java Edition launcher for Windows. One screen: your player, your profile, Play.

## About
- **Sign-in:** players sign in with their own Microsoft account on Microsoft's own page in their browser; Nox never sees their password. Several accounts can stay signed in, and one click switches between them. Nox then gets an Xbox Live and a Minecraft token and loads the player's profile and skin.
- **Ownership:** playing requires signing in with an account that owns Minecraft: Java Edition. Nox has no way to play without a signed-in, owning account.
- **Privacy:** the sign-in is kept in Windows Credential Manager on the player's PC. Nox has no servers, no analytics and sends nothing anywhere except Microsoft, Mojang, Modrinth (for mods) and, for players who add their own key, CurseForge.
- **Small:** about 5 MB, built with Tauri (Rust + TypeScript).

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.

## Download
1. Get `Nox_0.2.0_x64-setup.exe` from the [latest release](https://github.com/Plutorawr/nox/releases/latest) and run it.
2. Windows may say "Windows protected your PC", because the installer isn't signed with a paid certificate. If you downloaded it from this page and want to go ahead, click **More info**, then **Run anyway**.
3. Open Nox from the Start menu and sign in with the Microsoft account that owns Minecraft: Java Edition.

Needs 64-bit Windows 10 or 11. The in-game menu (Right Shift) only works on Minecraft 1.21.11.

## Run it while developing
The in-game menu is a small Minecraft mod in `mod/`. Build it once first, and again after changing it (needs a JDK 21 and Gradle unpacked in `.tools/`):

```powershell
npm run mod
```

Then, in PowerShell, inside this folder:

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
- Installer: `src-tauri\target\release\bundle\nsis\Nox_0.2.0_x64-setup.exe`

## Where things are
- `index.html`, `src/styles.css`: the one screen and its hover menus
- `src/main.ts`: what the buttons do
- `src/poster.ts`: the giant profile name
- `src/figure.ts`, `src/turntable.ts`, `src/idle.ts`: the 3D player, its lighting and its movement
- `src/data.ts`: pretend mods for the browser preview
- `mod/`: the in-game menu and its modules (Java, Minecraft 1.21.11)
- `src-tauri/`: the Rust side (window, later: login, downloads, launching)

## Status
Profiles, Fabric, mods, automatic speed mods and the in-game menu (Right Shift, Minecraft 1.21.11) work. Microsoft sign-in works: Mojang approved Nox on 2026-12-23 ([MICROSOFT-SETUP.md](MICROSOFT-SETUP.md)). See [PLAN.md](PLAN.md) for what's next.

In the browser preview (`npm run dev`), sign-in is simulated so the screens can be tried.
