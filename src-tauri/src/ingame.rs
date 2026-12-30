//! Nox's own Minecraft mod: the in-game menu and its modules. The built mod
//! (from `mod/`) ships inside Nox and only fits one Minecraft version.

use crate::{launcher::system, perf};
use anyhow::Result;
use std::path::PathBuf;
use tauri::{path::BaseDirectory, AppHandle, Manager};

const GAME: &str = "1.21.11";
/// The mod needs Fabric API to load its pictures and add its keys.
const NEEDS: perf::Pack = perf::Pack { folder: "ingame", mods: &[("fabric-api", "Fabric API")] };

/// The files to add for a version: none when the menu doesn't exist for it.
pub async fn prepare(app: &AppHandle, game: &str) -> Vec<PathBuf> {
    if game != GAME {
        return vec![];
    }
    let Ok(jar) = app.path().resolve("nox-mod.jar", BaseDirectory::Resource) else { return vec![] };
    if !jar.is_file() {
        return vec![];
    }
    let mut files = perf::prepare_pack(app, &NEEDS, game).await;
    // Without Fabric API (first start while offline) the game still has to start.
    if !files.is_empty() {
        files.push(jar);
    }
    files
}

/// Tells the mod where to keep the player's choices, so every profile shares them.
pub fn settings_arg(app: &AppHandle) -> Result<String> {
    Ok(format!("-Dnox.modules={}", system::data_dir(app)?.join("nox-modules.json").to_string_lossy()))
}
