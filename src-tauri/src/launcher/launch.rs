//! Putting it together: download what a version needs, then start the game.

use super::{fabric, java, mojang, net, system};
use crate::{auth, ingame, perf, profiles};
use anyhow::{anyhow, bail, Context, Result};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use tauri::{AppHandle, Emitter, Manager};

#[derive(Default)]
pub struct GameState {
    child: Arc<Mutex<Option<Child>>>,
    busy: Mutex<bool>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LaunchRequest {
    pub profile_id: String,
    /// Development builds only: play as an offline test player.
    #[serde(default)]
    pub offline: bool,
}

#[derive(Serialize, Clone)]
pub struct Progress {
    pub pct: u32,
    pub text: String,
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct Exited {
    pub code: Option<i32>,
    pub log: String,
}

fn emit(app: &AppHandle, pct: u32, text: &str) {
    let _ = app.emit("launch-progress", Progress { pct, text: text.to_string() });
}

/// Progress for one stage, mapped onto the overall bar between `from` and `to` percent.
fn stage<'a>(app: &'a AppHandle, from: u32, to: u32, text: &'a str) -> impl Fn(usize, usize) + Sync + 'a {
    let last = Mutex::new(u32::MAX);
    move |done, total| {
        let pct = if total == 0 { to } else { from + ((to - from) as usize * done / total) as u32 };
        let mut l = last.lock().unwrap();
        if *l != pct {
            *l = pct;
            emit(app, pct, text);
        }
    }
}

fn valid_profile_id(id: &str) -> bool {
    !id.is_empty() && id.len() <= 64 && id.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
}

/// Unpacks the Windows DLLs that LWJGL (the game's graphics/sound library) needs.
fn extract_natives(jars: &[PathBuf], dir: &Path) -> Result<()> {
    let _ = std::fs::remove_dir_all(dir);
    std::fs::create_dir_all(dir)?;
    for jar in jars {
        let file = std::fs::File::open(jar).with_context(|| format!("missing {}", jar.display()))?;
        let mut zip = zip::ZipArchive::new(file)?;
        for i in 0..zip.len() {
            let mut entry = zip.by_index(i)?;
            let name = entry.name()?.to_string();
            if !name.to_ascii_lowercase().ends_with(".dll") || name.starts_with("META-INF") {
                continue;
            }
            let Some(file_name) = Path::new(&name).file_name() else { continue };
            let mut out = std::fs::File::create(dir.join(file_name))?;
            std::io::copy(&mut entry, &mut out)?;
        }
    }
    Ok(())
}

/// The number Minecraft gives its settings format, from the game file itself.
/// Older games don't have it.
fn settings_version(client_jar: &Path) -> Option<u64> {
    let mut zip = zip::ZipArchive::new(std::fs::File::open(client_jar).ok()?).ok()?;
    let info: Value = serde_json::from_reader(zip.by_name("version.json").ok()?).ok()?;
    info["world_version"].as_u64()
}

/// The first settings of a new profile, made for PvP and high FPS. A game
/// skips the ones it doesn't know.
fn starter_settings(version: Option<u64>, minor: u32, nox_mod: bool) -> String {
    let mut out = version.map(|v| format!("version:{v}\n")).unwrap_or_default();
    // Clouds got quotes in 1.19.
    let clouds = if minor >= 19 { "\"false\"" } else { "false" };
    // Nox's mod hides scenery particles and keeps every hit. Without it, "decreased" is the closest.
    let particles = if nox_mod { 0 } else { 1 };
    for (key, value) in [
        ("fullscreen", "true"),
        ("exclusiveFullscreen", "false"),
        ("narrator", "0"),
        ("onboardAccessibility", "false"),
        ("soundCategory_master", "0.2"),
        ("soundCategory_music", "0.0"),
        ("fovEffectScale", "0.0"),
        ("bobView", "false"),
        ("particles", &particles.to_string()),
        ("enableVsync", "false"),
        ("maxFps", "260"),
        ("graphicsPreset", "\"custom\""),
        // Measured: 8 chunks instead of 10 gives 5% more FPS, no clouds 3.5%, no vignette 3%.
        ("renderDistance", "8"),
        ("renderClouds", clouds),
        ("entityShadows", "false"),
        ("vignette", "false"),
        ("chunkSectionFadeInTime", "0.0"),
    ] {
        out += &format!("{key}:{value}\n");
    }
    out
}

/// Newer Sodium versions switch windowed full screen off once, on a profile's first start. This puts it back.
fn windowed_again(options: &str) -> String {
    options.replace("exclusiveFullscreen:true", "exclusiveFullscreen:false")
}

/// Writes a new profile's settings. A profile that already has some is left alone.
fn starter_options(game_dir: &Path, client_jar: &Path, game: &str, nox_mod: bool) -> Result<()> {
    let path = game_dir.join("options.txt");
    // Only there between a new profile's first and second start.
    let first = game_dir.join("nox-first-start");
    if !path.exists() {
        // 1.21.11 → 21; the newer 26.4.1 → 26.
        let mut parts = game.split('.').map(|p| p.parse().unwrap_or(0));
        let minor = match parts.next() {
            Some(1) => parts.next().unwrap_or(0),
            Some(year) => year,
            None => 0,
        };
        std::fs::write(&path, starter_settings(settings_version(client_jar), minor, nox_mod))?;
        std::fs::write(first, "")?;
    } else if first.exists() {
        std::fs::write(&path, windowed_again(&std::fs::read_to_string(&path)?))?;
        std::fs::remove_file(first)?;
    }
    Ok(())
}

fn offline_uuid(name: &str) -> String {
    net::sha1_hex(format!("OfflinePlayer:{name}").as_bytes())[..32].to_string()
}

async fn prepare_and_start(app: &AppHandle, req: &LaunchRequest) -> Result<Child> {
    if !valid_profile_id(&req.profile_id) {
        bail!("That profile name can't be used as a folder.");
    }
    if req.offline && !cfg!(debug_assertions) {
        bail!("Playing without signing in isn't available.");
    }
    let root = system::data_dir(app)?;
    let c = net::client()?;
    let profile = profiles::get(app, &req.profile_id)?;
    let use_fabric = profile.loader == "Fabric";

    // 1. Who is playing
    emit(app, 1, "Signing in");
    let (name, uuid, token, user_type) = if req.offline {
        let name = "NoxTester".to_string();
        let uuid = offline_uuid(&name);
        (name, uuid, "0".to_string(), "legacy")
    } else {
        let s = auth::session(app).await?;
        (s.account.name, s.account.uuid, s.access_token, "msa")
    };

    // 2. Which version
    emit(app, 3, "Reading version info");
    let manifest: Value = net::json_cached(&c, mojang::MANIFEST_URL, &root.join("versions/version_manifest_v2.json")).await?;
    let entry = manifest["versions"]
        .as_array()
        .and_then(|v| v.iter().find(|e| e["id"] == profile.version.as_str()))
        .ok_or_else(|| anyhow!("Minecraft {} doesn't exist", profile.version))?;
    let id = profile.version.as_str();
    let version_dir = root.join("versions").join(id);
    let version: Value = net::json_cached(&c, entry["url"].as_str().unwrap_or_default(), &version_dir.join(format!("{id}.json"))).await?;

    // 3. Java
    let component = version.pointer("/javaVersion/component").and_then(Value::as_str).unwrap_or("jre-legacy");
    let java_note = format!("Getting Java {}", version.pointer("/javaVersion/majorVersion").and_then(Value::as_u64).unwrap_or(8));
    let javaw = java::ensure(&c, &root, component, &stage(app, 5, 30, &java_note)).await?;

    // 4. Game files: the game itself, libraries and the logging config
    let lib_dir = root.join("libraries");
    let fab = if use_fabric {
        emit(app, 30, "Getting Fabric");
        Some(fabric::prepare(&c, &root, id).await?)
    } else {
        None
    };
    let speed_mods = if use_fabric && profile.performance {
        emit(app, 30, "Getting speed mods");
        perf::prepare(app, id).await
    } else {
        vec![]
    };
    let bar = if use_fabric { ingame::prepare(app, id).await } else { vec![] };
    let skip = fab.as_ref().map(|f| f.keys.clone()).unwrap_or_default();
    let libs = mojang::libraries(&version, &lib_dir, &skip);
    let client_jar = version_dir.join(format!("{id}.jar"));
    let mut files = libs.downloads.clone();
    if let Some(f) = &fab {
        files.extend(f.downloads.iter().cloned());
    }
    files.push(net::Download {
        url: version.pointer("/downloads/client/url").and_then(Value::as_str).ok_or_else(|| anyhow!("no game download"))?.to_string(),
        path: client_jar.clone(),
        sha1: version.pointer("/downloads/client/sha1").and_then(Value::as_str).map(str::to_string),
        size: version.pointer("/downloads/client/size").and_then(Value::as_u64),
    });
    let mut log_arg = None;
    if let Some(cfg) = version.pointer("/logging/client") {
        if let (Some(fid), Some(url)) = (cfg.pointer("/file/id").and_then(Value::as_str), cfg.pointer("/file/url").and_then(Value::as_str)) {
            let path = root.join("assets/log_configs").join(fid);
            files.push(net::Download {
                url: url.to_string(),
                path: path.clone(),
                sha1: cfg.pointer("/file/sha1").and_then(Value::as_str).map(str::to_string),
                size: cfg.pointer("/file/size").and_then(Value::as_u64),
            });
            log_arg = cfg["argument"].as_str().map(|a| a.replace("${path}", &path.to_string_lossy()));
        }
    }
    net::fetch_all(&c, files, &stage(app, 30, 55, "Downloading the game")).await?;

    // 5. Assets: sounds, languages, textures
    let index_id = version.pointer("/assetIndex/id").and_then(Value::as_str).unwrap_or(id).to_string();
    let index_path = root.join("assets/indexes").join(format!("{index_id}.json"));
    net::fetch_all(
        &c,
        vec![net::Download {
            url: version.pointer("/assetIndex/url").and_then(Value::as_str).unwrap_or_default().to_string(),
            path: index_path.clone(),
            sha1: version.pointer("/assetIndex/sha1").and_then(Value::as_str).map(str::to_string),
            size: version.pointer("/assetIndex/size").and_then(Value::as_u64),
        }],
        &|_, _| {},
    )
    .await?;
    let index: Value = serde_json::from_str(&std::fs::read_to_string(&index_path)?)?;
    let assets_dir = root.join("assets");
    net::fetch_all(&c, mojang::asset_downloads(&index, &assets_dir.join("objects")), &stage(app, 55, 95, "Downloading sounds and textures")).await?;

    // 6. Start
    emit(app, 96, "Starting Minecraft");
    let natives_dir = root.join("natives").join(id);
    let natives = libs.natives.clone();
    let nd = natives_dir.clone();
    tauri::async_runtime::spawn_blocking(move || extract_natives(&natives, &nd)).await??;

    let game_dir = root.join("profiles").join(&req.profile_id);
    std::fs::create_dir_all(&game_dir)?;
    starter_options(&game_dir, &client_jar, id, !bar.is_empty())?;
    let fabric_cp = fab.as_ref().map(|f| f.classpath.clone()).unwrap_or_default();
    let mut classpath: Vec<String> = fabric_cp.iter().chain(libs.classpath.iter()).map(|p| p.to_string_lossy().into_owned()).collect();
    classpath.push(client_jar.to_string_lossy().into_owned());

    let vars: Vec<(&str, String)> = vec![
        ("auth_player_name", name),
        ("version_name", id.to_string()),
        ("game_directory", game_dir.to_string_lossy().into_owned()),
        ("assets_root", assets_dir.to_string_lossy().into_owned()),
        ("game_assets", assets_dir.to_string_lossy().into_owned()),
        ("assets_index_name", index_id),
        ("auth_uuid", uuid),
        ("auth_access_token", token.clone()),
        ("auth_session", token),
        ("clientid", auth::CLIENT_ID.to_string()),
        ("auth_xuid", "0".to_string()),
        ("user_type", user_type.to_string()),
        ("user_properties", "{}".to_string()),
        ("version_type", version["type"].as_str().unwrap_or("release").to_string()),
        ("natives_directory", natives_dir.to_string_lossy().into_owned()),
        ("launcher_name", "nox".to_string()),
        ("launcher_version", env!("CARGO_PKG_VERSION").to_string()),
        ("classpath", classpath.join(";")),
        ("classpath_separator", ";".to_string()),
        ("library_directory", lib_dir.to_string_lossy().into_owned()),
    ];

    let mut args = system::jvm_flags(system::memory_plan().game_gb);
    if let Some(a) = log_arg {
        args.push(a);
    }
    if !bar.is_empty() {
        args.push(ingame::settings_arg(app)?);
    }
    let extra_mods: Vec<&PathBuf> = speed_mods.iter().chain(&bar).collect();
    if !extra_mods.is_empty() {
        // Fabric reads extra mods from a list file: one path per line.
        let list = game_dir.join("nox-speed-mods.txt");
        std::fs::write(&list, extra_mods.iter().map(|p| p.to_string_lossy()).collect::<Vec<_>>().join("\n"))?;
        args.push(format!("-Dfabric.addMods=@{}", list.to_string_lossy()));
    }
    let (mut jvm, mut game) = if version.get("arguments").is_some() {
        (mojang::arguments(version.pointer("/arguments/jvm")), mojang::arguments(version.pointer("/arguments/game")))
    } else {
        // Very old format: one string of game arguments.
        (
            vec!["-Djava.library.path=${natives_directory}".into(), "-cp".into(), "${classpath}".into()],
            version["minecraftArguments"].as_str().unwrap_or_default().split_whitespace().map(str::to_string).collect(),
        )
    };
    let mut main_class = version["mainClass"].as_str().ok_or_else(|| anyhow!("version has no main class"))?.to_string();
    if let Some(f) = &fab {
        jvm.extend(f.jvm.iter().cloned());
        game.extend(f.game.iter().cloned());
        main_class = f.main_class.clone();
    }
    args.extend(jvm.iter().map(|a| mojang::fill(a, &vars)));
    args.push(main_class);
    args.extend(game.iter().map(|a| mojang::fill(a, &vars)));

    let log_path = game_dir.join("nox-launch.log");
    let log = std::fs::File::create(&log_path)?;
    let child = Command::new(&javaw)
        .args(&args)
        .current_dir(&game_dir)
        .stdin(Stdio::null())
        .stdout(log.try_clone()?)
        .stderr(log)
        .spawn()
        .context("couldn't start Java")?;
    Ok(child)
}

/// Watches the running game and reports when it closes.
fn watch(app: AppHandle, slot: Arc<Mutex<Option<Child>>>, log: PathBuf) {
    std::thread::spawn(move || loop {
        std::thread::sleep(Duration::from_millis(500));
        let mut guard = slot.lock().unwrap();
        let Some(child) = guard.as_mut() else { break };
        if let Ok(Some(status)) = child.try_wait() {
            *guard = None;
            let _ = app.emit("game-exited", Exited { code: status.code(), log: log.to_string_lossy().into_owned() });
            break;
        }
    });
}

// ---- commands ---------------------------------------------------------------

#[tauri::command]
pub async fn launch(app: AppHandle, state: tauri::State<'_, GameState>, req: LaunchRequest) -> Result<(), String> {
    {
        let mut busy = state.busy.lock().unwrap();
        if *busy || state.child.lock().unwrap().is_some() {
            return Err("Minecraft is already starting or running.".into());
        }
        *busy = true;
    }
    let result = prepare_and_start(&app, &req).await;
    *state.busy.lock().unwrap() = false;
    let child = result.map_err(|e| format!("{e:#}"))?;
    *state.child.lock().unwrap() = Some(child);
    let log = app.path().app_data_dir().map(|r| r.join("profiles").join(&req.profile_id).join("nox-launch.log")).unwrap_or_default();
    watch(app.clone(), state.child.clone(), log);
    emit(&app, 100, "Running");
    Ok(())
}

#[tauri::command]
pub fn stop_game(state: tauri::State<'_, GameState>) {
    if let Some(child) = state.child.lock().unwrap().as_mut() {
        let _ = child.kill();
    }
}

#[tauri::command]
pub fn memory_plan() -> system::MemoryPlan {
    system::memory_plan()
}

/// True in development builds (`npm run tauri dev`), where offline test play is allowed.
#[tauri::command]
pub fn dev_build() -> bool {
    cfg!(debug_assertions)
}

#[cfg(test)]
mod tests {
    use super::{starter_options, starter_settings};

