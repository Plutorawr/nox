//! The skin shown when nobody is signed in: Steve, Minecraft's own default.
//! The picture comes from Mojang's texture server and is kept in `skins/steve.png`,
//! so it still shows when offline. It's never shipped inside Nox.

use crate::launcher::net;
use anyhow::{bail, Result};
use base64::Engine;
use serde::Serialize;
use tauri::{AppHandle, Manager};

/// Steve as in the game's files. The address is made from the picture itself, so it never changes.
const STEVE: &str = "https://textures.minecraft.net/texture/31f477eb1a7beee631c2ca64d06f8f68fa93a3386d04452ab27f43acdf1b60cb";

#[derive(Serialize)]
pub struct DefaultSkin {
    /// The skin as a `data:` image.
    skin: String,
    slim: bool,
}

async fn fetch() -> Result<Vec<u8>> {
    let bytes = net::client()?.get(STEVE).send().await?.error_for_status()?.bytes().await?;
    if !bytes.starts_with(b"\x89PNG") || bytes.len() > 512 * 1024 {
        bail!("not a skin image");
    }
    Ok(bytes.to_vec())
}

#[tauri::command]
pub async fn default_skin(app: AppHandle) -> Result<DefaultSkin, String> {
    let dir = app.path().app_data_dir().map_err(|e| e.to_string())?.join("skins");
    let png = dir.join("steve.png");
    let bytes = match std::fs::read(&png) {
        Ok(b) => b,
        Err(_) => {
            let b = fetch().await.map_err(|_| "No default skin yet".to_string())?;
            let _ = std::fs::create_dir_all(&dir);
            let _ = std::fs::write(&png, &b);
            // Left over from Nox 0.1.0, which showed another player's skin here.
            let _ = std::fs::remove_file(dir.join("default.png"));
            let _ = std::fs::remove_file(dir.join("default.slim"));
            b
        }
    };
    Ok(DefaultSkin { skin: format!("data:image/png;base64,{}", base64::engine::general_purpose::STANDARD.encode(bytes)), slim: false })
}
