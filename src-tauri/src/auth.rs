//! Microsoft sign-in for Minecraft, for one or more accounts.
//!
//! Steps: Microsoft's own sign-in page in the browser, which sends a one-time code
//! back to Nox on this PC → Microsoft token → Xbox Live token → XSTS token →
//! Minecraft token → Minecraft profile (name + skin).
//! Each account's long-lived Microsoft *refresh token* is kept in Windows Credential
//! Manager. Public info (names, ids) is in `accounts.json`, skins in `skins/`.

use anyhow::{anyhow, bail, Context, Result};
use base64::Engine;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use std::path::PathBuf;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Mutex;
use std::time::Duration;
use tauri::{AppHandle, Emitter, Manager};
use tauri_plugin_opener::OpenerExt;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

/// Paste the "Application (client) ID" from Azure here (see MICROSOFT-SETUP.md).
pub const CLIENT_ID: &str = "93be1512-8165-43c0-97fd-7441f04abf6f";

const SCOPE: &str = "XboxLive.signin offline_access";
const MS_AUTHORIZE: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize";
const MS_TOKEN: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
const XBL: &str = "https://user.auth.xboxlive.com/user/authenticate";
const XSTS: &str = "https://xsts.auth.xboxlive.com/xsts/authorize";
const MC_LOGIN: &str = "https://api.minecraftservices.com/authentication/login_with_xbox";
const MC_PROFILE: &str = "https://api.minecraftservices.com/minecraft/profile";
/// Development builds keep their own sign-ins, so testing never touches the installed Nox's.
pub const VAULT_SERVICE: &str = if cfg!(debug_assertions) { "com.nox.launcher.dev" } else { "com.nox.launcher" };
/// Where Nox 0.1.0 kept its one account.
const OLD_VAULT: (&str, &str) = ("com.nox.launcher", "microsoft-refresh-token");
/// How long Nox waits for you to finish on Microsoft's page.
const LOGIN_TIMEOUT: Duration = Duration::from_secs(15 * 60);

/// Bumped on every new sign-in or cancel, so an older sign-in knows to stop.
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

/// `accounts.json`: everyone signed in, and who plays.
#[derive(Serialize, Deserialize, Clone, Default)]
struct Saved {
    selected: String,
    accounts: Vec<Account>,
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
pub struct Accounts {
    pub selected: String,
    pub accounts: Vec<AccountView>,
}

#[derive(Deserialize)]
struct MsTokens {
    access_token: String,
    refresh_token: String,
}

/// A signed-in game session, used when launching.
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

fn vault(uuid: &str) -> Result<keyring::Entry> {
    Ok(keyring::Entry::new(VAULT_SERVICE, &format!("microsoft-refresh-token:{uuid}"))?)
}

fn save_refresh(uuid: &str, token: &str) -> Result<()> {
    vault(uuid)?.set_password(token).context("couldn't save sign-in in Windows Credential Manager")
}

fn load_refresh(uuid: &str) -> Result<String> {
    vault(uuid)?.get_password().map_err(|_| anyhow!("You're signed out. Sign in again."))
}

// ---- the sign-in chain ------------------------------------------------------

/// A one-time secret for one sign-in: 32 random bytes as text.
fn random_text() -> Result<String> {
    let mut b = [0u8; 32];
    getrandom::fill(&mut b).map_err(|e| anyhow!("Windows gave no random numbers: {e}"))?;
    Ok(base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(b))
}

/// Listens on this PC only, on a free port, for the browser coming back from Microsoft.
/// "localhost" can mean either address, so both are used when Windows allows it.
async fn listen() -> Result<(TcpListener, Option<TcpListener>, u16)> {
    let v4 = TcpListener::bind(("127.0.0.1", 0)).await.context("couldn't open a local port for the sign-in")?;
    let port = v4.local_addr()?.port();
    let v6 = TcpListener::bind(("::1", port)).await.ok();
    Ok((v4, v6, port))
}

/// Microsoft's sign-in page, always asking which account to use.
fn sign_in_url(redirect: &str, state: &str, verifier: &str) -> Result<String> {
    let challenge = base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes()));
    Ok(reqwest::Url::parse_with_params(
        MS_AUTHORIZE,
        &[
            ("client_id", CLIENT_ID),
            ("response_type", "code"),
            ("response_mode", "query"),
            ("redirect_uri", redirect),
            ("scope", SCOPE),
            ("state", state),
            ("code_challenge", &challenge),
            ("code_challenge_method", "S256"),
            ("prompt", "select_account"),
        ],
    )?
    .into())
}

