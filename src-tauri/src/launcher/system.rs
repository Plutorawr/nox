//! What the PC has, and the memory and Java settings Nox picks from it.

use anyhow::Result;
use serde::Serialize;
use std::path::PathBuf;
use tauri::{AppHandle, Manager};

/// Nox's data folder, by its real location. Windows can show one folder under
/// two names (a moved AppData, or a program started by a Store-style app), and
/// Fabric on Java 25 refuses to start when it sees both.
pub fn data_dir(app: &AppHandle) -> Result<PathBuf> {
    let dir = app.path().app_data_dir()?;
    if let Ok(real) = std::fs::canonicalize(&dir) {
        // Drop Windows' long-path prefix, which Java doesn't accept everywhere.
        if let Some(plain) = real.to_string_lossy().strip_prefix(r"\\?\").filter(|p| !p.starts_with("UNC")) {
            let plain = PathBuf::from(plain);
            if plain.join("profiles.json").is_file() {
                return Ok(plain);
            }
        }
    }
    Ok(dir)
}

/// Installed memory in MB (0 if it can't be read).
pub fn total_memory_mb() -> u64 {
    #[cfg(windows)]
    unsafe {
        use windows_sys::Win32::System::SystemInformation::{GlobalMemoryStatusEx, MEMORYSTATUSEX};
        let mut m: MEMORYSTATUSEX = std::mem::zeroed();
        m.dwLength = std::mem::size_of::<MEMORYSTATUSEX>() as u32;
        if GlobalMemoryStatusEx(&mut m) != 0 {
            return m.ullTotalPhys / (1024 * 1024);
        }
    }
    0
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct MemoryPlan {
    pub total_gb: u32,
    pub game_gb: u32,
}

/// Memory for the game: plenty for vanilla, while leaving Windows room to breathe.
pub fn memory_plan() -> MemoryPlan {
    let total_gb = ((total_memory_mb() as f64) / 1024.0).round() as u32;
    let game_gb = match total_gb {
        0 => 2,
        1..=6 => 2,
        7..=12 => 3,
        _ => 4,
    };
    MemoryPlan { total_gb, game_gb }
}

/// Java options: the memory above plus well-tested garbage collector settings
/// (G1, tuned for games: short pauses, less stutter).
pub fn jvm_flags(game_gb: u32) -> Vec<String> {
    let mut f = vec![format!("-Xms{game_gb}G"), format!("-Xmx{game_gb}G")];
    f.extend(
        [
            "-XX:+UseG1GC",
            "-XX:+ParallelRefProcEnabled",
            "-XX:MaxGCPauseMillis=200",
            "-XX:+UnlockExperimentalVMOptions",
            "-XX:+DisableExplicitGC",
            "-XX:+AlwaysPreTouch",
            "-XX:G1NewSizePercent=30",
            "-XX:G1MaxNewSizePercent=40",
            "-XX:G1HeapRegionSize=8M",
            "-XX:G1ReservePercent=20",
            "-XX:G1HeapWastePercent=5",
            "-XX:G1MixedGCCountTarget=4",
            "-XX:InitiatingHeapOccupancyPercent=15",
            "-XX:G1MixedGCLiveThresholdPercent=90",
            "-XX:G1RSetUpdatingPauseTimePercent=5",
            "-XX:SurvivorRatio=32",
            "-XX:+PerfDisableSharedMem",
            "-XX:MaxTenuringThreshold=1",
        ]
        .map(str::to_string),
    );
    f
}
