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

/// What Nox can add to a profile. Each has its own folder in there.
#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Default, Debug)]
#[serde(rename_all = "lowercase")]
pub enum Kind {
    #[default]
    Mod,
    Resourcepack,
    Shader,
}

impl Kind {
    fn folder(self) -> &'static str {
        match self {
            Kind::Mod => "mods",
            Kind::Resourcepack => "resourcepacks",
            Kind::Shader => "shaderpacks",
        }
    }

    /// What its files are made for, in Modrinth's words.
    fn loader(self) -> &'static str {
        match self {
            Kind::Mod => "fabric",
            Kind::Resourcepack => "minecraft",
            Kind::Shader => "iris",
        }
    }

    fn named(project_type: &Value) -> Option<Kind> {
        serde_json::from_value(project_type.clone()).ok()
    }
}

/// Iris on Modrinth: shaders do nothing without it.
const IRIS: &str = "YL57xq9U";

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
    #[serde(default)]
    pub kind: Kind,
}

/// Only icons from Modrinth's own image server are passed to the screen.
fn modrinth_icon(v: &Value) -> Option<String> {
    v.as_str().filter(|u| u.starts_with("https://cdn.modrinth.com/")).map(str::to_string)
}

impl InstalledMod {
    /// Where the file is right now, from the profile's folder.
    fn place(&self) -> PathBuf {
        Path::new(self.kind.folder()).join(if self.disabled { format!("{}.disabled", self.filename) } else { self.filename.clone() })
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
    pub kind: Kind,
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

/// A part of a site's list, and where the next one starts if there's more.
#[derive(Serialize)]
pub struct Hits {
    pub hits: Vec<ModHit>,
    pub next: Option<u64>,
}

fn mods_dir(app: &AppHandle, id: &str) -> Result<PathBuf> {
    Ok(profiles::folder(app, id)?.join(Kind::Mod.folder()))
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

/// A mod's file name a site gave us, kept to a plain name inside the mods folder.
pub fn safe_filename(name: &str) -> Result<String> {
    safe_name(name, ".jar")
}

fn safe_name(name: &str, end: &str) -> Result<String> {
    let ok = !name.is_empty()
        && name.len() <= 200
        && name.ends_with(end)
        && !name.contains(['/', '\\', ':'])
        && !name.starts_with('.');
    if ok { Ok(name.to_string()) } else { Err(anyhow!("the site sent an unexpected file name")) }
}

async fn get_json(c: &reqwest::Client, url: &str, query: &[(&str, String)]) -> Result<Value> {
    let url = reqwest::Url::parse_with_params(url, query.iter().map(|(k, v)| (*k, v.as_str())))?;
    Ok(c.get(url).send().await?.error_for_status()?.json().await?)
}

/// The newest file of a mod that fits this game version, preferring full releases.
pub async fn best_version(c: &reqwest::Client, project: &str, game: &str) -> Result<Option<Value>> {
    best_of(c, project, game, Kind::Mod).await
}

async fn best_of(c: &reqwest::Client, project: &str, game: &str, kind: Kind) -> Result<Option<Value>> {
    let versions = get_json(
        c,
        &format!("{API}/project/{project}/version"),
        &[("loaders", format!(r#"["{}"]"#, kind.loader())), ("game_versions", format!(r#"["{game}"]"#))],
    )
    .await?;
    let list = versions.as_array().cloned().unwrap_or_default();
    Ok(list.iter().find(|v| v["version_type"] == "release").or_else(|| list.first()).cloned())
}

async fn on_modrinth(c: &reqwest::Client, project: &str, game: &str) -> Result<Found> {
    let info = get_json(c, &format!("{API}/project/{project}"), &[]).await?;
    let title = info["title"].as_str().unwrap_or(project).to_string();
    let project_id = info["id"].as_str().unwrap_or(project).to_string();
    let Some(kind) = Kind::named(&info["project_type"]) else { bail!("Nox can't add {title}: it isn't a mod, resource pack or shader.") };
    let Some(ver) = best_of(c, &project_id, game, kind).await? else {
        return Err(NoVersion(format!("{title} has no version for Minecraft {game}{}.", if kind == Kind::Mod { " with Fabric" } else { "" })).into());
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
            .chain((kind == Kind::Shader).then(|| IRIS.to_string()))
            .collect(),
        icon: modrinth_icon(&info["icon_url"]),
        kind,
    })
}

/// What a mod calls itself, which is the same on both sites.
fn own_id(jar: &Path) -> Option<String> {
    perf::about(jar)?["id"].as_str().map(str::to_string)
}

/// Returns the project that's in the list for it now: another one if the same mod is already there from the other site.
/// `root` is the profile's folder.
async fn install_one(root: &Path, sites: &Sites, game: &str, project: &str, auto: bool, list: &mut Vec<InstalledMod>, depth: u8) -> Result<String> {
    if depth > 8 || list.iter().any(|m| m.project_id == project) {
        return Ok(project.to_string());
    }
    let found = sites.find(project, game).await?;
    if list.iter().any(|m| m.project_id == found.project_id) {
        return Ok(found.project_id);
    }
    let kind = found.kind;
    let filename = safe_name(&found.filename, if kind == Kind::Mod { ".jar" } else { ".zip" })?;
    let path = root.join(kind.folder()).join(&filename);
    let twin = |list: &[InstalledMod], same: &dyn Fn(&InstalledMod) -> bool| list.iter().find(|m| !m.disabled && m.kind == kind && same(m)).map(|m| m.project_id.clone());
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
            there = twin(list, &|m| own_id(&root.join(m.place())).as_ref() == Some(&id));
        }
        if there.is_some() && new {
            let _ = std::fs::remove_file(&path);
        }
    }
    if let Some(other) = there {
        return if auto { Ok(other) } else { Err(Twice(found.title).into()) };
    }

    let project_id = found.project_id;
    list.push(InstalledMod { project_id: project_id.clone(), title: found.title, version: found.version, filename, auto, deps: vec![], disabled: false, icon: found.icon, kind });
    for need in found.needs {
        let got = Box::pin(install_one(root, sites, game, &need, true, list, depth + 1)).await?;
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
        let _ = std::fs::remove_file(profiles::folder(app, id)?.join(m.place()));
    }
}

fn err(e: anyhow::Error) -> String {
    format!("{e:#}")
}

// ---- commands ---------------------------------------------------------------

#[tauri::command]
pub async fn mods_search(app: AppHandle, profile_id: String, query: String, site: String, kind: Kind, from: u64) -> Result<Hits, String> {
    let p = fabric_profile(&app, &profile_id).map_err(err)?;
    let q = query.trim().chars().take(100).collect::<String>();
    // What the Performance switch already adds isn't offered again.
    let theirs = async { if kind == Kind::Mod && p.performance { perf::added(&app, &p.version).await } else { vec![] } };
    let found = async {
        if site == "curseforge" {
            return Sites::open()?.curse()?.search(&p.version, &q, from).await;
        }
        on_modrinth_list(&client()?, &p.version, &q, kind, from).await.context("Couldn't reach Modrinth")
    };
    let (theirs, found) = futures_util::future::join(theirs, found).await;
    let mut found = found.map_err(err)?;
    found.hits.retain(|h| !theirs.iter().any(|t| t.is(&h.project_id, &h.title)));
    Ok(found)
}

async fn on_modrinth_list(c: &reqwest::Client, game: &str, query: &str, kind: Kind, from: u64) -> Result<Hits> {
    let kinds = match kind {
        Kind::Mod => "mod",
        Kind::Resourcepack => "resourcepack",
        Kind::Shader => "shader",
    };
    let facets = format!(r#"[["project_type:{kinds}"],["categories:{}"],["versions:{game}"]]"#, kind.loader());
    let index = if query.is_empty() { "downloads" } else { "relevance" };
    let res = get_json(c, &format!("{API}/search"), &[("query", query.into()), ("facets", facets), ("index", index.into()), ("limit", "50".into()), ("offset", from.to_string())]).await?;
    let hits: Vec<ModHit> = res["hits"]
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
        .collect();
    let next = from + hits.len() as u64;
    Ok(Hits { next: (!hits.is_empty() && next < res["total_hits"].as_u64().unwrap_or(0)).then_some(next), hits })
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
    let root = profiles::folder(&app, &p.id).map_err(err)?;
    let mut list = read_list(&app, &p.id).map_err(err)?;
    // A switched-off mod gets another try: forget it and install it fresh.
    if let Some(pos) = list.iter().position(|m| m.project_id == project_id && m.disabled) {
        let m = list.remove(pos);
        let _ = std::fs::remove_file(root.join(m.place()));
    }
    // Picking a mod that was only added automatically makes it the player's own.
    if let Some(m) = list.iter_mut().find(|m| m.project_id == project_id) {
        m.auto = false;
    } else {
        let before = list.len();
        let result = install_one(&root, &sites, &p.version, &project_id, false, &mut list, 0).await;
        if let Err(e) = result {
            // Undo the partly installed files so nothing half-finished is left.
            for m in list.drain(before..) {
                let _ = std::fs::remove_file(root.join(m.place()));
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
        let _ = std::fs::remove_file(profiles::folder(&app, &profile_id).map_err(err)?.join(m.place()));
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
/// Resource packs and shaders can't stop the game from starting, so they just stay.
#[tauri::command]
pub async fn mods_update(app: AppHandle, profile_id: String) -> Result<ModsUpdate, String> {
    let _g = LOCK.lock().await;
    let p = fabric_profile(&app, &profile_id).map_err(err)?;
    let sites = Sites::open().map_err(err)?;
    let root = profiles::folder(&app, &p.id).map_err(err)?;
    let old = read_list(&app, &p.id).map_err(err)?;
    let done = update_all(&root, &sites, &p.version, &old).await.map_err(|e| format!("Couldn't update the mods: {}", err(e)))?;
    write_list(&app, &p.id, &done.mods).map_err(err)?;
    Ok(done)
}

async fn update_all(root: &Path, sites: &Sites, game: &str, old: &[InstalledMod]) -> Result<ModsUpdate> {
    let old_files: HashSet<PathBuf> = old.iter().map(InstalledMod::place).collect();

    let mut new: Vec<InstalledMod> = vec![];
    let mut off: Vec<InstalledMod> = vec![];
    let mut missing = vec![];
    for m in old.iter().filter(|m| !m.auto) {
        let before = new.len();
        match install_one(root, sites, game, &m.project_id, false, &mut new, 0).await {
            Ok(_) => {}
            // It came along with another mod, from the other site: that one is enough.
            Err(e) if e.downcast_ref::<Twice>().is_some() => new.truncate(before),
            Err(e) if e.downcast_ref::<NoVersion>().is_some() => {
                new.truncate(before);
                if m.kind != Kind::Mod {
                    new.push(InstalledMod { auto: false, deps: vec![], ..m.clone() });
                    continue;
                }
                missing.push(m.title.clone());
                off.push(InstalledMod { auto: false, deps: vec![], disabled: true, ..m.clone() });
            }
            Err(e) => {
                // A site unreachable or similar: leave everything as it was.
                for n in &new {
                    if !old_files.contains(&n.place()) {
                        let _ = std::fs::remove_file(root.join(n.place()));
                    }
                }
                return Err(e);
            }
        }
    }

    // Switch off the mods that don't fit, then delete old files nothing uses now.
    let mut used: HashSet<PathBuf> = new.iter().map(InstalledMod::place).collect();
    for m in &off {
        let from = old.iter().find(|o| o.project_id == m.project_id).map(InstalledMod::place).unwrap_or_default();
        if !used.contains(&from) {
            let _ = std::fs::rename(root.join(&from), root.join(m.place()));
        }
        used.insert(m.place());
    }
    for f in old_files.difference(&used) {
        let _ = std::fs::remove_file(root.join(f));
    }
    new.extend(off);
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
                let all = json!([about_mod(1, "Big"), about_mod(4, "Closed"), about_mod(2, "Library")]);
                (200, json!({ "data": if p.contains("index=3") { json!([]) } else { all }, "pagination": { "totalCount": if p.contains("index=0") { 90 } else { 3 } } }).to_string().into_bytes())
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
            std::fs::create_dir_all(p.join("mods")).unwrap();
            Folder(p)
        }
        fn files(&self) -> Vec<String> {
            self.inside("mods")
        }
        fn inside(&self, folder: &str) -> Vec<String> {
            let mut f: Vec<String> = std::fs::read_dir(self.0.join(folder)).unwrap().flatten().map(|e| e.file_name().to_string_lossy().into_owned()).collect();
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
        let hits = tauri::async_runtime::block_on(s.curse().unwrap().search("1.21.11", "a & b", 0)).unwrap();
        // Counted with the one that's left out.
        assert_eq!(hits.next, Some(3));
        assert!(tauri::async_runtime::block_on(s.curse().unwrap().search("1.21.11", "a & b", 3)).unwrap().next.is_none());
        let hits = hits.hits;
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
        std::fs::write(f.0.join("mods/lib-from-modrinth.jar"), jar("library")).unwrap();
        let there = InstalledMod { project_id: "P7dR8mSH".into(), title: "Library".into(), version: "1".into(), filename: "lib-from-modrinth.jar".into(), auto: true, deps: vec![], disabled: false, icon: None, kind: Kind::Mod };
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
        let e = tauri::async_runtime::block_on(s.curse().unwrap().search("1.21.11", "", 0)).err().unwrap();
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

    /// A shader brings Iris, a pack only itself. After going to a version they weren't made for, they stay.
    #[test]
    #[ignore]
    fn packs_and_shaders_from_modrinth() {
        let (s, f, mut list) = (sites("http://127.0.0.1:1"), Folder::new("packs"), vec![]);
        add(&f.0, &s, "complementary-reimagined", &mut list).unwrap();
        assert!(list[0].kind == Kind::Shader && list[0].deps == [IRIS] && list.iter().any(|m| m.project_id == IRIS && m.auto && m.kind == Kind::Mod));
        add(&f.0, &s, "better-leaves", &mut list).unwrap();
        assert!(list.last().unwrap().kind == Kind::Resourcepack);
        println!("{:?} {:?} {:?}", f.files(), f.inside("shaderpacks"), f.inside("resourcepacks"));
        assert_eq!((f.inside("shaderpacks").len(), f.inside("resourcepacks").len()), (1, 1));
        let saved: Vec<InstalledMod> = serde_json::from_str(&serde_json::to_string(&list).unwrap()).unwrap();
        let done = tauri::async_runtime::block_on(update_all(&f.0, &s, "1.14", &saved)).unwrap();
        println!("{:?} {:?} missing {:?}", f.files(), done.mods.iter().map(|m| &m.title).collect::<Vec<_>>(), done.missing);
        assert!(done.missing.is_empty() && f.files().is_empty());
        assert_eq!((done.mods.len(), f.inside("shaderpacks").len(), f.inside("resourcepacks").len()), (2, 1, 1));
    }

    #[test]
    #[ignore]
    fn all_of_modrinth_can_be_reached() {
        let c = client().unwrap();
        let page = |kind, from| tauri::async_runtime::block_on(on_modrinth_list(&c, "1.21.11", "", kind, from)).unwrap();
        for kind in [Kind::Mod, Kind::Resourcepack, Kind::Shader] {
            let (a, b) = (page(kind, 0), page(kind, 50));
            assert_eq!((a.hits.len(), a.next, b.next), (50, Some(50), Some(100)));
            assert!(a.hits.iter().filter(|h| b.hits.iter().any(|o| o.project_id == h.project_id)).count() < 5);
            println!("{kind:?}: {} … {}", a.hits[0].title, b.hits[49].title);
        }
        let far = page(Kind::Mod, 15000);
        println!("far: {} ({})", far.hits[0].title, far.hits[0].downloads);
        assert!(page(Kind::Mod, 900_000).next.is_none());
    }

    #[test]
    fn lists_from_before_still_work() {
        let old = r#"[{"projectId":"a","title":"A","version":"1","filename":"a.jar","auto":false,"deps":[]}]"#;
        let list: Vec<InstalledMod> = serde_json::from_str(old).unwrap();
        assert!(list[0].kind == Kind::Mod && list[0].place() == Path::new("mods").join("a.jar"));
    }
}
