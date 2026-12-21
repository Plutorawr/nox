//! Mods from Modrinth for Fabric profiles: search, install (with the mods they
//! need) and remove. What's installed is listed in the profile's `mods/nox-mods.json`.

use crate::launcher::net;
use crate::profiles::{self, Profile};
use anyhow::{anyhow, bail, Context, Result};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::HashSet;
use std::path::PathBuf;
use std::sync::Mutex;
use std::time::Duration;
use tauri::AppHandle;

const API: &str = "https://api.modrinth.com/v2";
static LOCK: tokio::sync::Mutex<()> = tokio::sync::Mutex::const_new(());
static CLIENT: Mutex<Option<reqwest::Client>> = Mutex::new(None);

/// Modrinth asks every app to identify itself.
fn client() -> Result<reqwest::Client> {
    let mut slot = CLIENT.lock().unwrap();
    if let Some(c) = slot.as_ref() {
        return Ok(c.clone());
    }
    let c = reqwest::Client::builder()
        .user_agent(concat!("nox-launcher/", env!("CARGO_PKG_VERSION"), " (https://github.com/Plutorawr/nox)"))
        .connect_timeout(Duration::from_secs(15))
        .timeout(Duration::from_secs(120))
        .build()?;
    *slot = Some(c.clone());
    Ok(c)
}

#[derive(Serialize, Deserialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct InstalledMod {
    pub project_id: String,
    pub title: String,
    pub version: String,
    pub filename: String,
    /// Added because another mod needs it, not picked by the player.
    pub auto: bool,
    /// Projects this mod needs.
    pub deps: Vec<String>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ModHit {
    pub project_id: String,
    pub title: String,
    pub description: String,
    pub icon: Option<String>,
    pub downloads: u64,
}

fn mods_dir(app: &AppHandle, id: &str) -> Result<PathBuf> {
    Ok(profiles::folder(app, id)?.join("mods"))
}

fn read_list(app: &AppHandle, id: &str) -> Result<Vec<InstalledMod>> {
    match std::fs::read_to_string(mods_dir(app, id)?.join("nox-mods.json")) {
        Ok(t) => Ok(serde_json::from_str(&t).unwrap_or_default()),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(vec![]),
        Err(e) => Err(e.into()),
    }
}

fn write_list(app: &AppHandle, id: &str, list: &[InstalledMod]) -> Result<()> {
    let dir = mods_dir(app, id)?;
    std::fs::create_dir_all(&dir)?;
    std::fs::write(dir.join("nox-mods.json"), serde_json::to_string_pretty(list)?)?;
    Ok(())
}

fn fabric_profile(app: &AppHandle, id: &str) -> Result<Profile> {
    let p = profiles::get(app, id)?;
    if p.loader != "Fabric" {
        bail!("Mods need a Fabric profile.");
    }
    Ok(p)
}

/// A file name Modrinth gave us, kept to a plain name inside the mods folder.
fn safe_filename(name: &str) -> Result<String> {
    let ok = !name.is_empty()
        && name.len() <= 200
        && name.ends_with(".jar")
        && !name.contains(['/', '\\', ':'])
        && !name.starts_with('.');
    if ok { Ok(name.to_string()) } else { Err(anyhow!("Modrinth sent an unexpected file name")) }
}

async fn get_json(c: &reqwest::Client, url: &str, query: &[(&str, String)]) -> Result<Value> {
    let url = reqwest::Url::parse_with_params(url, query.iter().map(|(k, v)| (*k, v.as_str())))?;
    Ok(c.get(url).send().await?.error_for_status()?.json().await?)
}

