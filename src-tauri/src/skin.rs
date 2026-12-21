//! The skin shown when nobody is signed in: the Minecraft player "TatsuroTaira".
//! It's looked up on Mojang's public profile service (no sign-in needed) and
//! kept in `skins/default.png`, so it still shows when offline. The skin itself
//! is never shipped inside Nox.

use crate::launcher::net;
use anyhow::{bail, Context, Result};
use base64::Engine;
use serde::Serialize;
use serde_json::Value;
use std::time::{Duration, SystemTime};
use tauri::{AppHandle, Manager};

const PLAYER: &str = "TatsuroTaira";
const REFRESH: Duration = Duration::from_secs(24 * 60 * 60);

#[derive(Serialize)]
pub struct DefaultSkin {
    /// The skin as a `data:` image.
    skin: String,
    slim: bool,
}

/// Asks Mojang for the player's current skin: (png bytes, slim arms?).
async fn fetch() -> Result<(Vec<u8>, bool)> {
    let c = net::client()?;
    let who: Value = c.get(format!("https://api.mojang.com/users/profiles/minecraft/{PLAYER}")).send().await?.error_for_status()?.json().await?;
    let id = who["id"].as_str().context("player not found")?;
    if !id.chars().all(|ch| ch.is_ascii_hexdigit()) {
        bail!("unexpected player id");
    }
    let profile: Value = c.get(format!("https://sessionserver.mojang.com/session/minecraft/profile/{id}")).send().await?.error_for_status()?.json().await?;
    let packed = profile["properties"].as_array().into_iter().flatten().find(|p| p["name"] == "textures").context("no textures")?;
    let textures: Value = serde_json::from_slice(&base64::engine::general_purpose::STANDARD.decode(packed["value"].as_str().unwrap_or_default())?)?;
    let skin = &textures["textures"]["SKIN"];
    let url = reqwest::Url::parse(skin["url"].as_str().context("no skin")?)?;
    // Only download from Mojang's texture server.
    if url.host_str() != Some("textures.minecraft.net") {
        bail!("unexpected skin address");
    }
    let url = url.as_str().replacen("http://", "https://", 1);
    let bytes = c.get(url).send().await?.error_for_status()?.bytes().await?;
    if !bytes.starts_with(b"\x89PNG") || bytes.len() > 512 * 1024 {
        bail!("not a skin image");
    }
    Ok((bytes.to_vec(), skin["metadata"]["model"] == "slim"))
}

#[tauri::command]
pub async fn default_skin(app: AppHandle) -> Result<DefaultSkin, String> {
    let dir = app.path().app_data_dir().map_err(|e| e.to_string())?.join("skins");
    let png = dir.join("default.png");
    let slim_flag = dir.join("default.slim");
    let fresh = std::fs::metadata(&png)
        .and_then(|m| m.modified())
        .map(|t| SystemTime::now().duration_since(t).unwrap_or_default() < REFRESH)
        .unwrap_or(false);
    if !fresh {
        if let Ok((bytes, slim)) = fetch().await {
            let _ = std::fs::create_dir_all(&dir);
            let _ = std::fs::write(&png, &bytes);
            let _ = if slim { std::fs::write(&slim_flag, b"") } else { std::fs::remove_file(&slim_flag) };
        }
    }
    // Online or not, use the saved copy if there is one.
    let bytes = std::fs::read(&png).map_err(|_| "No default skin yet".to_string())?;
    Ok(DefaultSkin {
        skin: format!("data:image/png;base64,{}", base64::engine::general_purpose::STANDARD.encode(bytes)),
        slim: slim_flag.exists(),
    })
}