    #[test]
    fn starter_settings_fit_the_version() {
        let with_mod = starter_settings(Some(4671), 21, true);
        assert!(with_mod.starts_with("version:4671\n"));
        for line in ["fullscreen:true", "narrator:0", "soundCategory_master:0.2", "soundCategory_music:0.0", "bobView:false", "particles:0", "renderClouds:\"false\""] {
            assert!(with_mod.lines().any(|l| l == line), "{line}");
        }
        let old = starter_settings(None, 18, false);
        assert!(!old.contains("version:"));
        assert!(old.contains("\nrenderClouds:false\n") && old.contains("\nparticles:1\n"));
    }

    #[test]
    fn only_the_second_start_goes_back_to_windowed() {
        let dir = std::env::temp_dir().join(format!("nox-starter-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let options = dir.join("options.txt");
        let start = || {
            starter_options(&dir, &dir.join("no.jar"), "26.4.1", false).unwrap();
            std::fs::read_to_string(&options).unwrap()
        };
        assert!(start().contains("exclusiveFullscreen:false"));
        std::fs::write(&options, "exclusiveFullscreen:true\nfov:0.5\n").unwrap();
        assert_eq!(start(), "exclusiveFullscreen:false\nfov:0.5\n");
        // From now on it's the player's choice.
        std::fs::write(&options, "exclusiveFullscreen:true\n").unwrap();
        assert_eq!(start(), "exclusiveFullscreen:true\n");
        std::fs::remove_dir_all(&dir).unwrap();
    }
}