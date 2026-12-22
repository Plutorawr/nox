//! Profiles: a name, a Minecraft version, a loader and a folder of its own.
//! Saved in `profiles.json` in Nox's data folder. A profile's folder is named
//! after its fixed id, so renaming a profile never moves its worlds.

use crate::launcher::{mojang, net};
use anyhow::{bail, Context, Result};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::path::PathBuf;
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};
use tauri::{AppHandle, Manager};
use tauri_plugin_opener::OpenerExt;

static LOCK: Mutex<()> = Mutex::new(());
const FALLBACK_VERSION: &str = "1.21.4";
const OLDEST: &str = "1.14";

#[derive(Serialize, Deserialize, Clone)]
pub struct Profile {
    pub id: String,
    pub name: String,
    pub version: String,
    pub loader: String, // always "Fabric" (Vanilla was dropped; old profiles are switched over)
    /// Adds Nox's speed mods (see `perf.rs`). On unless the player turned it off.
    #[serde(default = "yes")]
    pub performance: bool,
}

fn yes() -> bool {
    true
}

#[derive(Serialize, Deserialize, Clone, Default)]
pub struct Profiles {
    pub profiles: Vec<Profile>,
    pub selected: String,
}

fn root(app: &AppHandle) -> Result<PathBuf> {
    Ok(app.path().app_data_dir()?)
}

pub fn folder(app: &AppHandle, id: &str) -> Result<PathBuf> {
    if !valid_id(id) {
        bail!("bad profile id");
    }
    Ok(root(app)?.join("profiles").join(id))
}

pub fn valid_id(id: &str) -> bool {
    !id.is_empty() && id.len() <= 64 && id.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
}

fn new_id() -> String {
    let ms = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis()).unwrap_or(0);
    format!("p{ms:x}")
}

/// One profile by id.
pub fn get(app: &AppHandle, id: &str) -> Result<Profile> {
    read(app)?
        .and_then(|all| all.profiles.into_iter().find(|p| p.id == id))
        .context("That profile no longer exists.")
}

fn read(app: &AppHandle) -> Result<Option<Profiles>> {
    let path = root(app)?.join("profiles.json");
    match std::fs::read_to_string(&path) {
        Ok(text) => {
            let mut all: Profiles = serde_json::from_str(&text).context("profiles.json is damaged")?;
            // Nox is Fabric-only now: older Vanilla profiles simply become Fabric ones.
            for p in &mut all.profiles {
                p.loader = "Fabric".into();
            }
            Ok(Some(all))
        }
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(None),
        Err(e) => Err(e.into()),
    }
}

fn write(app: &AppHandle, p: &Profiles) -> Result<()> {
    let dir = root(app)?;
    std::fs::create_dir_all(&dir)?;
    let tmp = dir.join("profiles.json.tmp");
    std::fs::write(&tmp, serde_json::to_string_pretty(p)?)?;
    std::fs::rename(tmp, dir.join("profiles.json"))?;
    Ok(())
}

/// Release versions from 1.14 up, newest first.
async fn releases(app: &AppHandle) -> Result<Vec<String>> {
    let c = net::client()?;
    let manifest: Value = net::json_cached(&c, mojang::MANIFEST_URL, &root(app)?.join("versions/version_manifest_v2.json")).await?;
    let mut out = vec![];
    for v in manifest["versions"].as_array().into_iter().flatten() {
        if v["type"] != "release" {
            continue;
        }
        let id = v["id"].as_str().unwrap_or_default().to_string();
        let last = id == OLDEST;
        out.push(id);
        if last {
            break;
        }
    }
    Ok(out)
}

fn check(p: &Profile) -> Result<()> {
    let name = p.name.trim();
    if name.is_empty() || name.chars().count() > 32 {
        bail!("Give the profile a name of 1 to 32 characters.");
    }
    if p.loader != "Fabric" {
        bail!("Unknown loader.");
    }
    if p.version.is_empty() || p.version.len() > 32 {
        bail!("Pick a version.");
    }
    Ok(())
}

// ---- commands ---------------------------------------------------------------

fn err(e: anyhow::Error) -> String {
    format!("{e:#}")
}