/// The newest file of a project that fits this game version, preferring full releases.
async fn best_version(c: &reqwest::Client, project: &str, game: &str) -> Result<Option<Value>> {
    let versions = get_json(
        c,
        &format!("{API}/project/{project}/version"),
        &[("loaders", r#"["fabric"]"#.into()), ("game_versions", format!(r#"["{game}"]"#))],
    )
    .await?;
    let list = versions.as_array().cloned().unwrap_or_default();
    Ok(list.iter().find(|v| v["version_type"] == "release").or_else(|| list.first()).cloned())
}

async fn install_one(app: &AppHandle, c: &reqwest::Client, p: &Profile, project: &str, auto: bool, list: &mut Vec<InstalledMod>, depth: u8) -> Result<()> {
    if depth > 8 || list.iter().any(|m| m.project_id == project) {
        return Ok(());
    }
    let info = get_json(c, &format!("{API}/project/{project}"), &[]).await?;
    let title = info["title"].as_str().unwrap_or(project).to_string();
    let project_id = info["id"].as_str().unwrap_or(project).to_string();
    if list.iter().any(|m| m.project_id == project_id) {
        return Ok(());
    }
    let Some(ver) = best_version(c, &project_id, &p.version).await? else {
        bail!("{title} has no version for Minecraft {} with Fabric.", p.version);
    };
    let files = ver["files"].as_array().cloned().unwrap_or_default();
    let file = files.iter().find(|f| f["primary"] == true).or_else(|| files.first()).context("no file to download")?;
    let filename = safe_filename(file["filename"].as_str().unwrap_or_default())?;
    let dir = mods_dir(app, &p.id)?;
    net::fetch_all(
        c,
        vec![net::Download {
            url: file["url"].as_str().unwrap_or_default().to_string(),
            path: dir.join(&filename),
            sha1: file.pointer("/hashes/sha1").and_then(Value::as_str).map(str::to_string),
            size: file["size"].as_u64(),
        }],
        &|_, _| {},
    )
    .await
    .with_context(|| format!("couldn't download {title}"))?;

    let required: Vec<String> = ver["dependencies"]
        .as_array()
        .into_iter()
        .flatten()
        .filter(|d| d["dependency_type"] == "required")
        .filter_map(|d| d["project_id"].as_str().map(str::to_string))
        .collect();
    list.push(InstalledMod {
        project_id,
        title,
        version: ver["version_number"].as_str().unwrap_or_default().to_string(),
        filename,
        auto,
        deps: required.clone(),
    });
    for dep in required {
        Box::pin(install_one(app, c, p, &dep, true, list, depth + 1)).await?;
    }
    Ok(())
}

/// Removes mods that were only added for others and are no longer needed.
fn drop_unneeded(app: &AppHandle, id: &str, list: &mut Vec<InstalledMod>) -> Result<()> {
    loop {
        let needed: HashSet<String> = list.iter().flat_map(|m| m.deps.iter().cloned()).collect();
        let Some(pos) = list.iter().position(|m| m.auto && !needed.contains(&m.project_id)) else { return Ok(()) };
        let m = list.remove(pos);
        let _ = std::fs::remove_file(mods_dir(app, id)?.join(&m.filename));
    }
}

fn err(e: anyhow::Error) -> String {
    format!("{e:#}")
}

// ---- commands ---------------------------------------------------------------

#[tauri::command]
pub async fn mods_search(app: AppHandle, profile_id: String, query: String) -> Result<Vec<ModHit>, String> {
    let p = fabric_profile(&app, &profile_id).map_err(err)?;
    let c = client().map_err(err)?;
    let facets = format!(r#"[["project_type:mod"],["categories:fabric"],["versions:{}"]]"#, p.version);
    let q = query.trim().chars().take(100).collect::<String>();
    let index = if q.is_empty() { "downloads" } else { "relevance" };
    let res = get_json(&c, &format!("{API}/search"), &[("query", q), ("facets", facets), ("index", index.into()), ("limit", "25".into())])
        .await
        .map_err(|e| format!("Couldn't reach Modrinth: {e:#}"))?;
    Ok(res["hits"]
        .as_array()
        .into_iter()
        .flatten()
        .map(|h| ModHit {
            project_id: h["project_id"].as_str().unwrap_or_default().to_string(),
            title: h["title"].as_str().unwrap_or_default().to_string(),
            description: h["description"].as_str().unwrap_or_default().to_string(),
            icon: h["icon_url"].as_str().filter(|u| u.starts_with("https://cdn.modrinth.com/")).map(str::to_string),
            downloads: h["downloads"].as_u64().unwrap_or(0),
        })
        .collect())
}

#[tauri::command]
pub fn mods_installed(app: AppHandle, profile_id: String) -> Result<Vec<InstalledMod>, String> {
    profiles::folder(&app, &profile_id).map_err(err)?;
    read_list(&app, &profile_id).map_err(err)
}

#[tauri::command]
pub async fn mod_install(app: AppHandle, profile_id: String, project_id: String) -> Result<Vec<InstalledMod>, String> {
    let _g = LOCK.lock().await;
    let p = fabric_profile(&app, &profile_id).map_err(err)?;
    let c = client().map_err(err)?;
    let mut list = read_list(&app, &p.id).map_err(err)?;
    // Picking a mod that was only added automatically makes it the player's own.
    if let Some(m) = list.iter_mut().find(|m| m.project_id == project_id) {
        m.auto = false;
    } else {
        let before = list.len();
        let result = install_one(&app, &c, &p, &project_id, false, &mut list, 0).await;
        if let Err(e) = result {
            // Undo the partly installed files so nothing half-finished is left.
            for m in list.drain(before..) {
                let _ = std::fs::remove_file(mods_dir(&app, &p.id).map_err(err)?.join(&m.filename));
            }
            return Err(err(e));
        }
    }
    write_list(&app, &p.id, &list).map_err(err)?;
    Ok(list)
}

#[tauri::command]
pub async fn mod_remove(app: AppHandle, profile_id: String, project_id: String) -> Result<Vec<InstalledMod>, String> {
    let _g = LOCK.lock().await;
    let mut list = read_list(&app, &profile_id).map_err(err)?;
    if let Some(pos) = list.iter().position(|m| m.project_id == project_id) {
        let m = list.remove(pos);
        let _ = std::fs::remove_file(mods_dir(&app, &profile_id).map_err(err)?.join(&m.filename));
    }
    drop_unneeded(&app, &profile_id, &mut list).map_err(err)?;
    write_list(&app, &profile_id, &list).map_err(err)?;
    Ok(list)
}
