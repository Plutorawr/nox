//! The Performance switch: well-known speed mods that Nox adds by itself.
//! They live in `perf/<game version>/`, away from the player's own `mods`
//! folder, and Fabric is told about them when the game starts.

use crate::launcher::{
    net::{self, Download},
    system,
};
use crate::mods;
use anyhow::{Context, Result};
use futures_util::future::try_join_all;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};
use tauri::AppHandle;

/// Mods that Nox adds by itself: a folder name and a list of Modrinth name → name shown in Nox.
/// Any without a release for a version are skipped.
pub struct Pack {
    pub folder: &'static str,
    pub mods: &'static [(&'static str, &'static str)],
}

const SPEED: Pack = Pack { folder: "perf", mods: &[
    ("sodium", "Sodium"),
    ("lithium", "Lithium"),
    ("ferrite-core", "FerriteCore"),
    ("entityculling", "Entity Culling"),
    ("immediatelyfast", "ImmediatelyFast"),
    ("moreculling", "More Culling"),
    ("badoptimizations", "BadOptimizations"),
    ("scalablelux", "ScalableLux"),
    ("dynamic-fps", "Dynamic FPS"),
] };
const REFRESH_SECS: u64 = 24 * 60 * 60;

#[derive(Serialize, Deserialize, Clone)]
struct Item {
    project: String,
    /// Shown in Nox; empty for mods that are only there because another needs them.
    title: String,
    filename: String,
    url: String,
    sha1: Option<String>,
    size: Option<u64>,
}

#[derive(Serialize, Deserialize, Clone, Default)]
struct Set {
    checked: u64,
    items: Vec<Item>,
}

fn now() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0)
}

fn dir(app: &AppHandle, pack: &Pack, game: &str) -> Result<PathBuf> {
    // `game` comes from a saved profile, so make sure it can only be a plain folder name.
    let plain = !game.is_empty() && !game.contains("..") && game.chars().all(|c| c.is_ascii_alphanumeric() || ".-_".contains(c));
    anyhow::ensure!(plain, "unexpected version name");
    Ok(system::data_dir(app)?.join(pack.folder).join(game))
}

fn load(path: &Path) -> Option<Set> {
    serde_json::from_str(&std::fs::read_to_string(path).ok()?).ok()
}

fn save(path: &Path, set: &Set) -> Result<()> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent)?;
    }
    let tmp = path.with_extension("tmp");
    std::fs::write(&tmp, serde_json::to_string_pretty(set)?)?;
    std::fs::rename(tmp, path)?;
    Ok(())
}

/// One speed mod plus everything it needs, or None if any of them has no
/// finished release for this version.
async fn resolve_one(c: &reqwest::Client, slug: &str, title: &str, game: &str) -> Result<Option<Vec<Item>>> {
    let mut out: Vec<Item> = vec![];
    let mut todo = vec![(slug.to_string(), title.to_string())];
    let mut seen = HashSet::new();
    while let Some((project, title)) = todo.pop() {
        if !seen.insert(project.clone()) {
            continue;
        }
        let Some(v) = mods::best_version(c, &project, game).await? else { return Ok(None) };
        if v["version_type"] != "release" {
            return Ok(None);
        }
        let files = v["files"].as_array().cloned().unwrap_or_default();
        let file = files.iter().find(|f| f["primary"] == true).or_else(|| files.first()).context("no file to download")?;
        out.push(Item {
            project: v["project_id"].as_str().unwrap_or(&project).to_string(),
            title,
            filename: mods::safe_filename(file["filename"].as_str().unwrap_or_default())?,
            url: file["url"].as_str().unwrap_or_default().to_string(),
            sha1: file.pointer("/hashes/sha1").and_then(Value::as_str).map(str::to_string),
            size: file["size"].as_u64(),
        });
        for d in v["dependencies"].as_array().into_iter().flatten() {
            if d["dependency_type"] == "required" {
                if let Some(id) = d["project_id"].as_str() {
                    todo.push((id.to_string(), String::new()));
                }
            }
        }
    }
    Ok(Some(out))
}

/// The list for a version: today's saved one, else a fresh one from Modrinth,
/// else (offline) the last saved one.
async fn resolve(app: &AppHandle, pack: &Pack, game: &str) -> Result<Set> {
    let path = dir(app, pack, game)?.join("set.json");
    let saved = load(&path);
    if let Some(s) = &saved {
        if now().saturating_sub(s.checked) < REFRESH_SECS {
            return Ok(s.clone());
        }
    }
    let fresh = async {
        let c = mods::client()?;
        let found = try_join_all(pack.mods.iter().map(|(slug, title)| resolve_one(&c, slug, title, game))).await?;
        let mut items: Vec<Item> = vec![];
        for item in found.into_iter().flatten().flatten() {
            if !items.iter().any(|i| i.project == item.project) {
                items.push(item);
            }
        }
        let set = Set { checked: now(), items };
        save(&path, &set)?;
        Ok::<Set, anyhow::Error>(set)
    }
    .await;
    match (fresh, saved) {
        (Ok(s), _) => Ok(s),
        (Err(_), Some(s)) => Ok(s),
        (Err(e), None) => Err(e),
    }
}

fn paths(dir: &Path, set: &Set) -> Vec<PathBuf> {
    set.items.iter().map(|i| dir.join(&i.filename)).collect()
}

/// The speed mods' files for a version.
pub async fn prepare(app: &AppHandle, game: &str) -> Vec<PathBuf> {
    prepare_pack(app, &SPEED, game).await
}

/// Downloads a pack and returns its files. If the newest list can't be
/// downloaded, the last complete one is used; with neither, the list is empty,
/// because the game should still start.
pub async fn prepare_pack(app: &AppHandle, pack: &Pack, game: &str) -> Vec<PathBuf> {
    let Ok(dir) = dir(app, pack, game) else { return vec![] };
    let ready = dir.join("ready.json");
    let fresh = async {
        let set = resolve(app, pack, game).await?;
        let list = set
            .items
            .iter()
            .map(|i| Download { url: i.url.clone(), path: dir.join(&i.filename), sha1: i.sha1.clone(), size: i.size })
            .collect();
        net::fetch_all(&mods::client()?, list, &|_, _| {}).await?;
        save(&ready, &set)?;
        Ok::<Set, anyhow::Error>(set)
    }
    .await;
    match fresh {
        Ok(set) => {
            let keep: HashSet<String> = set.items.iter().map(|i| i.filename.clone()).collect();
            // Tidy up older copies (only jars, only in Nox's own folder).
            for e in std::fs::read_dir(&dir).into_iter().flatten().flatten() {
                let name = e.file_name().to_string_lossy().into_owned();
                if name.ends_with(".jar") && !keep.contains(&name) {
                    let _ = std::fs::remove_file(e.path());
                }
            }
            paths(&dir, &set)
        }
        Err(_) => load(&ready).map(|s| paths(&dir, &s)).filter(|p| p.iter().all(|f| f.is_file())).unwrap_or_default(),
    }
}

/// Names of the speed mods a version gets, for the profile editor.
#[tauri::command]
pub async fn perf_info(app: AppHandle, version: String) -> Result<Vec<String>, String> {
    let set = resolve(&app, &SPEED, &version).await.map_err(|e| format!("{e:#}"))?;
    Ok(SPEED.mods.iter().filter(|(_, t)| set.items.iter().any(|i| i.title == *t)).map(|(_, t)| t.to_string()).collect())
}
