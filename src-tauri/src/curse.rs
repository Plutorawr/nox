//! Mods from CurseForge. It only answers with a personal key, which may not be passed on, so
//! there's none in Nox: each player adds their own. It stays in Windows Credential Manager and
//! is only ever sent to CurseForge.

use crate::mods::{Found, Hits, Kind, ModHit, NoVersion};
use anyhow::{anyhow, bail, Context, Result};
use reqwest::header::{HeaderMap, HeaderValue};
use reqwest::{StatusCode, Url};
use serde_json::Value;
use std::time::Duration;

/// In lists of mods, CurseForge's numbers start with this; all others are Modrinth's.
pub const PREFIX: &str = "cf:";
const API: &str = "https://api.curseforge.com/v1";
/// Minecraft, its mods, and Fabric, in CurseForge's numbers.
const MINECRAFT: u64 = 432;
const MODS: u64 = 6;
const FABRIC: &str = "4";

fn vault() -> Result<keyring::Entry> {
    Ok(keyring::Entry::new(crate::auth::VAULT_SERVICE, "curseforge-key")?)
}

pub struct Curse {
    pub client: reqwest::Client,
    base: String,
}

fn ours(host: Option<&str>) -> bool {
    host.is_some_and(|h| ["curseforge.com", "forgecdn.net"].iter().any(|d| h == *d || h.ends_with(&format!(".{d}"))))
}

/// Only from CurseForge's own servers: the key is sent along.
fn from_curseforge(url: &str) -> bool {
    Url::parse(url).is_ok_and(|u| (u.scheme() == "https" && ours(u.host_str())) || (cfg!(test) && u.host_str() == Some("127.0.0.1")))
}

impl Curse {
    fn with(key: &str, base: &str) -> Result<Curse> {
        let mut value = HeaderValue::from_str(key).context("That doesn't look like a CurseForge key")?;
        value.set_sensitive(true);
        let client = reqwest::Client::builder()
            .user_agent(concat!("nox-launcher/", env!("CARGO_PKG_VERSION")))
            .default_headers(HeaderMap::from_iter([("x-api-key".parse()?, value)]))
            // A redirect to anywhere else would take the key with it.
            .redirect(reqwest::redirect::Policy::custom(|a| {
                if a.previous().len() < 6 && a.url().scheme() == "https" && ours(a.url().host_str()) { a.follow() } else { a.stop() }
            }))
            .connect_timeout(Duration::from_secs(15))
            .timeout(Duration::from_secs(120))
            .build()?;
        Ok(Curse { client, base: base.to_string() })
    }

    /// With the player's own key; none if there isn't one.
    pub fn saved() -> Option<Curse> {
        Curse::with(&vault().ok()?.get_password().ok()?, API).ok()
    }

    #[cfg(test)]
    pub fn test(base: &str) -> Curse {
        Curse::with("test-key", base).unwrap()
    }

    async fn get(&self, path: &str, query: &[(&str, &str)]) -> Result<Value> {
        Ok(self.answer(path, query).await?["data"].take())
    }

    async fn answer(&self, path: &str, query: &[(&str, &str)]) -> Result<Value> {
        let mut url = Url::parse(&format!("{}{path}", self.base))?;
        if !query.is_empty() {
            url.query_pairs_mut().extend_pairs(query);
        }
        let r = self.client.get(url).send().await.context("Couldn't reach CurseForge")?;
        match r.status() {
            StatusCode::UNAUTHORIZED | StatusCode::FORBIDDEN => bail!("CurseForge didn't accept your key."),
            StatusCode::TOO_MANY_REQUESTS => bail!("CurseForge wants a short break. Try again in a minute."),
            s if !s.is_success() => bail!("CurseForge answered with an error ({s})."),
            _ => {}
        }
        r.json().await.context("CurseForge sent something unexpected")
    }

    pub async fn search(&self, game: &str, query: &str, from: u64) -> Result<Hits> {
        let (minecraft, mods, index) = (MINECRAFT.to_string(), MODS.to_string(), from.to_string());
        // By downloads; with a word, by popularity, which puts the mod itself before its many add-ons.
        let sort = if query.is_empty() { "6" } else { "2" };
        let found = self
            .answer("/mods/search", &[("gameId", &minecraft), ("classId", &mods), ("gameVersion", game), ("modLoaderType", FABRIC), ("searchFilter", query), ("sortField", sort), ("sortOrder", "desc"), ("pageSize", "50"), ("index", &index)])
            .await?;
        let next = from + found["data"].as_array().map_or(0, Vec::len) as u64;
        // CurseForge only lists the first 10000.
        let next = (next > from && next <= 9950 && next < found["pagination"]["totalCount"].as_u64().unwrap_or(0)).then_some(next);
        let hits = found["data"]
            .as_array()
            .into_iter()
            .flatten()
            // Some authors only allow downloads on CurseForge's own site.
            .filter(|m| m["allowModDistribution"] != false && m["isAvailable"] != false)
            .filter_map(|m| {
                Some(ModHit {
                    project_id: format!("{PREFIX}{}", m["id"].as_u64()?),
                    title: m["name"].as_str()?.to_string(),
                    description: m["summary"].as_str().unwrap_or_default().to_string(),
                    icon: icon(m),
                    downloads: m["downloadCount"].as_f64().unwrap_or(0.0) as u64,
                })
            })
            .collect();
        Ok(Hits { hits, next })
    }

