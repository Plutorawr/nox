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

const EXTRA: &str = "sodium-extra";
const SPEED: Pack = Pack { folder: "perf", mods: &[
    ("sodium", "Sodium"),
    (EXTRA, "Sodium Extra"),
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
    /// The names it was made from, so a new mod in Nox is added at once.
    #[serde(default)]
    from: Vec<String>,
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
    let from: Vec<String> = pack.mods.iter().map(|(slug, _)| slug.to_string()).collect();
    if let Some(s) = &saved {
        if s.from == from && now().saturating_sub(s.checked) < REFRESH_SECS {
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
        let set = Set { checked: now(), from, items };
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

/// The speed mods' files for a version, to be used together with the player's own mods.
pub async fn prepare(app: &AppHandle, game: &str, fabric: &str, own_mods: &Path) -> Vec<PathBuf> {
    let mut files = prepare_pack(app, &SPEED, game).await;
    let own = std::fs::read_dir(own_mods).into_iter().flatten().flatten().map(|e| e.path());
    let own: Vec<PathBuf> = own.filter(|p| p.extension().is_some_and(|e| e == "jar")).collect();
    without_unfit(&mut files, &own, Some(fabric));
    files
}

/// What a mod says about itself.
pub fn about(jar: &Path) -> Option<Value> {
    let mut zip = zip::ZipArchive::new(std::fs::File::open(jar).ok()?).ok()?;
    let text = std::io::read_to_string(zip.by_name("fabric.mod.json").ok()?).ok()?;
    // Some have line breaks inside their texts, which Fabric accepts.
    serde_json::from_str(&text.replace(|c: char| c.is_control(), " ")).ok()
}

/// Sodium Extra often accepts only one exact Sodium. The game wouldn't start with
/// another one, for example on the days when only Sodium has an update, so it's left out then.
fn without_unfit(files: &mut Vec<PathBuf>, own: &[PathBuf], fabric: Option<&str>) {
    let mods: Vec<(PathBuf, Value)> = files.iter().chain(own).filter_map(|p| Some((p.clone(), about(p)?))).collect();
    let Some((extra, info)) = mods.iter().find(|(p, v)| v["id"] == EXTRA && files.contains(p)) else {
        files.retain(|p| !p.file_name().is_some_and(|n| n.to_string_lossy().starts_with(EXTRA)));
        return;
    };
    let others: Vec<&Value> = mods.iter().filter(|(p, _)| p != extra).map(|(_, v)| v).collect();
    let fabric_fits = fabric.is_none_or(|v| info["depends"].get("fabricloader").is_none_or(|range| in_range(range, v)));
    if others.iter().any(|v| v["id"] == EXTRA) || !fabric_fits || !fits(info, &others) {
        files.retain(|p| p != extra);
    }
}

fn fits(info: &Value, others: &[&Value]) -> bool {
    let versions = |id: &str| -> Vec<&str> { others.iter().filter(|v| v["id"] == id).filter_map(|v| v["version"].as_str()).collect() };
    let needs = info["depends"].as_object().into_iter().flatten().all(|(id, range)| match id.as_str() {
        // Nox itself picks the right game and Java, and Fabric is checked before this.
        "minecraft" | "java" | "fabricloader" => true,
        // Fabric API is one file with many parts.
        id if id.starts_with("fabric") => !versions("fabric-api").is_empty() || !versions("fabric").is_empty(),
        id => !versions(id).is_empty() && versions(id).iter().all(|v| in_range(range, v)),
    });
    needs && !info["breaks"].as_object().into_iter().flatten().any(|(id, range)| versions(id).iter().any(|v| in_range(range, v)))
}

/// Fabric's way to write versions: a list means "one of these", spaces mean "all of these".
fn in_range(range: &Value, version: &str) -> bool {
    match range {
        Value::Array(any) => any.iter().any(|r| in_range(r, version)),
        Value::String(all) => all.split_whitespace().all(|term| in_term(term, version)),
        _ => false,
    }
}

fn in_term(term: &str, version: &str) -> bool {
    use std::cmp::Ordering::{Equal, Greater, Less};
    if term == "*" {
        return true;
    }
    if let Some(start) = term.strip_suffix(".x") {
        return version.strip_prefix(start).is_some_and(|rest| !rest.starts_with(|c: char| c.is_ascii_digit()));
    }
    let digits = term.find(|c: char| c.is_ascii_digit()).unwrap_or(0);
    let (sign, wanted) = term.split_at(digits);
    let order = compare(version, wanted);
    match sign {
        ">=" => order != Less,
        "<=" => order != Greater,
        ">" => order == Greater,
        "<" => order == Less,
        "" | "=" => order == Equal,
        // Anything else is rare; leaving the mod out is the safe choice.
        _ => false,
    }
}

/// Compares versions like 0.8.15+mc1.21.11. The part after the plus doesn't count, and 1.0-beta comes before 1.0.
fn compare(a: &str, b: &str) -> std::cmp::Ordering {
    let split = |v: &str| {
        let v = v.split('+').next().unwrap_or_default();
        let (main, early) = v.split_once('-').map_or((v, None), |(m, e)| (m, Some(e.to_string())));
        let mut numbers: Vec<u64> = main.split('.').map(|n| n.parse().unwrap_or(0)).collect();
        numbers.resize(numbers.len().max(4), 0);
        (numbers, early.is_none(), early)
    };
    split(a).cmp(&split(b))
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

/// A mod the Performance switch adds.
pub struct Added {
    /// On Modrinth. Empty if that isn't known right now.
    project: String,
    title: String,
}

impl Added {
    /// CurseForge has its own numbers, so there the name decides: "FerriteCore (Fabric)" is FerriteCore.
    pub fn is(&self, project: &str, title: &str) -> bool {
        let plain = |t: &str| t.split(['(', '[']).next().unwrap_or_default().chars().filter(|c| c.is_alphanumeric()).flat_map(char::to_lowercase).collect::<String>();
        self.project == project || (self.project.is_empty() || project.starts_with(crate::curse::PREFIX)) && plain(&self.title) == plain(title)
    }
}

/// The speed mods a version gets. Without internet, all it could get.
pub async fn added(app: &AppHandle, version: &str) -> Vec<Added> {
    match resolve(app, &SPEED, version).await {
        Ok(set) => set.items.into_iter().filter(|i| !i.title.is_empty()).map(|i| Added { project: i.project, title: i.title }).collect(),
        Err(_) => SPEED.mods.iter().map(|(_, t)| Added { project: String::new(), title: t.to_string() }).collect(),
    }
}

/// Names of the speed mods a version gets, for the profile editor.
#[tauri::command]
pub async fn perf_info(app: AppHandle, version: String) -> Result<Vec<String>, String> {
    let mut set = resolve(&app, &SPEED, &version).await.map_err(|e| format!("{e:#}"))?;
    // Once downloaded, it's known whether Sodium Extra fits.
    if let Ok(dir) = dir(&app, &SPEED, &version) {
        let all = paths(&dir, &set);
        if all.iter().all(|p| p.is_file()) {
            let mut used = all;
            without_unfit(&mut used, &[], None);
            set.items.retain(|i| used.contains(&dir.join(&i.filename)));
        }
    }
    Ok(SPEED.mods.iter().filter(|(_, t)| set.items.iter().any(|i| i.title == *t)).map(|(_, t)| t.to_string()).collect())
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn versions_are_compared_like_fabric_does() {
        let ok = |range: Value, version| in_range(&range, version);
        assert!(ok(json!("0.8.15+mc1.21.11"), "0.8.15+mc1.21.11"));
        assert!(!ok(json!("0.8.15+mc1.21.11"), "0.8.16+mc1.21.11"));
        assert!(ok(json!(">=0.5.9"), "0.5.11"));
        assert!(!ok(json!(">=0.5.9"), "0.5.8"));
        assert!(!ok(json!(">=0.5.1"), "0.4.10+build.27"));
        assert!(ok(json!("0.3.x"), "0.3.4+build.13"));
        assert!(!ok(json!("0.3.x"), "0.4.1"));
        assert!(ok(json!(["0.4.0-alpha6", "0.4.0-alpha5"]), "0.4.0-alpha6+build.14"));
        assert!(!ok(json!(">=0.4.0"), "0.4.0-alpha6"));
        assert!(ok(json!(">=1.0 <2"), "1.9.9"));
        assert!(!ok(json!("~1.17"), "1.17.1"));
        assert!(ok(json!("*"), "anything"));
    }

    #[test]
    fn speed_mods_are_recognised_on_both_sites() {
        let it = |project: &str, title: &str| Added { project: project.into(), title: title.into() };
        assert!(it("AANobbMI", "Sodium").is("AANobbMI", "Sodium"));
        // Another mod with the same name on Modrinth is another mod.
        assert!(!it("AANobbMI", "Sodium").is("other", "Sodium"));
        assert!(it("uXXizFIs", "FerriteCore").is("cf:459857", "FerriteCore (Fabric)"));
        assert!(it("x", "Entity Culling").is("cf:448233", "EntityCulling [Fabric/Forge]"));
        assert!(!it("AANobbMI", "Sodium").is("cf:1", "Sodium Extra"));
        assert!(it("", "Lithium").is("gvQqBUqZ", "Lithium"));
    }

    #[test]
    fn sodium_extra_only_joins_a_sodium_that_fits() {
        let extra = json!({ "id": "sodium-extra", "depends": { "sodium": "0.8.15+mc1.21.11", "minecraft": "1.21.11", "fabricloader": ">=0.20.1" }, "breaks": { "iris": "<1.7.0" } });
        let sodium = |v: &str| json!({ "id": "sodium", "version": v });
        let (right, newer) = (sodium("0.8.15+mc1.21.11"), sodium("0.8.16+mc1.21.11"));
        assert!(fits(&extra, &[&right]));
        assert!(!fits(&extra, &[&newer]));
        assert!(!fits(&extra, &[]));
        // The player's own copy counts too.
        assert!(!fits(&extra, &[&right, &newer]));
        assert!(!fits(&extra, &[&right, &json!({ "id": "iris", "version": "1.6.9" })]));
        assert!(fits(&extra, &[&right, &json!({ "id": "iris", "version": "1.8.0" })]));
        let old = json!({ "id": "sodium-extra", "depends": { "fabric-api": "*", "sodium": ">=0.4.1" } });
        assert!(!fits(&old, &[&sodium("0.4.1")]));
        assert!(fits(&old, &[&sodium("0.4.1"), &json!({ "id": "fabric-api", "version": "0.77.0" })]));
    }
}
