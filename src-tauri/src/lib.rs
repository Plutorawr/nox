mod auth;
mod curse;
mod ingame;
mod launcher;
mod mods;
mod perf;
mod profiles;
mod skin;

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        // Remembers where the window was and how big. Only size, position and
        // maximized: never "hidden", so Nox can't start invisible after a game.
        .plugin(
            tauri_plugin_window_state::Builder::new()
                .with_state_flags(
                    tauri_plugin_window_state::StateFlags::SIZE
                        | tauri_plugin_window_state::StateFlags::POSITION
                        | tauri_plugin_window_state::StateFlags::MAXIMIZED,
                )
                .build(),
        )
        .manage(auth::LoginState::default())
        .manage(launcher::launch::GameState::default())
        .invoke_handler(tauri::generate_handler![
            auth::accounts_get,
            auth::account_refresh,
            auth::account_select,
            auth::account_remove,
            auth::login_start,
            auth::login_cancel,
            auth::login_configured,
            launcher::launch::launch,
            launcher::launch::stop_game,
            launcher::launch::memory_plan,
            launcher::launch::dev_build,
            profiles::profiles_get,
            profiles::versions_list,
            profiles::version_images,
            profiles::profile_save,
            profiles::profile_select,
            profiles::profile_delete,
            profiles::profile_open_folder,
            curse::curse_ready,
            curse::curse_key,
            mods::mods_search,
            mods::mods_installed,
            mods::mod_install,
            mods::mod_remove,
            mods::mods_update,
            skin::default_skin,
            perf::perf_info,
        ])
        .run(tauri::generate_context!())
        .expect("error while running Nox");
}