/// Reads "GET /?code=…&state=… HTTP/1.1". None when it isn't Microsoft's answer to this sign-in.
fn read_answer(request: &str, state: &str) -> Option<Result<String, String>> {
    let path = request.strip_prefix("GET ")?.split(' ').next()?;
    let url = reqwest::Url::parse("http://localhost").ok()?.join(path).ok()?;
    let get = |k: &str| url.query_pairs().find(|(n, _)| n == k).map(|(_, v)| v.into_owned());
    if url.path() != "/" || get("state")? != state {
        return None;
    }
    match (get("code"), get("error")) {
        (Some(code), _) => Some(Ok(code)),
        (_, Some(e)) if e == "access_denied" => Some(Err("Sign-in was cancelled on Microsoft's page.".into())),
        (_, Some(e)) => Some(Err(format!("Microsoft sign-in failed ({e})."))),
        _ => None,
    }
}

/// Answers one visit from the browser with a small page.
async fn serve(mut s: TcpStream, state: &str) -> Option<Result<String, String>> {
    let mut buf = Vec::new();
    let _ = tokio::time::timeout(Duration::from_secs(5), async {
        let mut part = [0u8; 2048];
        while buf.len() < 16 * 1024 && !buf.windows(4).any(|w| w == b"\r\n\r\n") {
            match s.read(&mut part).await {
                Ok(n) if n > 0 => buf.extend_from_slice(&part[..n]),
                _ => break,
            }
        }
    })
    .await;
    let answer = read_answer(&String::from_utf8_lossy(&buf), state);
    let (status, text) = match &answer {
        Some(Ok(_)) => ("200 OK", "You can close this tab and go back to Nox."),
        Some(Err(_)) => ("200 OK", "Sign-in didn't finish. Go back to Nox to try again."),
        None => ("404 Not Found", "Nothing here."),
    };
    // The script takes the one-time code out of the address bar.
    let page = format!(
        "<!doctype html><meta charset=utf-8><title>Nox</title><style>body{{margin:0;height:100vh;display:grid;place-items:center;background:#07070a;color:#e9e8f2;font:600 22px system-ui}}</style><p>{text}</p><script>history.replaceState(null,'','/')</script>"
    );
    let head = format!(
        "HTTP/1.1 {status}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n",
        page.len()
    );
    let _ = s.write_all(head.as_bytes()).await;
    let _ = s.write_all(page.as_bytes()).await;
    let _ = s.shutdown().await;
    answer
}

/// Waits for Microsoft's one-time code. None when the sign-in was cancelled in Nox.
async fn wait_for_code(v4: TcpListener, v6: Option<TcpListener>, state: &str, still_wanted: impl Fn() -> bool) -> Result<Option<String>> {
    let (tx, mut rx) = tokio::sync::mpsc::channel(1);
    let deadline = std::time::Instant::now() + LOGIN_TIMEOUT;
    loop {
        let other = async {
            match &v6 {
                Some(l) => l.accept().await,
                None => std::future::pending().await,
            }
        };
        tokio::select! {
            visit = v4.accept() => answer_later(visit, state, &tx),
            visit = other => answer_later(visit, state, &tx),
            Some(answer) = rx.recv() => return answer.map(Some).map_err(|e: String| anyhow!(e)),
            _ = tokio::time::sleep(Duration::from_millis(300)) => {}
        }
        if !still_wanted() {
            return Ok(None);
        }
        if std::time::Instant::now() > deadline {
            bail!("The sign-in took too long. Try again.");
        }
    }
}

/// Each visit gets its own task: browsers may open spare connections that say nothing.
fn answer_later(visit: std::io::Result<(TcpStream, std::net::SocketAddr)>, state: &str, tx: &tokio::sync::mpsc::Sender<Result<String, String>>) {
    let Ok((stream, _)) = visit else { return };
    let (state, tx) = (state.to_string(), tx.clone());
    tauri::async_runtime::spawn(async move {
        if let Some(answer) = serve(stream, &state).await {
            let _ = tx.send(answer).await;
        }
    });
}

