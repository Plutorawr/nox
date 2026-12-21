mod auth;
mod launcher;
mod mods;
mod profiles;

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .manage(auth::LoginState::default())
        .manage(launcher::launch::GameState::default())
        .invoke_handler(tauri::generate_handler![
            auth::account_get,
            auth::account_refresh,
            auth::login_start,
            auth::login_cancel,
            auth::logout,
            auth::login_configured,
            launcher::launch::launch,
            launcher::launch::stop_game,
            launcher::launch::memory_plan,
            launcher::launch::dev_build,
            profiles::profiles_get,
            profiles::versions_list,
            profiles::profile_save,
            profiles::profile_select,
            profiles::profile_delete,
            profiles::profile_open_folder,
            mods::mods_search,
            mods::mods_installed,
            mods::mod_install,
            mods::mod_remove,
        ])
        .run(tauri::generate_context!())
        .expect("error while running Nox");
}
