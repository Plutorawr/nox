//! Putting it together: download what a version needs, then start the game.

use super::{fabric, java, mojang, net, system, window};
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

/// Newer games have windowed full screen themselves; it shows in their texts.
fn has_windowed_fullscreen(client_jar: &Path) -> bool {
    let read = || -> Option<Value> {
        let mut zip = zip::ZipArchive::new(std::fs::File::open(client_jar).ok()?).ok()?;
        serde_json::from_reader(zip.by_name("assets/minecraft/lang/en_us.json").ok()?).ok()
    };
    read().is_some_and(|texts| texts.get("options.exclusiveFullscreen").is_some())
}

fn has_sodium(speed_mods: &[PathBuf], game_dir: &Path) -> bool {
    let sodium = |p: &Path| p.file_name().is_some_and(|n| n.to_string_lossy().to_ascii_lowercase().starts_with("sodium-fabric"));
    let own = std::fs::read_dir(game_dir.join("mods")).into_iter().flatten().flatten();
    speed_mods.iter().any(|p| sodium(p)) || own.into_iter().any(|e| sodium(&e.path()))
}

/// Settings only a new profile gets. After that they're the player's choice.
const STARTER: [(&str, &str); 5] = [
    ("narrator", "0"),
    ("onboardAccessibility", "false"),
    ("soundCategory_master", "0.2"),
    ("fovEffectScale", "0.0"),
    ("bobView", "false"),
];
const MAX_VIEW: u32 = 8;

/// Settings every start gets, whatever the player changed: Minecraft's "Fast"
/// graphics and less, for the highest FPS. A game skips the ones it doesn't know,
/// so old and new names are all here.
fn always_settings(minor: u32, nox_mod: bool, fullscreen: bool, view: Option<u32>) -> Vec<(&'static str, String)> {
    let mut out: Vec<(&str, String)> = [
        ("exclusiveFullscreen", "false"),
        ("enableVsync", "false"),
        // The slider's end: unlimited.
        ("maxFps", "260"),
        // Otherwise the game drops to 30 FPS after a minute without input.
        ("inactivityFpsLimit", "\"minimized\""),
        ("soundCategory_music", "0.0"),
        // "Fast" itself brings clouds back and hides players sooner, so its parts are set one by one.
        ("graphicsPreset", "\"custom\""),
        ("graphicsMode", "0"),
        ("fancyGraphics", "false"),
        ("ao", "false"),
        ("biomeBlendRadius", "1"),
        ("cutoutLeaves", "false"),
        ("entityShadows", "false"),
        ("improvedFog", "false"),
        ("improvedTransparency", "false"),
        ("maxAnisotropyBit", "1"),
        ("menuBackgroundBlurriness", "0"),
        ("mipmapLevels", "2"),
        ("prioritizeChunkUpdates", "0"),
        ("textureFiltering", "0"),
        ("weatherRadius", "5"),
        ("vignette", "false"),
        ("chunkSectionFadeInTime", "0.0"),
        // Clouds got quotes in 1.19.
        ("renderClouds", if minor >= 19 { "\"false\"" } else { "false" }),
        // Nox's mod hides scenery particles and keeps every hit. Without it, "decreased" is the closest.
        ("particles", if nox_mod { "0" } else { "1" }),
    ]
    .map(|(key, value)| (key, value.to_string()))
    .into();
    out.push(("fullscreen", fullscreen.to_string()));
    out.push(("renderDistance", view.unwrap_or(MAX_VIEW).min(MAX_VIEW).to_string()));
    out
}

/// Changes these settings and leaves every other line as it is, byte for byte.
fn change_settings(old: &[u8], changes: &[(&str, String)]) -> Vec<u8> {
    let key = |line: &[u8]| line.split(|b| *b == b':').next().unwrap_or_default().to_vec();
    let mut out = vec![];
    for line in old.split(|b| *b == b'\n').map(|l| l.strip_suffix(b"\r").unwrap_or(l)).filter(|l| !l.is_empty()) {
        if !changes.iter().any(|(k, _)| k.as_bytes() == key(line)) {
            out.extend_from_slice(line);
            out.push(b'\n');
        }
    }
    for (key, value) in changes {
        out.extend_from_slice(format!("{key}:{value}\n").as_bytes());
    }
    out
}

/// Sets the game up for the highest FPS. `fullscreen` is for games that can fill the screen without a frame by themselves.
fn write_settings(game_dir: &Path, client_jar: &Path, game: &str, nox_mod: bool, fullscreen: bool) -> Result<()> {
    // 1.21.11 → 21; the newer 26.4.1 → 26.
    let mut parts = game.split('.').map(|p| p.parse().unwrap_or(0));
    let minor = match parts.next() {
        Some(1) => parts.next().unwrap_or(0),
        Some(year) => year,
        None => 0,
    };
    let path = game_dir.join("options.txt");
    let old = if path.exists() {
        std::fs::read(&path)?
    } else {
        let version = settings_version(client_jar).map(|v| format!("version:{v}\n")).unwrap_or_default();
        let starter: String = STARTER.iter().map(|(key, value)| format!("{key}:{value}\n")).collect();
        (version + &starter).into_bytes()
    };
    let view = String::from_utf8_lossy(&old).lines().find_map(|l| l.strip_prefix("renderDistance:")?.trim().parse().ok());
    std::fs::write(&path, change_settings(&old, &always_settings(minor, nox_mod, fullscreen, view)))?;
    Ok(())
}

