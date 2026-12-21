//! Downloads the Java runtime Mojang ships for each Minecraft version.

use super::net::{self, Download};
use anyhow::{anyhow, Result};
use serde_json::Value;
use std::path::{Path, PathBuf};

const RUNTIMES_URL: &str =
    "https://launchermeta.mojang.com/v1/products/java-runtime/2ec0cc96c44e5a76b9c8b7c39df7210883d12871/all.json";

/// Makes sure the runtime `component` (e.g. "java-runtime-delta") is installed; returns `javaw.exe`.
pub async fn ensure(c: &reqwest::Client, root: &Path, component: &str, progress: &(dyn Fn(usize, usize) + Sync)) -> Result<PathBuf> {
    let runtimes = root.join("runtimes");
    let all: Value = net::json_cached(c, RUNTIMES_URL, &runtimes.join("all.json")).await?;
    let manifest_url = all
        .pointer(&format!("/windows-x64/{component}/0/manifest/url"))
        .and_then(Value::as_str)
        .ok_or_else(|| anyhow!("Mojang has no Java runtime \"{component}\" for Windows"))?;
    let manifest: Value = net::json_cached(c, manifest_url, &runtimes.join(format!("{component}.json"))).await?;

    let dir = runtimes.join(component);
    let mut list = vec![];
    for (rel, entry) in manifest["files"].as_object().into_iter().flatten() {
        // Never write outside the runtime folder.
        if rel.contains("..") || rel.starts_with('/') || rel.contains(':') {
            continue;
        }
        let path = dir.join(rel);
        match entry["type"].as_str() {
            Some("directory") => std::fs::create_dir_all(&path)?,
            Some("file") => {
                if let Some(raw) = entry.pointer("/downloads/raw") {
                    list.push(Download {
                        url: raw["url"].as_str().unwrap_or_default().to_string(),
                        path,
                        sha1: raw["sha1"].as_str().map(str::to_string),
                        size: raw["size"].as_u64(),
                    });
                }
            }
            _ => {}
        }
    }
    net::fetch_all(c, list, progress).await?;
    let javaw = dir.join("bin").join("javaw.exe");
    if !javaw.exists() {
        return Err(anyhow!("Java was downloaded but javaw.exe is missing"));
    }
    Ok(javaw)
}