#[tauri::command]
pub async fn profiles_get(app: AppHandle) -> Result<Profiles, String> {
    if let Some(p) = read(&app).map_err(err)? {
        return Ok(p);
    }
    // First run: one Survival profile on the newest release.
    let version = releases(&app).await.ok().and_then(|v| v.into_iter().next()).unwrap_or_else(|| FALLBACK_VERSION.into());
    let p = Profiles {
        profiles: vec![Profile { id: "survival".into(), name: "Survival".into(), version, loader: "Fabric".into(), performance: true }],
        selected: "survival".into(),
    };
    let _g = LOCK.lock().unwrap();
    if let Some(existing) = read(&app).map_err(err)? {
        return Ok(existing);
    }
    write(&app, &p).map_err(err)?;
    Ok(p)
}

#[tauri::command]
pub async fn versions_list(app: AppHandle) -> Result<Vec<String>, String> {
    releases(&app).await.map_err(err)
}

/// Mojang's official picture for each release, from the feed the official
/// launcher uses for its patch notes: version → image address. The pictures are
/// shown straight from Mojang's server; Nox never stores or ships them.
#[tauri::command]
pub async fn version_images(app: AppHandle) -> Result<std::collections::HashMap<String, String>, String> {
    const FEED: &str = "https://launchercontent.mojang.com/v2/javaPatchNotes.json";
    let c = net::client().map_err(err)?;
    let cache = root(&app).map_err(err)?.join("versions/javaPatchNotes.json");
    let feed: Value = net::json_cached(&c, FEED, &cache).await.map_err(err)?;
    let mut out = std::collections::HashMap::new();
    for e in feed["entries"].as_array().into_iter().flatten() {
        let (Some(v), Some(path)) = (e["version"].as_str(), e["image"]["url"].as_str()) else { continue };
        // Only plain picture paths on Mojang's launcher content server.
        let ok = path.starts_with("/v2/images/")
            && !path.contains("..")
            && path[11..].chars().all(|ch| ch.is_ascii_alphanumeric() || "._-".contains(ch));
        if ok && e["type"] == "release" {
            out.insert(v.to_string(), format!("https://launchercontent.mojang.com{path}"));
        }
    }
    Ok(out)
}

/// Creates (empty id) or updates a profile, selects it, and returns everything.
#[tauri::command]
pub fn profile_save(app: AppHandle, mut profile: Profile) -> Result<Profiles, String> {
    check(&profile).map_err(err)?;
    profile.name = profile.name.trim().to_string();
    let _g = LOCK.lock().unwrap();
    let mut all = read(&app).map_err(err)?.unwrap_or_default();
    if profile.id.is_empty() {
        profile.id = new_id();
        all.profiles.push(profile.clone());
    } else {
        let slot = all.profiles.iter_mut().find(|p| p.id == profile.id).ok_or("That profile no longer exists.")?;
        *slot = profile.clone();
    }
    std::fs::create_dir_all(folder(&app, &profile.id).map_err(err)?).map_err(|e| e.to_string())?;
    all.selected = profile.id;
    write(&app, &all).map_err(err)?;
    Ok(all)
}

#[tauri::command]
pub fn profile_select(app: AppHandle, id: String) -> Result<(), String> {
    let _g = LOCK.lock().unwrap();
    let mut all = read(&app).map_err(err)?.unwrap_or_default();
    if all.profiles.iter().any(|p| p.id == id) {
        all.selected = id;
        write(&app, &all).map_err(err)?;
    }
    Ok(())
}

/// Removes a profile and moves its folder (worlds, settings) to the Recycle Bin.
#[tauri::command]
pub fn profile_delete(app: AppHandle, id: String) -> Result<Profiles, String> {
    let _g = LOCK.lock().unwrap();
    let mut all = read(&app).map_err(err)?.unwrap_or_default();
    if all.profiles.len() <= 1 {
        return Err("Nox needs at least one profile.".into());
    }
    let dir = folder(&app, &id).map_err(err)?;
    if dir.exists() {
        trash::delete(&dir).map_err(|e| format!("Couldn't move the profile folder to the Recycle Bin: {e}"))?;
    }
    all.profiles.retain(|p| p.id != id);
    if all.selected == id {
        all.selected = all.profiles[0].id.clone();
    }
    write(&app, &all).map_err(err)?;
    Ok(all)
}

#[tauri::command]
pub fn profile_open_folder(app: AppHandle, id: String) -> Result<(), String> {
    let dir = folder(&app, &id).map_err(err)?;
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    app.opener().open_path(dir.to_string_lossy(), None::<&str>).map_err(|e| e.to_string())
}
