//! Fabric: a small loader that starts Minecraft with mods. Fabric's official
//! server says which loader version fits a game version and what it needs.

use super::net::{self, Download};
use anyhow::{bail, Result};
use serde_json::Value;
use std::collections::HashSet;
use std::path::{Path, PathBuf};

const META: &str = "https://meta.fabricmc.net/v2/versions/loader";

pub struct Fabric {
    pub version: String,
    pub downloads: Vec<Download>,
    pub classpath: Vec<PathBuf>,
    /// "group:artifact" of each Fabric library, so the game's own copy is left out.
    pub keys: HashSet<String>,
    pub main_class: String,
    pub jvm: Vec<String>,
    pub game: Vec<String>,
}

/// "group:artifact:version[:classifier]" → ("group:artifact[:classifier]", relative jar path)
pub fn maven(name: &str) -> Option<(String, String)> {
    let parts: Vec<&str> = name.split(':').collect();
    let (g, a, v) = (parts.first()?, parts.get(1)?, parts.get(2)?);
    let classifier = parts.get(3);
    let file = match classifier {
        Some(c) => format!("{a}-{v}-{c}.jar"),
        None => format!("{a}-{v}.jar"),
    };
    let key = match classifier {
        Some(c) => format!("{g}:{a}:{c}"),
        None => format!("{g}:{a}"),
    };
    Some((key, format!("{}/{a}/{v}/{file}", g.replace('.', "/"))))
}

pub async fn prepare(c: &reqwest::Client, root: &Path, game: &str) -> Result<Fabric> {
    let cache = root.join("versions").join("fabric");
    let loaders: Value = net::json_cached(c, &format!("{META}/{game}"), &cache.join(format!("loaders-{game}.json"))).await?;
    let list = loaders.as_array().cloned().unwrap_or_default();
    let pick = list
        .iter()
        .find(|e| e.pointer("/loader/stable").and_then(Value::as_bool) == Some(true))
        .or_else(|| list.first());
    let Some(loader_version) = pick.and_then(|e| e.pointer("/loader/version")).and_then(Value::as_str) else {
        bail!("Fabric doesn't support Minecraft {game} yet. Pick another version for this profile.");
    };
    let profile: Value = net::json_cached(
        c,
        &format!("{META}/{game}/{loader_version}/profile/json"),
        &cache.join(format!("fabric-{game}-{loader_version}.json")),
    )
    .await?;

    let lib_dir = root.join("libraries");
    let mut f = Fabric {
        version: loader_version.to_string(),
        downloads: vec![],
        classpath: vec![],
        keys: HashSet::new(),
        main_class: profile["mainClass"].as_str().unwrap_or_default().to_string(),
        jvm: super::mojang::arguments(profile.pointer("/arguments/jvm")),
        game: super::mojang::arguments(profile.pointer("/arguments/game")),
    };
    if f.main_class.is_empty() {
        bail!("Fabric's info for {game} has no main class");
    }
    for lib in profile["libraries"].as_array().into_iter().flatten() {
        let Some((key, rel)) = lib["name"].as_str().and_then(maven) else { continue };
        if !f.keys.insert(key) {
            continue;
        }
        let base = lib["url"].as_str().unwrap_or("https://maven.fabricmc.net/");
        let base = if base.ends_with('/') { base.to_string() } else { format!("{base}/") };
        let path = lib_dir.join(&rel);
        f.downloads.push(Download {
            url: format!("{base}{rel}"),
            path: path.clone(),
            sha1: lib["sha1"].as_str().map(str::to_string),
            size: lib["size"].as_u64(),
        });
        f.classpath.push(path);
    }
    Ok(f)
}
