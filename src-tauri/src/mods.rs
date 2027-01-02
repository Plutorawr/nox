//! Mods from Modrinth and CurseForge for Fabric profiles: search, install (with the mods
//! they need) and remove. What's installed is listed in the profile's `mods/nox-mods.json`.

use crate::curse::{self, Curse};
use crate::launcher::net;
use crate::perf;
use crate::profiles::{self, Profile};
use anyhow::{anyhow, bail, Context, Result};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::Duration;
use tauri::AppHandle;

const API: &str = "https://api.modrinth.com/v2";
static LOCK: tokio::sync::Mutex<()> = tokio::sync::Mutex::const_new(());
static CLIENT: Mutex<Option<reqwest::Client>> = Mutex::new(None);

/// Modrinth asks every app to identify itself.
pub fn client() -> Result<reqwest::Client> {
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
    /// Switched off because it has no version for the profile's Minecraft version.
    /// Its file is renamed to `<filename>.disabled`, which Fabric ignores.
    #[serde(default)]
    pub disabled: bool,
    /// The mod's icon on its site's image server, if it has one.
    #[serde(default)]
    pub icon: Option<String>,
}

/// Only icons from Modrinth's own image server are passed to the screen.
fn modrinth_icon(v: &Value) -> Option<String> {
    v.as_str().filter(|u| u.starts_with("https://cdn.modrinth.com/")).map(str::to_string)
}

impl InstalledMod {
    /// The file's current name in the mods folder.
    fn file_on_disk(&self) -> String {
        if self.disabled { format!("{}.disabled", self.filename) } else { self.filename.clone() }
    }
}

/// A mod (or a mod it needs) has no file for this Minecraft version.
#[derive(Debug)]
pub struct NoVersion(pub String);
impl std::fmt::Display for NoVersion {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.0)
    }
}
impl std::error::Error for NoVersion {}

/// The same mod is there already, from the other site.
#[derive(Debug)]
struct Twice(String);
impl std::fmt::Display for Twice {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "{} is already installed.", self.0)
    }
}
impl std::error::Error for Twice {}

/// A mod's file that fits the profile, from either site.
pub struct Found {
    pub project_id: String,
    pub title: String,
    pub version: String,
    pub filename: String,
    pub url: String,
    pub sha1: Option<String>,
    pub size: Option<u64>,
    /// Projects it needs.
    pub needs: Vec<String>,
    pub icon: Option<String>,
}

/// Both sites. CurseForge only with the player's key.
struct Sites {
    modrinth: reqwest::Client,
    curse: Option<Curse>,
}

impl Sites {
    fn open() -> Result<Sites> {
        Ok(Sites { modrinth: client()?, curse: Curse::saved() })
    }

    fn curse(&self) -> Result<&Curse> {
        self.curse.as_ref().context("CurseForge needs your key first.")
    }

    async fn find(&self, project: &str, game: &str) -> Result<Found> {
        if project.starts_with(curse::PREFIX) { self.curse()?.find(project, game).await } else { on_modrinth(&self.modrinth, project, game).await }
    }

