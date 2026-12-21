//! Reading Mojang's version files: which libraries, assets and arguments a version needs.

use super::net::Download;
use serde_json::Value;
use std::collections::HashSet;
use std::path::{Path, PathBuf};

pub const MANIFEST_URL: &str = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
pub const RESOURCES_URL: &str = "https://resources.download.minecraft.net";

/// Does a list of Mojang "rules" allow this on 64-bit Windows?
/// Rules that need optional "features" (demo mode, custom window size, quick play) count as off.
pub fn rules_allow(rules: Option<&Value>) -> bool {
    let Some(list) = rules.and_then(Value::as_array) else { return true };
    let mut allowed = false;
    for r in list {
        let os_ok = match r.get("os") {
            None => true,
            Some(os) => {
                os.get("name").and_then(Value::as_str).map_or(true, |n| n == "windows")
                    && os.get("arch").and_then(Value::as_str).map_or(true, |a| a != "x86" && a != "arm64")
            }
        };
        let applies = os_ok && r.get("features").is_none();
        if applies {
            allowed = r.get("action").and_then(Value::as_str) == Some("allow");
        }
    }
    allowed
}

pub struct Libraries {
    pub downloads: Vec<Download>,
    pub classpath: Vec<PathBuf>,
    /// Jars holding Windows DLLs, to unpack before starting.
    pub natives: Vec<PathBuf>,
}

fn dl(info: &Value, path: PathBuf) -> Option<Download> {
    Some(Download {
        url: info.get("url")?.as_str()?.to_string(),
        path,
        sha1: info.get("sha1").and_then(Value::as_str).map(str::to_string),
        size: info.get("size").and_then(Value::as_u64),
    })
}

/// Libraries for this version, skipping ones for other systems and any whose
/// "group:artifact" is in `skip` (a loader brings its own copy).
pub fn libraries(version: &Value, lib_dir: &Path, skip: &HashSet<String>) -> Libraries {
    let mut out = Libraries { downloads: vec![], classpath: vec![], natives: vec![] };
    let mut seen = HashSet::new();
    for lib in version["libraries"].as_array().into_iter().flatten() {
        if !rules_allow(lib.get("rules")) {
            continue;
        }
        let name = lib["name"].as_str().unwrap_or_default();
        // 32-bit and ARM Windows builds of the native libraries aren't needed on 64-bit Windows.
        if name.ends_with(":natives-windows-x86") || name.ends_with(":natives-windows-arm64") {
            continue;
        }
        if super::fabric::maven(name).is_some_and(|(key, _)| skip.contains(&key)) {
            continue;
        }
        if let Some(art) = lib.pointer("/downloads/artifact") {
            if let Some(rel) = art.get("path").and_then(Value::as_str) {
                let path = lib_dir.join(rel);
                if seen.insert(path.clone()) {
                    if let Some(d) = dl(art, path.clone()) {
                        out.downloads.push(d);
                    }
                    if name.contains(":natives-windows") {
                        out.natives.push(path.clone());
                    }
                    out.classpath.push(path);
                }
            }
        }
        // Older versions keep the DLL jar under "classifiers".
        if let Some(key) = lib.pointer("/natives/windows").and_then(Value::as_str) {
            let key = key.replace("${arch}", "64");
            if let Some(info) = lib.pointer("/downloads/classifiers").and_then(|c| c.get(&key)) {
                if let Some(rel) = info.get("path").and_then(Value::as_str) {
                    let path = lib_dir.join(rel);
                    if seen.insert(path.clone()) {
                        if let Some(d) = dl(info, path.clone()) {
                            out.downloads.push(d);
                        }
                        out.natives.push(path);
                    }
                }
            }
        }
    }
    out
}

/// Every asset (sounds, languages, …) listed in an asset index.
pub fn asset_downloads(index: &Value, objects_dir: &Path) -> Vec<Download> {
    let mut seen = HashSet::new();
    index["objects"]
        .as_object()
        .into_iter()
        .flat_map(|o| o.values())
        .filter_map(|obj| {
            let hash = obj.get("hash")?.as_str()?;
            if hash.len() < 2 || !seen.insert(hash.to_string()) {
                return None;
            }
            Some(Download {
                url: format!("{RESOURCES_URL}/{}/{hash}", &hash[..2]),
                path: objects_dir.join(&hash[..2]).join(hash),
                sha1: Some(hash.to_string()),
                size: obj.get("size").and_then(Value::as_u64),
            })
        })
        .collect()
}

/// Expands one argument list ("jvm" or "game"), keeping entries whose rules allow them.
pub fn arguments(list: Option<&Value>) -> Vec<String> {
    let mut out = vec![];
    for item in list.and_then(Value::as_array).into_iter().flatten() {
        match item {
            Value::String(s) => out.push(s.clone()),
            Value::Object(_) => {
                if !rules_allow(item.get("rules")) {
                    continue;
                }
                match item.get("value") {
                    Some(Value::String(s)) => out.push(s.clone()),
                    Some(Value::Array(a)) => out.extend(a.iter().filter_map(Value::as_str).map(str::to_string)),
                    _ => {}
                }
            }
            _ => {}
        }
    }
    out
}

/// Replaces `${name}` placeholders using the given pairs.
pub fn fill(arg: &str, vars: &[(&str, String)]) -> String {
    let mut s = arg.to_string();
    for (k, v) in vars {
        s = s.replace(&format!("${{{k}}}"), v);
    }
    s
}