    /// The newest file of a mod that fits, preferring full releases.
    pub async fn find(&self, id: &str, game: &str) -> Result<Found> {
        let number: u64 = id.strip_prefix(PREFIX).and_then(|n| n.parse().ok()).ok_or_else(|| anyhow!("unknown CurseForge mod"))?;
        let m = self.get(&format!("/mods/{number}"), &[]).await?;
        let title = m["name"].as_str().unwrap_or(id).to_string();
        if m["gameId"] != MINECRAFT || m["classId"] != MODS {
            bail!("{title} isn't a Minecraft mod.");
        }
        let files = self.get(&format!("/mods/{number}/files"), &[("gameVersion", game), ("modLoaderType", FABRIC), ("pageSize", "50")]).await?;
        let mut files: Vec<&Value> = files.as_array().into_iter().flatten().filter(|f| f["isAvailable"] != false && f["isEarlyAccessContent"] != true).collect();
        files.sort_by_key(|f| std::cmp::Reverse(f["fileDate"].as_str().unwrap_or_default()));
        let Some(file) = files.iter().find(|f| f["releaseType"] == 1).or_else(|| files.first()) else {
            return Err(NoVersion(format!("{title} has no version for Minecraft {game} with Fabric.")).into());
        };
        let url = match file["downloadUrl"].as_str() {
            Some(u) if m["allowModDistribution"] != false => u.to_string(),
            _ => return Err(NoVersion(format!("The author of {title} only allows downloads on CurseForge's website.")).into()),
        };
        if !from_curseforge(&url) {
            bail!("CurseForge sent an unexpected address for {title}.");
        }
        let filename = file["fileName"].as_str().unwrap_or_default().to_string();
        Ok(Found {
            project_id: format!("{PREFIX}{number}"),
            title,
            version: file["displayName"].as_str().unwrap_or(&filename).trim_end_matches(".jar").to_string(),
            filename,
            url,
            sha1: file["hashes"].as_array().into_iter().flatten().find(|h| h["algo"] == 1).and_then(|h| h["value"].as_str()).map(str::to_lowercase),
            size: file["fileLength"].as_u64(),
            needs: file["dependencies"]
                .as_array()
                .into_iter()
                .flatten()
                .filter(|d| d["relationType"] == 3)
                .filter_map(|d| Some(format!("{PREFIX}{}", d["modId"].as_u64()?)))
                .collect(),
            icon: icon(&m),
            kind: Kind::Mod,
        })
    }
}

/// Only icons from CurseForge's own image server are passed to the screen.
fn icon(m: &Value) -> Option<String> {
    let logo = &m["logo"];
    [&logo["thumbnailUrl"], &logo["url"]].into_iter().filter_map(Value::as_str).find(|u| u.starts_with("https://media.forgecdn.net/")).map(str::to_string)
}

// ---- commands ---------------------------------------------------------------

/// Whether the player has added a key. The key itself never goes back to the screen.
#[tauri::command]
pub fn curse_ready() -> bool {
    Curse::saved().is_some()
}

/// Saves the player's key once CurseForge has accepted it. An empty one removes it.
#[tauri::command]
pub async fn curse_key(key: String) -> Result<bool, String> {
    let save = async {
        let key = key.trim();
        if key.is_empty() {
            return match vault()?.delete_credential() {
                Ok(()) | Err(keyring::Error::NoEntry) => Ok(false),
                Err(e) => Err(e.into()),
            };
        }
        Curse::with(key, API)?.get(&format!("/games/{MINECRAFT}"), &[]).await?;
        vault()?.set_password(key).context("couldn't save the key in Windows Credential Manager")?;
        anyhow::Ok(true)
    };
    save.await.map_err(|e| format!("{e:#}"))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_key_only_goes_to_curseforge() {
        assert!(from_curseforge("https://edge.forgecdn.net/files/1/2/a.jar"));
        assert!(from_curseforge("https://mediafilez.forgecdn.net/files/1/2/a.jar"));
        assert!(!from_curseforge("http://edge.forgecdn.net/files/1/2/a.jar"));
        assert!(!from_curseforge("https://forgecdn.net.example.com/a.jar"));
        assert!(!from_curseforge("https://notforgecdn.net/a.jar"));
        assert!(!from_curseforge("https://edge.forgecdn.net@example.com/a.jar"));
    }
}