/// Sodium's own file: no dark screen edges (older versions), and windowed full screen stays on (newer ones).
fn write_sodium_settings(game_dir: &Path) -> Result<()> {
    let path = game_dir.join("config").join("sodium-options.json");
    let mut all: Value = match std::fs::read_to_string(&path) {
        Ok(text) => serde_json::from_str(&text)?,
        Err(_) => serde_json::json!({}),
    };
    let root = all.as_object_mut().ok_or_else(|| anyhow!("unexpected Sodium settings"))?;
    for (group, key, value) in [("quality", "enable_vignette", false), ("notifications", "has_edited_fullscreen_option", true)] {
        if let Some(group) = root.entry(group).or_insert_with(|| serde_json::json!({})).as_object_mut() {
            group.insert(key.into(), value.into());
        }
    }
    std::fs::create_dir_all(game_dir.join("config"))?;
    std::fs::write(&path, serde_json::to_string_pretty(&all)?)?;
    Ok(())
}

fn offline_uuid(name: &str) -> String {
    net::sha1_hex(format!("OfflinePlayer:{name}").as_bytes())[..32].to_string()
}

/// The game, and whether Nox has to make its window fill the screen.
async fn prepare_and_start(app: &AppHandle, req: &LaunchRequest) -> Result<(Child, bool)> {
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
        let fabric = fab.as_ref().map(|f| f.version.as_str()).unwrap_or_default();
        perf::prepare(app, id, fabric, &root.join("profiles").join(&req.profile_id).join("mods")).await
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
    let nox_mod = !bar.is_empty();
    let sodium = has_sodium(&speed_mods, &game_dir);
    // On its first start in a profile, newer Sodium turns the game's own windowed full screen off.
    let sodium_ready = !sodium || game_dir.join("config/sodium-fingerprint.json").exists();
    let own_fullscreen = nox_mod || (sodium_ready && has_windowed_fullscreen(&client_jar));
    // A file that can't be written must not stop the game from starting.
    let _ = write_settings(&game_dir, &client_jar, id, nox_mod, own_fullscreen);
    if sodium {
        let _ = write_sodium_settings(&game_dir);
    }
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
    Ok((child, !own_fullscreen))
}

/// Watches the running game and reports when it closes. With `fill`, it also makes the game's window fill the screen as soon as it's there.
fn watch(app: AppHandle, slot: Arc<Mutex<Option<Child>>>, log: PathBuf, mut fill: bool) {
    std::thread::spawn(move || loop {
        std::thread::sleep(Duration::from_millis(if fill { 50 } else { 500 }));
        let mut guard = slot.lock().unwrap();
        let Some(child) = guard.as_mut() else { break };
        if fill && window::fill_screen(child.id()) {
            fill = false;
        }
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
    let (child, fill) = result.map_err(|e| format!("{e:#}"))?;
    *state.child.lock().unwrap() = Some(child);
    let log = app.path().app_data_dir().map(|r| r.join("profiles").join(&req.profile_id).join("nox-launch.log")).unwrap_or_default();
    watch(app.clone(), state.child.clone(), log, fill);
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
    use super::{write_settings, write_sodium_settings};
    use serde_json::Value;
    use std::path::PathBuf;

    fn folder(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("nox-{name}-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn every_start_sets_the_fast_settings_and_keeps_the_rest() {
        let dir = folder("settings");
        let options = dir.join("options.txt");
        let start = |game: &str, nox_mod: bool| {
            write_settings(&dir, &dir.join("no.jar"), game, nox_mod, true).unwrap();
            std::fs::read_to_string(&options).unwrap()
        };
        let has = |text: &str, line: &str| assert_eq!(text.lines().filter(|l| *l == line).count(), 1, "{line}");

        let new = start("1.21.11", true);
        for line in ["fullscreen:true", "narrator:0", "soundCategory_master:0.2", "soundCategory_music:0.0", "bobView:false", "particles:0", "renderClouds:\"false\"", "renderDistance:8"] {
            has(&new, line);
        }

        std::fs::write(&options, "version:4671\r\nenableVsync:true\r\nmaxFps:120\r\nfullscreen:false\r\nsoundCategory_music:1.0\r\nsoundCategory_master:0.7\r\nrenderDistance:16\r\nbobView:true\r\nlastServer:play.example.net:25565\r\n").unwrap();
        let changed = start("1.21.11", true);
        for line in ["version:4671", "enableVsync:false", "maxFps:260", "fullscreen:true", "soundCategory_music:0.0", "soundCategory_master:0.7", "renderDistance:8", "bobView:true", "lastServer:play.example.net:25565"] {
            has(&changed, line);
        }
        assert_eq!(start("1.21.11", true), changed);

        std::fs::write(&options, "renderDistance:5\n").unwrap();
        let old = start("1.18.2", false);
        for line in ["renderDistance:5", "renderClouds:false", "particles:1", "graphicsMode:0"] {
            has(&old, line);
        }
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn sodium_keeps_its_other_settings() {
        let dir = folder("sodium");
        write_sodium_settings(&dir).unwrap();
        let path = dir.join("config/sodium-options.json");
        std::fs::write(&path, r#"{"quality":{"enable_vignette":true,"leaves_quality":"FANCY"},"advanced":{"cpu_render_ahead_limit":2}}"#).unwrap();
        write_sodium_settings(&dir).unwrap();
        let all: Value = serde_json::from_str(&std::fs::read_to_string(&path).unwrap()).unwrap();
        assert_eq!(all["quality"]["enable_vignette"], false);
        assert_eq!(all["quality"]["leaves_quality"], "FANCY");
        assert_eq!(all["advanced"]["cpu_render_ahead_limit"], 2);
        assert_eq!(all["notifications"]["has_edited_fullscreen_option"], true);
        std::fs::remove_dir_all(&dir).unwrap();
    }
}
