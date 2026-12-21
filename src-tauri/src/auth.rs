//! Microsoft sign-in for Minecraft.
//!
//! Steps: device code (you type a code on Microsoft's site) → Microsoft token →
//! Xbox Live token → XSTS token → Minecraft token → Minecraft profile (name + skin).
//! The long-lived Microsoft *refresh token* is kept in Windows Credential Manager.
//! The account's public info (name, id, skin) is kept in `account.json`.

use anyhow::{anyhow, bail, Context, Result};
use base64::Engine;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::path::PathBuf;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::Duration;
use tauri::{AppHandle, Emitter, Manager};

/// Paste the "Application (client) ID" from Azure here (see MICROSOFT-SETUP.md).
pub const CLIENT_ID: &str = "93be1512-8165-43c0-97fd-7441f04abf6f";

const SCOPE: &str = "XboxLive.signin offline_access";
const MS_DEVICE: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";
const MS_TOKEN: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
const XBL: &str = "https://user.auth.xboxlive.com/user/authenticate";
const XSTS: &str = "https://xsts.auth.xboxlive.com/xsts/authorize";
const MC_LOGIN: &str = "https://api.minecraftservices.com/authentication/login_with_xbox";
const MC_PROFILE: &str = "https://api.minecraftservices.com/minecraft/profile";
const VAULT_SERVICE: &str = "com.nox.launcher";
const VAULT_USER: &str = "microsoft-refresh-token";

