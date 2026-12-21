mod auth;

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .manage(auth::LoginState::default())
        .invoke_handler(tauri::generate_handler![
            auth::account_get,
            auth::account_refresh,
            auth::login_start,
            auth::login_cancel,
            auth::logout,
            auth::login_configured,
        ])
        .run(tauri::generate_context!())
        .expect("error while running Nox");
}