/// The one-time code → Microsoft tokens.
async fn redeem(c: &reqwest::Client, code: &str, redirect: &str, verifier: &str) -> Result<MsTokens> {
    let r = c
        .post(MS_TOKEN)
        .form(&[
            ("grant_type", "authorization_code"),
            ("client_id", CLIENT_ID),
            ("code", code),
            ("redirect_uri", redirect),
            ("code_verifier", verifier),
            ("scope", SCOPE),
        ])
        .send()
        .await
        .context("couldn't reach Microsoft")?;
    if !r.status().is_success() {
        let body: Value = r.json().await.unwrap_or_default();
        bail!("Microsoft sign-in failed ({}).", body["error"].as_str().unwrap_or("unknown error"));
    }
    Ok(r.json().await?)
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

// ---- the accounts file + skins -----------------------------------------------

/// Held while `accounts.json` is read and changed, so two changes can't mix.
static FILE: Mutex<()> = Mutex::new(());

fn skin_file(app: &AppHandle, uuid: &str) -> Result<PathBuf> {
    if uuid.is_empty() || !uuid.chars().all(|c| c.is_ascii_hexdigit()) {
        bail!("unexpected player id");
    }
    let dir = data_dir(app)?.join("skins");
    std::fs::create_dir_all(&dir)?;
    Ok(dir.join(format!("{uuid}.png")))
}

fn read_saved(app: &AppHandle) -> Saved {
    let Ok(dir) = data_dir(app) else { return Saved::default() };
    if let Ok(text) = std::fs::read_to_string(dir.join("accounts.json")) {
        return serde_json::from_str(&text).unwrap_or_default();
    }
    move_old_account(app, &dir).unwrap_or_default()
}

/// Nox 0.1.0 knew one account (`account.json`): carry it over so nobody has to sign in again.
fn move_old_account(app: &AppHandle, dir: &std::path::Path) -> Option<Saved> {
    let old = dir.join("account.json");
    let account: Account = serde_json::from_str(&std::fs::read_to_string(&old).ok()?).ok()?;
    let entry = keyring::Entry::new(OLD_VAULT.0, OLD_VAULT.1).ok()?;
    save_refresh(&account.uuid, &entry.get_password().ok()?).ok()?;
    let _ = std::fs::rename(dir.join("skin.png"), skin_file(app, &account.uuid).ok()?);
    let saved = Saved { selected: account.uuid.clone(), accounts: vec![account] };
    write_saved(app, &saved).ok()?;
    let _ = std::fs::remove_file(old);
    if !cfg!(debug_assertions) {
        let _ = entry.delete_credential();
    }
    Some(saved)
}

fn write_saved(app: &AppHandle, s: &Saved) -> Result<()> {
    let file = data_dir(app)?.join("accounts.json");
    let part = file.with_extension("json.part");
    std::fs::write(&part, serde_json::to_vec_pretty(s)?)?;
    Ok(std::fs::rename(part, file)?)
}

fn saved(app: &AppHandle) -> Saved {
    let _guard = FILE.lock().unwrap();
    read_saved(app)
}

fn change(app: &AppHandle, f: impl FnOnce(&mut Saved)) -> Result<Saved> {
    let _guard = FILE.lock().unwrap();
    let mut s = read_saved(app);
    f(&mut s);
    if !s.accounts.iter().any(|a| a.uuid == s.selected) {
        s.selected = s.accounts.first().map(|a| a.uuid.clone()).unwrap_or_default();
    }
    write_saved(app, &s)?;
    Ok(s)
}

async fn save_skin(app: &AppHandle, c: &reqwest::Client, account: &Account) -> Result<()> {
    let file = skin_file(app, &account.uuid)?;
    let Some(url) = &account.skin_url else {
        let _ = std::fs::remove_file(file);
        return Ok(());
    };
    // Only fetch skins from Mojang's texture server.
    if reqwest::Url::parse(url)?.host_str() != Some("textures.minecraft.net") {
        bail!("unexpected skin address");
    }
    let bytes = c.get(url.replacen("http://", "https://", 1)).send().await?.error_for_status()?.bytes().await?;
    if !bytes.starts_with(b"\x89PNG") || bytes.len() > 512 * 1024 {
        bail!("not a skin image");
    }
    Ok(std::fs::write(file, &bytes)?)
}

fn view(app: &AppHandle, s: Saved) -> Accounts {
    let skin = |uuid: &str| {
        let bytes = std::fs::read(skin_file(app, uuid).ok()?).ok()?;
        Some(format!("data:image/png;base64,{}", base64::engine::general_purpose::STANDARD.encode(bytes)))
    };
    let accounts = s.accounts.into_iter().map(|a| AccountView { skin: skin(&a.uuid), uuid: a.uuid, name: a.name, slim: a.slim }).collect();
    Accounts { selected: s.selected, accounts }
}

/// Fresh Minecraft session for the selected account, from its saved refresh token.
pub async fn session(app: &AppHandle) -> Result<Session> {
    ensure_client_id()?;
    let who = saved(app).selected;
    if who.is_empty() {
        bail!("You're signed out. Sign in again.");
    }
    let c = client()?;
    let ms = refresh_ms(&c, &load_refresh(&who)?).await?;
    // Signed out in the meantime? Then don't store anything again.
    if saved(app).accounts.iter().any(|a| a.uuid == who) {
        save_refresh(&who, &ms.refresh_token)?;
    }
    let (access_token, account) = minecraft_from_ms(&c, &ms.access_token, &|_| {}).await?;
    let _ = save_skin(app, &c, &account).await; // no new skin? the last one stays
    change(app, |s| {
        if let Some(a) = s.accounts.iter_mut().find(|a| a.uuid == who) {
            *a = account.clone();
        }
    })?;
    Ok(Session { access_token, account })
}

// ---- commands ---------------------------------------------------------------

/// The saved accounts, instantly, without going online.
#[tauri::command]
pub fn accounts_get(app: AppHandle) -> Accounts {
    view(&app, saved(&app))
}

/// Re-checks the selected account online (name or skin may have changed).
#[tauri::command]
pub async fn account_refresh(app: AppHandle) -> Result<Accounts, String> {
    if !saved(&app).selected.is_empty() {
        session(&app).await.map_err(|e| e.to_string())?;
    }
    Ok(view(&app, saved(&app)))
}

/// Plays with another signed-in account from now on.
#[tauri::command]
pub fn account_select(app: AppHandle, uuid: String) -> Result<Accounts, String> {
    let s = change(&app, |s| {
        if s.accounts.iter().any(|a| a.uuid == uuid) {
            s.selected = uuid;
        }
    });
    s.map(|s| view(&app, s)).map_err(|e| e.to_string())
}

/// Signs one account out and forgets it.
#[tauri::command]
pub fn account_remove(app: AppHandle, uuid: String) -> Result<Accounts, String> {
    let s = change(&app, |s| s.accounts.retain(|a| a.uuid != uuid)).map_err(|e| e.to_string())?;
    if let Ok(v) = vault(&uuid) {
        let _ = v.delete_credential();
    }
    if let Ok(f) = skin_file(&app, &uuid) {
        let _ = std::fs::remove_file(f);
    }
    Ok(view(&app, s))
}

/// Opens Microsoft's sign-in page in the browser and waits in the background.
/// Returns the page's address, in case it has to be opened again.
/// Emits `login-step` (text), then `login-done` (Accounts) or `login-failed` (text).
#[tauri::command]
pub async fn login_start(app: AppHandle, state: tauri::State<'_, LoginState>) -> Result<String, String> {
    let my_gen = state.generation.fetch_add(1, Ordering::SeqCst) + 1;
    let prepare = async {
        ensure_client_id()?;
        let (v4, v6, port) = listen().await?;
        let redirect = format!("http://localhost:{port}");
        let (check, verifier) = (random_text()?, random_text()?);
        let url = sign_in_url(&redirect, &check, &verifier)?;
        app.opener().open_url(&url, None::<&str>).context("couldn't open your browser")?;
        anyhow::Ok((client()?, v4, v6, redirect, check, verifier, url))
    };
    let (c, v4, v6, redirect, check, verifier, url) = prepare.await.map_err(|e| e.to_string())?;

    let app2 = app.clone();
    tauri::async_runtime::spawn(async move {
        let wanted = || app2.state::<LoginState>().generation.load(Ordering::SeqCst) == my_gen;
        let result: Result<Option<Accounts>> = async {
            let Some(code) = wait_for_code(v4, v6, &check, wanted).await? else { return Ok(None) };
            if let Some(w) = app2.get_webview_window("main") {
                let _ = w.unminimize();
                let _ = w.set_focus();
            }
            let step = |s: &str| {
                let _ = app2.emit("login-step", s);
            };
            step("Signing in");
            let ms = redeem(&c, &code, &redirect, &verifier).await?;
            let (_token, account) = minecraft_from_ms(&c, &ms.access_token, &step).await?;
            if !wanted() {
                return Ok(None);
            }
            save_refresh(&account.uuid, &ms.refresh_token)?;
            let _ = save_skin(&app2, &c, &account).await;
            let s = change(&app2, |s| {
                s.selected = account.uuid.clone();
                match s.accounts.iter_mut().find(|a| a.uuid == account.uuid) {
                    Some(a) => *a = account,
                    None => s.accounts.push(account),
                }
            })?;
            Ok(Some(view(&app2, s)))
        }
        .await;
        if !wanted() {
            return;
        }
        match result {
            Ok(Some(all)) => {
                let _ = app2.emit("login-done", all);
            }
            Ok(None) => {}
            Err(e) => {
                let _ = app2.emit("login-failed", e.to_string());
            }
        }
    });
    Ok(url)
}

#[tauri::command]
pub fn login_cancel(state: tauri::State<'_, LoginState>) {
    state.generation.fetch_add(1, Ordering::SeqCst);
}

#[tauri::command]
pub fn login_configured() -> bool {
    !CLIENT_ID.trim().is_empty()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_microsofts_answer() {
        let ok = |r: &str| read_answer(r, "abc");
        assert_eq!(ok("GET /?code=M.1%2B2&state=abc HTTP/1.1\r\n\r\n"), Some(Ok("M.1+2".into())));
        assert!(matches!(ok("GET /?error=access_denied&state=abc HTTP/1.1\r\n"), Some(Err(e)) if e.contains("cancelled")));
        // Not ours: wrong or missing secret, other pages, other methods, nonsense.
        for r in ["GET /?code=x&state=abd HTTP/1.1", "GET /?code=x HTTP/1.1", "GET /favicon.ico HTTP/1.1", "POST /?code=x&state=abc HTTP/1.1", "GET /a?code=x&state=abc HTTP/1.1", "GET /?state=abc HTTP/1.1", ""] {
            assert_eq!(ok(r), None, "{r}");
        }
    }

    #[test]
    fn hands_over_the_code_and_shows_a_page() {
        tauri::async_runtime::block_on(async {
            let (v4, v6, port) = listen().await.unwrap();
            let _silent = TcpStream::connect(("127.0.0.1", port)).await.unwrap(); // a spare connection
            let visit = tokio::spawn(async move {
                let c = reqwest::Client::new();
                let wrong = c.get(format!("http://127.0.0.1:{port}/?code=bad&state=no")).send().await.unwrap().status();
                let r = c.get(format!("http://127.0.0.1:{port}/?code=good&state=s1")).send().await.unwrap();
                (wrong.as_u16(), r.status().as_u16(), r.text().await.unwrap())
            });
            assert_eq!(wait_for_code(v4, v6, "s1", || true).await.unwrap(), Some("good".into()));
            let (wrong, right, page) = visit.await.unwrap();
            assert_eq!((wrong, right), (404, 200));
            assert!(page.contains("go back to Nox") && !page.contains("good"));
        });
    }

    #[test]
    fn stops_when_cancelled() {
        tauri::async_runtime::block_on(async {
            let (v4, v6, _) = listen().await.unwrap();
            assert_eq!(wait_for_code(v4, v6, "s", || false).await.unwrap(), None);
        });
    }
}