/// Bumped on every new sign-in or cancel, so an old polling loop knows to stop.
#[derive(Default)]
pub struct LoginState {
    generation: AtomicU64,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Account {
    pub uuid: String,
    pub name: String,
    pub skin_url: Option<String>,
    pub slim: bool,
}

/// What the screen needs: the account plus the skin as a `data:` image.
#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct AccountView {
    pub uuid: String,
    pub name: String,
    pub slim: bool,
    pub skin: Option<String>,
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct DeviceCodeView {
    pub user_code: String,
    pub verification_uri: String,
    pub expires_in: u64,
}

#[derive(Deserialize)]
struct DeviceCode {
    user_code: String,
    device_code: String,
    verification_uri: String,
    expires_in: u64,
    interval: u64,
}

#[derive(Deserialize)]
struct MsTokens {
    access_token: String,
    refresh_token: String,
}

/// A signed-in game session, used when launching (phase 4).
#[allow(dead_code)]
pub struct Session {
    pub access_token: String,
    pub account: Account,
}

fn client() -> Result<reqwest::Client> {
    Ok(reqwest::Client::builder()
        .user_agent(concat!("Nox/", env!("CARGO_PKG_VERSION")))
        .timeout(Duration::from_secs(30))
        .build()?)
}

fn data_dir(app: &AppHandle) -> Result<PathBuf> {
    let dir = app.path().app_data_dir()?;
    std::fs::create_dir_all(&dir)?;
    Ok(dir)
}

fn ensure_client_id() -> Result<()> {
    if CLIENT_ID.trim().is_empty() {
        bail!("Nox isn't set up for Microsoft sign-in yet: its client ID is missing. See MICROSOFT-SETUP.md.");
    }
    Ok(())
}

// ---- secure storage ---------------------------------------------------------

fn vault() -> Result<keyring::Entry> {
    Ok(keyring::Entry::new(VAULT_SERVICE, VAULT_USER)?)
}

fn save_refresh(token: &str) -> Result<()> {
    vault()?.set_password(token).context("couldn't save sign-in in Windows Credential Manager")
}

fn load_refresh() -> Result<String> {
    vault()?.get_password().map_err(|_| anyhow!("You're signed out. Sign in again."))
}

// ---- the sign-in chain ------------------------------------------------------

async fn start_device_code(c: &reqwest::Client) -> Result<DeviceCode> {
    let r = c
        .post(MS_DEVICE)
        .form(&[("client_id", CLIENT_ID), ("scope", SCOPE)])
        .send()
        .await
        .context("couldn't reach Microsoft")?;
    if !r.status().is_success() {
        let body: Value = r.json().await.unwrap_or_default();
        bail!("Microsoft refused the sign-in request: {}", body["error_description"].as_str().unwrap_or("unknown error"));
    }
    Ok(r.json().await?)
}

async fn poll_device_code(c: &reqwest::Client, dc: &DeviceCode, still_wanted: impl Fn() -> bool) -> Result<Option<MsTokens>> {
    let mut interval = dc.interval.max(1);
    let deadline = std::time::Instant::now() + Duration::from_secs(dc.expires_in);
    loop {
        tokio::time::sleep(Duration::from_secs(interval)).await;
        if !still_wanted() {
            return Ok(None);
        }
        if std::time::Instant::now() > deadline {
            bail!("The code expired. Start sign-in again.");
        }
        let r = c
            .post(MS_TOKEN)
            .form(&[
                ("grant_type", "urn:ietf:params:oauth:grant-type:device_code"),
                ("client_id", CLIENT_ID),
                ("device_code", dc.device_code.as_str()),
            ])
            .send()
            .await
            .context("couldn't reach Microsoft")?;
        if r.status().is_success() {
            return Ok(Some(r.json().await?));
        }
        let body: Value = r.json().await.unwrap_or_default();
        match body["error"].as_str().unwrap_or("") {
            "authorization_pending" => {}
            "slow_down" => interval += 5,
            "authorization_declined" => bail!("Sign-in was declined on Microsoft's page."),
            "expired_token" => bail!("The code expired. Start sign-in again."),
            other => bail!("Microsoft sign-in failed ({other})."),
        }
    }
}

async fn refresh_ms(c: &reqwest::Client, refresh: &str) -> Result<MsTokens> {
    let r = c
        .post(MS_TOKEN)
        .form(&[("grant_type", "refresh_token"), ("client_id", CLIENT_ID), ("refresh_token", refresh), ("scope", SCOPE)])
        .send()
        .await
        .context("couldn't reach Microsoft")?;
    if !r.status().is_success() {
        bail!("Your Microsoft sign-in has expired. Sign in again.");
    }
    Ok(r.json().await?)
}

fn xerr_message(code: u64) -> String {
    match code {
        2148916233 => "This Microsoft account has no Xbox profile yet. Sign in once at minecraft.net, then try again.".into(),
        2148916235 | 2148916236 | 2148916237 => "Xbox Live isn't available in this account's country or region.".into(),
        2148916238 => "This is a child account. An adult needs to add it to a Microsoft family group first.".into(),
        _ => format!("Xbox sign-in failed (error {code})."),
    }
}

/// Microsoft access token → Minecraft token + profile. `step` reports progress.
async fn minecraft_from_ms(c: &reqwest::Client, ms_access: &str, step: &(dyn Fn(&str) + Sync)) -> Result<(String, Account)> {
    step("Signing in to Xbox Live");
    let xbl: Value = c
        .post(XBL)
        .json(&json!({
            "Properties": { "AuthMethod": "RPS", "SiteName": "user.auth.xboxlive.com", "RpsTicket": format!("d={ms_access}") },
            "RelyingParty": "http://auth.xboxlive.com",
            "TokenType": "JWT"
        }))
        .send()
        .await
        .context("couldn't reach Xbox Live")?
        .error_for_status()
        .context("Xbox Live refused the sign-in")?
        .json()
        .await?;
    let xbl_token = xbl["Token"].as_str().ok_or_else(|| anyhow!("Xbox Live sent no token"))?;
    let uhs = xbl["DisplayClaims"]["xui"][0]["uhs"].as_str().ok_or_else(|| anyhow!("Xbox Live sent no user hash"))?;

    let r = c
        .post(XSTS)
        .json(&json!({
            "Properties": { "SandboxId": "RETAIL", "UserTokens": [xbl_token] },
            "RelyingParty": "rp://api.minecraftservices.com/",
            "TokenType": "JWT"
        }))
        .send()
        .await
        .context("couldn't reach Xbox Live")?;
    if r.status() == reqwest::StatusCode::UNAUTHORIZED {
        let body: Value = r.json().await.unwrap_or_default();
        bail!(xerr_message(body["XErr"].as_u64().unwrap_or(0)));
    }
    let xsts: Value = r.error_for_status().context("Xbox Live refused the sign-in")?.json().await?;
    let xsts_token = xsts["Token"].as_str().ok_or_else(|| anyhow!("Xbox Live sent no token"))?;

    step("Signing in to Minecraft");
    let r = c
        .post(MC_LOGIN)
        .json(&json!({ "identityToken": format!("XBL3.0 x={uhs};{xsts_token}") }))
        .send()
        .await
        .context("couldn't reach Minecraft's servers")?;
    if r.status() == reqwest::StatusCode::FORBIDDEN {
        bail!("Minecraft hasn't approved Nox yet. Sign-in will work once Mojang approves the app ID (see MICROSOFT-SETUP.md).");
    }
    let mc: Value = r.error_for_status().context("Minecraft refused the sign-in")?.json().await?;
    let mc_token = mc["access_token"].as_str().ok_or_else(|| anyhow!("Minecraft sent no token"))?.to_string();

    step("Loading your profile");
    let r = c.get(MC_PROFILE).bearer_auth(&mc_token).send().await.context("couldn't reach Minecraft's servers")?;
    if r.status() == reqwest::StatusCode::NOT_FOUND {
        bail!("This Microsoft account doesn't own Minecraft: Java Edition (or hasn't picked a player name yet).");
    }
    let p: Value = r.error_for_status().context("couldn't load your Minecraft profile")?.json().await?;
    let skin = p["skins"].as_array().and_then(|s| s.iter().find(|k| k["state"] == "ACTIVE").or(s.first()));
    let account = Account {
        uuid: p["id"].as_str().unwrap_or_default().to_string(),
        name: p["name"].as_str().unwrap_or("Player").to_string(),
        skin_url: skin.and_then(|k| k["url"].as_str()).map(str::to_string),
        slim: skin.map(|k| k["variant"] == "SLIM").unwrap_or(false),
    };
    Ok((mc_token, account))
}

// ---- account file + skin ----------------------------------------------------

fn load_account(app: &AppHandle) -> Option<Account> {
    let text = std::fs::read_to_string(data_dir(app).ok()?.join("account.json")).ok()?;
    serde_json::from_str(&text).ok()
}

async fn store_account(app: &AppHandle, c: &reqwest::Client, account: &Account) -> Result<()> {
    let dir = data_dir(app)?;
    std::fs::write(dir.join("account.json"), serde_json::to_vec_pretty(account)?)?;
    // Only fetch skins from Mojang's texture server.
    if let Some(url) = &account.skin_url {
        let ok_host = reqwest::Url::parse(url).ok().and_then(|u| u.host_str().map(|h| h == "textures.minecraft.net")).unwrap_or(false);
        if ok_host {
            let url = url.replacen("http://", "https://", 1);
            if let Ok(r) = c.get(&url).send().await.and_then(|r| r.error_for_status()) {
                if let Ok(bytes) = r.bytes().await {
                    if bytes.starts_with(b"\x89PNG") && bytes.len() < 512 * 1024 {
                        std::fs::write(dir.join("skin.png"), &bytes)?;
                        return Ok(());
                    }
                }
            }
        }
    }
    let _ = std::fs::remove_file(dir.join("skin.png"));
    Ok(())
}

fn view(app: &AppHandle, a: &Account) -> AccountView {
    let skin = data_dir(app)
        .ok()
        .and_then(|d| std::fs::read(d.join("skin.png")).ok())
        .map(|b| format!("data:image/png;base64,{}", base64::engine::general_purpose::STANDARD.encode(b)));
    AccountView { uuid: a.uuid.clone(), name: a.name.clone(), slim: a.slim, skin }
}

/// Fresh Minecraft session from the saved refresh token (used for launching).
#[allow(dead_code)]
pub async fn session(app: &AppHandle) -> Result<Session> {
    ensure_client_id()?;
    let c = client()?;
    let ms = refresh_ms(&c, &load_refresh()?).await?;
    save_refresh(&ms.refresh_token)?;
    let (access_token, account) = minecraft_from_ms(&c, &ms.access_token, &|_| {}).await?;
    store_account(app, &c, &account).await?;
    Ok(Session { access_token, account })
}

// ---- commands ---------------------------------------------------------------

/// The saved account, instantly, without going online.
#[tauri::command]
pub fn account_get(app: AppHandle) -> Option<AccountView> {
    load_account(&app).map(|a| view(&app, &a))
}

/// Re-checks the account online (name or skin may have changed).
#[tauri::command]
pub async fn account_refresh(app: AppHandle) -> Result<Option<AccountView>, String> {
    if load_account(&app).is_none() || CLIENT_ID.is_empty() {
        return Ok(None);
    }
    match session(&app).await {
        Ok(s) => Ok(Some(view(&app, &s.account))),
        Err(e) => Err(e.to_string()),
    }
}

/// Starts sign-in: returns the code to show, then keeps checking in the background.
/// Emits `login-step` (text), then `login-done` (AccountView) or `login-failed` (text).
#[tauri::command]
pub async fn login_start(app: AppHandle, state: tauri::State<'_, LoginState>) -> Result<DeviceCodeView, String> {
    ensure_client_id().map_err(|e| e.to_string())?;
    let c = client().map_err(|e| e.to_string())?;
    let dc = start_device_code(&c).await.map_err(|e| e.to_string())?;
    let my_gen = state.generation.fetch_add(1, Ordering::SeqCst) + 1;
    let shown = DeviceCodeView { user_code: dc.user_code.clone(), verification_uri: dc.verification_uri.clone(), expires_in: dc.expires_in };

    let app2 = app.clone();
    tauri::async_runtime::spawn(async move {
        let wanted = || app2.state::<LoginState>().generation.load(Ordering::SeqCst) == my_gen;
        let result: Result<Option<Account>> = async {
            let Some(ms) = poll_device_code(&c, &dc, wanted).await? else { return Ok(None) };
            let step = |s: &str| {
                let _ = app2.emit("login-step", s);
            };
            let (_token, account) = minecraft_from_ms(&c, &ms.access_token, &step).await?;
            save_refresh(&ms.refresh_token)?;
            store_account(&app2, &c, &account).await?;
            Ok(Some(account))
        }
        .await;
        if !wanted() {
            return;
        }
        match result {
            Ok(Some(a)) => {
                let _ = app2.emit("login-done", view(&app2, &a));
            }
            Ok(None) => {}
            Err(e) => {
                let _ = app2.emit("login-failed", e.to_string());
            }
        }
    });
    Ok(shown)
}

#[tauri::command]
pub fn login_cancel(state: tauri::State<'_, LoginState>) {
    state.generation.fetch_add(1, Ordering::SeqCst);
}

#[tauri::command]
pub fn logout(app: AppHandle) -> Result<(), String> {
    if let Ok(v) = vault() {
        let _ = v.delete_credential();
    }
    if let Ok(dir) = data_dir(&app) {
        let _ = std::fs::remove_file(dir.join("account.json"));
        let _ = std::fs::remove_file(dir.join("skin.png"));
    }
    Ok(())
}

#[tauri::command]
pub fn login_configured() -> bool {
    !CLIENT_ID.trim().is_empty()
}
