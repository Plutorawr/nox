//! Downloading: many files at once, each checked against its SHA-1 when known.

use anyhow::{anyhow, bail, Context, Result};
use futures_util::{stream, StreamExt};
use serde::de::DeserializeOwned;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::Duration;

/// How many downloads run at the same time.
const PARALLEL: usize = 16;

#[derive(Clone, Debug)]
pub struct Download {
    pub url: String,
    pub path: PathBuf,
    pub sha1: Option<String>,
    pub size: Option<u64>,
}

pub fn client() -> Result<reqwest::Client> {
    Ok(reqwest::Client::builder()
        .user_agent(concat!("Nox/", env!("CARGO_PKG_VERSION")))
        .connect_timeout(Duration::from_secs(15))
        .timeout(Duration::from_secs(120))
        .build()?)
}

pub fn sha1_hex(bytes: &[u8]) -> String {
    sha1_smol::Sha1::from(bytes).digest().to_string()
}

/// A file we already have counts as done when its size matches (hashing
/// thousands of files on every launch would be slow; new files are hashed).
fn already_have(d: &Download) -> bool {
    match std::fs::metadata(&d.path) {
        Ok(m) if m.is_file() => d.size.map_or(true, |s| s == m.len()),
        _ => false,
    }
}

async fn fetch_one(c: &reqwest::Client, d: &Download) -> Result<()> {
    let mut last_err = anyhow!("no attempt made");
    for attempt in 0..3 {
        if attempt > 0 {
            tokio::time::sleep(Duration::from_millis(600 * attempt)).await;
        }
        match c.get(&d.url).send().await.and_then(|r| r.error_for_status()) {
            Ok(r) => match r.bytes().await {
                Ok(bytes) => {
                    if let Some(want) = &d.sha1 {
                        if &sha1_hex(&bytes) != want {
                            last_err = anyhow!("file was damaged in transit");
                            continue;
                        }
                    }
                    if let Some(parent) = d.path.parent() {
                        tokio::fs::create_dir_all(parent).await?;
                    }
                    // Added after the full name: java.exe and java.dll must not share one.
                    let mut part = d.path.clone().into_os_string();
                    part.push(".part");
                    tokio::fs::write(&part, &bytes).await.with_context(|| format!("couldn't save {}", d.path.display()))?;
                    tokio::fs::rename(&part, &d.path).await.with_context(|| format!("couldn't save {}", d.path.display()))?;
                    return Ok(());
                }
                Err(e) => last_err = e.into(),
            },
            Err(e) => last_err = e.into(),
        }
    }
    Err(last_err).with_context(|| format!("couldn't download {}", d.url))
}

/// Downloads every missing file. `progress(done, total)` is called as files finish.
pub async fn fetch_all(c: &reqwest::Client, list: Vec<Download>, progress: &(dyn Fn(usize, usize) + Sync)) -> Result<()> {
    // The same file can be listed twice; fetch it once.
    let mut seen = std::collections::HashSet::new();
    let todo: Vec<Download> = list.into_iter().filter(|d| !already_have(d) && seen.insert(d.path.clone())).collect();
    let total = todo.len();
    progress(0, total);
    if total == 0 {
        return Ok(());
    }
    let done = AtomicUsize::new(0);
    let done = &done;
    let results: Vec<Result<()>> = stream::iter(todo)
        .map(move |d: Download| async move {
            let r = fetch_one(c, &d).await;
            progress(done.fetch_add(1, Ordering::SeqCst) + 1, total);
            r
        })
        .buffer_unordered(PARALLEL)
        .collect()
        .await;
    let failed: Vec<_> = results.into_iter().filter_map(|r| r.err()).collect();
    if let Some(first) = failed.into_iter().next() {
        bail!("{first:#}");
    }
    Ok(())
}

/// Fetches JSON and keeps a copy; when offline, falls back to the saved copy.
pub async fn json_cached<T: DeserializeOwned>(c: &reqwest::Client, url: &str, cache: &Path) -> Result<T> {
    let fresh = async {
        let text = c.get(url).send().await?.error_for_status()?.text().await?;
        serde_json::from_str::<serde_json::Value>(&text)?;
        Ok::<String, anyhow::Error>(text)
    }
    .await;
    let text = match fresh {
        Ok(text) => {
            if let Some(parent) = cache.parent() {
                std::fs::create_dir_all(parent)?;
            }
            std::fs::write(cache, &text)?;
            text
        }
        Err(e) => std::fs::read_to_string(cache).map_err(|_| e).context("couldn't reach the internet and have no saved copy")?,
    };
    Ok(serde_json::from_str(&text)?)
}