    fn client(&self, project: &str) -> Result<&reqwest::Client> {
        Ok(if project.starts_with(curse::PREFIX) { &self.curse()?.client } else { &self.modrinth })
    }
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

/// A file name a site gave us, kept to a plain name inside the mods folder.
pub fn safe_filename(name: &str) -> Result<String> {
    let ok = !name.is_empty()
        && name.len() <= 200
        && name.ends_with(".jar")
        && !name.contains(['/', '\\', ':'])
        && !name.starts_with('.');
    if ok { Ok(name.to_string()) } else { Err(anyhow!("the site sent an unexpected file name")) }
}

async fn get_json(c: &reqwest::Client, url: &str, query: &[(&str, String)]) -> Result<Value> {
    let url = reqwest::Url::parse_with_params(url, query.iter().map(|(k, v)| (*k, v.as_str())))?;
    Ok(c.get(url).send().await?.error_for_status()?.json().await?)
}

/// The newest file of a project that fits this game version, preferring full releases.
pub async fn best_version(c: &reqwest::Client, project: &str, game: &str) -> Result<Option<Value>> {
    let versions = get_json(
        c,
        &format!("{API}/project/{project}/version"),
        &[("loaders", r#"["fabric"]"#.into()), ("game_versions", format!(r#"["{game}"]"#))],
    )
    .await?;
    let list = versions.as_array().cloned().unwrap_or_default();
    Ok(list.iter().find(|v| v["version_type"] == "release").or_else(|| list.first()).cloned())
}

async fn on_modrinth(c: &reqwest::Client, project: &str, game: &str) -> Result<Found> {
    let info = get_json(c, &format!("{API}/project/{project}"), &[]).await?;
    let title = info["title"].as_str().unwrap_or(project).to_string();
    let project_id = info["id"].as_str().unwrap_or(project).to_string();
    let Some(ver) = best_version(c, &project_id, game).await? else {
        return Err(NoVersion(format!("{title} has no version for Minecraft {game} with Fabric.")).into());
    };
    let files = ver["files"].as_array().cloned().unwrap_or_default();
    let file = files.iter().find(|f| f["primary"] == true).or_else(|| files.first()).context("no file to download")?;
    Ok(Found {
        project_id,
        title,
        version: ver["version_number"].as_str().unwrap_or_default().to_string(),
        filename: file["filename"].as_str().unwrap_or_default().to_string(),
        url: file["url"].as_str().unwrap_or_default().to_string(),
        sha1: file.pointer("/hashes/sha1").and_then(Value::as_str).map(str::to_string),
        size: file["size"].as_u64(),
        needs: ver["dependencies"]
            .as_array()
            .into_iter()
            .flatten()
            .filter(|d| d["dependency_type"] == "required")
            .filter_map(|d| d["project_id"].as_str().map(str::to_string))
            .collect(),
        icon: modrinth_icon(&info["icon_url"]),
    })
}

/// What a mod calls itself, which is the same on both sites.
fn own_id(jar: &Path) -> Option<String> {
    perf::about(jar)?["id"].as_str().map(str::to_string)
}

/// Returns the project that's in the list for it now: another one if the same mod is already there from the other site.
async fn install_one(dir: &Path, sites: &Sites, game: &str, project: &str, auto: bool, list: &mut Vec<InstalledMod>, depth: u8) -> Result<String> {
    if depth > 8 || list.iter().any(|m| m.project_id == project) {
        return Ok(project.to_string());
    }
    let found = sites.find(project, game).await?;
    if list.iter().any(|m| m.project_id == found.project_id) {
        return Ok(found.project_id);
    }
    let filename = safe_filename(&found.filename)?;
    let path = dir.join(&filename);
    let twin = |list: &[InstalledMod], same: &dyn Fn(&InstalledMod) -> bool| list.iter().find(|m| !m.disabled && same(m)).map(|m| m.project_id.clone());
    let mut there = twin(list, &|m| m.filename == filename);
    if there.is_none() {
        let new = !path.exists();
        net::fetch_all(
            sites.client(project)?,
            vec![net::Download { url: found.url, path: path.clone(), sha1: found.sha1, size: found.size }],
            &|_, _| {},
        )
        .await
        .with_context(|| format!("couldn't download {}", found.title))?;
        if let Some(id) = own_id(&path) {
            there = twin(list, &|m| own_id(&dir.join(&m.filename)).as_ref() == Some(&id));
        }
        if there.is_some() && new {
            let _ = std::fs::remove_file(&path);
        }
    }
    if let Some(other) = there {
        return if auto { Ok(other) } else { Err(Twice(found.title).into()) };
    }

    let project_id = found.project_id;
    list.push(InstalledMod { project_id: project_id.clone(), title: found.title, version: found.version, filename, auto, deps: vec![], disabled: false, icon: found.icon });
    for need in found.needs {
        let got = Box::pin(install_one(dir, sites, game, &need, true, list, depth + 1)).await?;
        if let Some(m) = list.iter_mut().find(|m| m.project_id == project_id) {
            m.deps.push(got);
        }
    }
    Ok(project_id)
}

/// Removes mods that were only added for others and are no longer needed.
fn drop_unneeded(app: &AppHandle, id: &str, list: &mut Vec<InstalledMod>) -> Result<()> {
    loop {
        let needed: HashSet<String> = list.iter().flat_map(|m| m.deps.iter().cloned()).collect();
        let Some(pos) = list.iter().position(|m| m.auto && !needed.contains(&m.project_id)) else { return Ok(()) };
        let m = list.remove(pos);
        let _ = std::fs::remove_file(mods_dir(app, id)?.join(m.file_on_disk()));
    }
}

fn err(e: anyhow::Error) -> String {
    format!("{e:#}")
}

// ---- commands ---------------------------------------------------------------

#[tauri::command]
pub async fn mods_search(app: AppHandle, profile_id: String, query: String, site: String) -> Result<Vec<ModHit>, String> {
    let p = fabric_profile(&app, &profile_id).map_err(err)?;
    if site == "curseforge" {
        let sites = Sites::open().map_err(err)?;
        let q = query.trim().chars().take(100).collect::<String>();
        return sites.curse().map_err(err)?.search(&p.version, &q).await.map_err(err);
    }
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
            icon: modrinth_icon(&h["icon_url"]),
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
    let sites = Sites::open().map_err(err)?;
    let dir = mods_dir(&app, &p.id).map_err(err)?;
    let mut list = read_list(&app, &p.id).map_err(err)?;
    // A switched-off mod gets another try: forget it and install it fresh.
    if let Some(pos) = list.iter().position(|m| m.project_id == project_id && m.disabled) {
        let m = list.remove(pos);
        let _ = std::fs::remove_file(mods_dir(&app, &p.id).map_err(err)?.join(m.file_on_disk()));
    }
    // Picking a mod that was only added automatically makes it the player's own.
    if let Some(m) = list.iter_mut().find(|m| m.project_id == project_id) {
        m.auto = false;
    } else {
        let before = list.len();
        let result = install_one(&dir, &sites, &p.version, &project_id, false, &mut list, 0).await;
        if let Err(e) = result {
            // Undo the partly installed files so nothing half-finished is left.
            for m in list.drain(before..) {
                let _ = std::fs::remove_file(dir.join(&m.filename));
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
        let _ = std::fs::remove_file(mods_dir(&app, &profile_id).map_err(err)?.join(m.file_on_disk()));
    }
    drop_unneeded(&app, &profile_id, &mut list).map_err(err)?;
    write_list(&app, &profile_id, &list).map_err(err)?;
    Ok(list)
}

#[derive(Serialize)]
pub struct ModsUpdate {
    mods: Vec<InstalledMod>,
    /// Titles of mods switched off because they don't fit the new version yet.
    missing: Vec<String>,
}

/// After a profile's Minecraft version changes: gets each of the player's mods
/// (and what they need) again for the new version. Mods with no fitting version
/// are switched off rather than deleted, and get another try on the next update.
#[tauri::command]
pub async fn mods_update(app: AppHandle, profile_id: String) -> Result<ModsUpdate, String> {
    let _g = LOCK.lock().await;
    let p = fabric_profile(&app, &profile_id).map_err(err)?;
    let sites = Sites::open().map_err(err)?;
    let dir = mods_dir(&app, &p.id).map_err(err)?;
    let old = read_list(&app, &p.id).map_err(err)?;
    let old_files: HashSet<String> = old.iter().map(InstalledMod::file_on_disk).collect();

    let mut new: Vec<InstalledMod> = vec![];
    let mut off: Vec<InstalledMod> = vec![];
    let mut missing = vec![];
    for m in old.iter().filter(|m| !m.auto) {
        let before = new.len();
        match install_one(&dir, &sites, &p.version, &m.project_id, false, &mut new, 0).await {
            Ok(_) => {}
            // It came along with another mod, from the other site: that one is enough.
            Err(e) if e.downcast_ref::<Twice>().is_some() => new.truncate(before),
            Err(e) if e.downcast_ref::<NoVersion>().is_some() => {
                new.truncate(before);
                missing.push(m.title.clone());
                off.push(InstalledMod { auto: false, deps: vec![], disabled: true, ..m.clone() });
            }
            Err(e) => {
                // A site unreachable or similar: leave everything as it was.
                for n in &new {
                    if !old_files.contains(&n.filename) {
                        let _ = std::fs::remove_file(dir.join(&n.filename));
                    }
                }
                return Err(format!("Couldn't update the mods: {}", err(e)));
            }
        }
    }

    // Switch off the mods that don't fit, then delete old files nothing uses now.
    let mut used: HashSet<String> = new.iter().map(|m| m.filename.clone()).collect();
    for m in &off {
        let from = dir.join(old.iter().find(|o| o.project_id == m.project_id).map(InstalledMod::file_on_disk).unwrap_or_default());
        if !used.contains(&m.filename) {
            let _ = std::fs::rename(&from, dir.join(m.file_on_disk()));
        }
        used.insert(m.file_on_disk());
    }
    for f in old_files.difference(&used) {
        let _ = std::fs::remove_file(dir.join(f));
    }
    new.extend(off);
    write_list(&app, &p.id, &new).map_err(err)?;
    Ok(ModsUpdate { mods: new, missing })
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;
    use std::io::{BufRead, BufReader, Write};
    use std::sync::Arc;

    /// A pretend CurseForge. Answers by path; anything asked without the key gets 403.
    fn pretend(answers: impl Fn(&str, &str) -> (u16, Vec<u8>) + Send + Sync + 'static) -> String {
        let server = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let base = format!("http://{}", server.local_addr().unwrap());
        let (answers, here) = (Arc::new(answers), base.clone());
        std::thread::spawn(move || {
            for stream in server.incoming().flatten() {
                let (answers, here) = (answers.clone(), here.clone());
                std::thread::spawn(move || {
                    let mut lines = BufReader::new(stream.try_clone().unwrap()).lines().map_while(Result::ok).take_while(|l| !l.is_empty());
                    let first = lines.next().unwrap_or_default();
                    let keyed = lines.fold(false, |k, l| k || l == "x-api-key: test-key");
                    let path = first.split(' ').nth(1).unwrap_or_default();
                    let (status, body) = if keyed { answers(path, &here) } else { (403, vec![]) };
                    let to = if status == 302 { format!("location: {}\r\n", String::from_utf8_lossy(&body)) } else { String::new() };
                    let _ = (&stream).write_all(format!("HTTP/1.1 {status} x\r\n{to}content-length: {}\r\nconnection: close\r\n\r\n", body.len()).as_bytes());
                    let _ = (&stream).write_all(&body);
                });
            }
        });
        base
    }

    fn jar(id: &str) -> Vec<u8> {
        let mut z = zip::ZipWriter::new(std::io::Cursor::new(vec![]));
        z.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
        z.write_all(json!({ "id": id, "version": "1" }).to_string().as_bytes()).unwrap();
        z.finish().unwrap().into_inner()
    }

    fn data(v: Value) -> (u16, Vec<u8>) {
        (200, json!({ "data": v }).to_string().into_bytes())
    }

    fn about_mod(id: u64, name: &str) -> Value {
        json!({ "id": id, "gameId": 432, "classId": 6, "name": name, "summary": "s", "downloadCount": 1234.0, "allowModDistribution": id != 4, "isAvailable": true,
            "logo": { "thumbnailUrl": if id == 1 { "https://media.forgecdn.net/a.png" } else { "https://example.com/a.png" } } })
    }

    fn file(here: &str, name: &str, kind: u8, date: &str, needs: &[u64]) -> Value {
        let bytes = jar(name);
        json!({ "displayName": format!("{name} {date}"), "fileName": format!("{name}-{date}.jar"), "releaseType": kind, "fileDate": date, "isAvailable": true, "fileLength": bytes.len(),
            "hashes": [{ "algo": 2, "value": "md5" }, { "algo": 1, "value": net::sha1_hex(&bytes).to_uppercase() }], "downloadUrl": format!("{here}/file/{name}"),
            "dependencies": needs.iter().map(|n| json!({ "modId": n, "relationType": 3 })).chain([json!({ "modId": 99, "relationType": 2 })]).collect::<Vec<_>>() })
    }

    /// 1 big needs 2 library; 3 has nothing that fits; 4 isn't allowed elsewhere; 5 is damaged; 6 sends a wrong address; 7 leads away.
    fn site(path: &str, here: &str) -> (u16, Vec<u8>) {
        let path = path.strip_prefix("/v1").unwrap_or(path);
        match path {
            p if p.starts_with("/mods/search") => {
                assert!(p.contains("gameVersion=1.21.11") && p.contains("modLoaderType=4") && p.contains("searchFilter=a+%26+b"), "{p}");
                data(json!([about_mod(1, "Big"), about_mod(4, "Closed"), about_mod(2, "Library")]))
            }
            "/file/big" => (200, jar("big")),
            "/file/library" => (200, jar("library")),
            "/file/broken" => (200, b"something else".to_vec()),
            "/file/away" => (302, b"https://example.com/stolen".to_vec()),
            p if p.contains("/files") => data(match p.split('/').nth(2).unwrap() {
                "1" => json!([file(here, "big", 1, "2026-01-01", &[2]), file(here, "big", 2, "2026-03-01", &[]), file(here, "big", 1, "2026-02-01", &[2])]),
                "2" => json!([file(here, "library", 1, "2026-01-01", &[])]),
                "4" => json!([file(here, "closed", 1, "2026-01-01", &[])]),
                "5" => json!([file(here, "broken", 1, "2026-01-01", &[])]),
                "6" => { let mut f = file(here, "odd", 1, "2026-01-01", &[]); f["downloadUrl"] = json!("https://example.com/odd.jar"); json!([f]) }
                "7" => json!([file(here, "away", 1, "2026-01-01", &[])]),
                _ => json!([]),
            }),
            p => data(about_mod(p.split('/').nth(2).unwrap().parse().unwrap(), "Some Mod")),
        }
    }

    struct Folder(PathBuf);
    impl Folder {
        fn new(name: &str) -> Folder {
            let p = std::env::temp_dir().join(format!("nox-test-{}-{name}", std::process::id()));
            std::fs::create_dir_all(&p).unwrap();
            Folder(p)
        }
        fn files(&self) -> Vec<String> {
            let mut f: Vec<String> = std::fs::read_dir(&self.0).unwrap().flatten().map(|e| e.file_name().to_string_lossy().into_owned()).collect();
            f.sort();
            f
        }
    }
    impl Drop for Folder {
        fn drop(&mut self) {
            let _ = std::fs::remove_dir_all(&self.0);
        }
    }

    fn sites(base: &str) -> Sites {
        Sites { modrinth: client().unwrap(), curse: Some(Curse::test(&format!("{base}/v1"))) }
    }

    fn add(dir: &Path, sites: &Sites, id: &str, list: &mut Vec<InstalledMod>) -> Result<String> {
        tauri::async_runtime::block_on(install_one(dir, sites, "1.21.11", id, false, list, 0))
    }

    #[test]
    fn curseforge_is_searched() {
        let s = sites(&pretend(site));
        let hits = tauri::async_runtime::block_on(s.curse().unwrap().search("1.21.11", "a & b")).unwrap();
        // The one that may not be downloaded elsewhere is left out.
        assert_eq!(hits.iter().map(|h| h.project_id.as_str()).collect::<Vec<_>>(), ["cf:1", "cf:2"]);
        assert_eq!((hits[0].downloads, hits[0].icon.as_deref(), hits[1].icon.as_deref()), (1234, Some("https://media.forgecdn.net/a.png"), None));
    }

    #[test]
    fn a_mod_from_curseforge_brings_what_it_needs() {
        let (s, f, mut list) = (sites(&pretend(site)), Folder::new("needs"), vec![]);
        add(&f.0, &s, "cf:1", &mut list).unwrap();
        // The newest full release, not the newer beta.
        assert_eq!(f.files(), ["big-2026-02-01.jar", "library-2026-01-01.jar"]);
        assert_eq!((list[0].deps.clone(), list[0].auto, list[0].version.as_str()), (vec!["cf:2".to_string()], false, "big 2026-02-01"));
        assert!(list[1].auto);
    }

    #[test]
    fn the_same_mod_from_modrinth_is_enough() {
        let (s, f) = (sites(&pretend(site)), Folder::new("twin"));
        std::fs::write(f.0.join("lib-from-modrinth.jar"), jar("library")).unwrap();
        let there = InstalledMod { project_id: "P7dR8mSH".into(), title: "Library".into(), version: "1".into(), filename: "lib-from-modrinth.jar".into(), auto: true, deps: vec![], disabled: false, icon: None };
        let mut list = vec![there];
        add(&f.0, &s, "cf:1", &mut list).unwrap();
        assert_eq!(f.files(), ["big-2026-02-01.jar", "lib-from-modrinth.jar"]);
        // So it stays for as long as the new mod needs it.
        assert_eq!(list[1].deps, ["P7dR8mSH"]);
        assert!(add(&f.0, &s, "cf:2", &mut list).unwrap_err().downcast_ref::<Twice>().is_some());
        assert_eq!((f.files().len(), list.len()), (2, 2));
    }

    #[test]
    fn what_cant_be_had_says_why() {
        let (s, f, mut list) = (sites(&pretend(site)), Folder::new("cant"), vec![]);
        let mut why = |id: &str| add(&f.0, &s, id, &mut list).unwrap_err();
        assert!(why("cf:3").downcast_ref::<NoVersion>().is_some());
        assert!(why("cf:4").to_string().contains("only allows downloads on CurseForge's website"));
        assert!(format!("{:#}", why("cf:5")).contains("damaged"));
        assert!(why("cf:6").to_string().contains("unexpected address"));
        assert!(format!("{:#}", why("cf:7")).contains("couldn't download"));
        assert!(why("cf:../games").to_string().contains("unknown"));
        assert!(f.files().is_empty(), "{:?}", f.files());
        let none = Sites { curse: None, ..sites("http://127.0.0.1:1") };
        assert!(add(&f.0, &none, "cf:1", &mut vec![]).unwrap_err().to_string().contains("needs your key"));
    }

    #[test]
    fn a_wrong_key_is_named() {
        let s = sites(&pretend(|_, _| (403, vec![])));
        let e = tauri::async_runtime::block_on(s.curse().unwrap().search("1.21.11", "")).err().unwrap();
        assert_eq!(e.to_string(), "CurseForge didn't accept your key.");
    }

    /// Needs the internet: cargo test -- --ignored
    #[test]
    #[ignore]
    fn modrinth_still_works() {
        let (s, f, mut list) = (sites("http://127.0.0.1:1"), Folder::new("modrinth"), vec![]);
        add(&f.0, &s, "modmenu", &mut list).unwrap();
        println!("{:?} {:?}", f.files(), list.iter().map(|m| (&m.title, &m.version, m.auto, &m.deps)).collect::<Vec<_>>());
        assert!(list.len() > 1 && list[0].title == "Mod Menu" && !list[0].deps.is_empty());
        assert_eq!(f.files().len(), list.len());
    }
}
