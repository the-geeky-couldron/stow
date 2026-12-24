// No extra console window on Windows.
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod commands;

use tauri::{Emitter, Manager};

fn main() {
    tauri::Builder::default()
        // Must be first: a second launch hands over to the window that is already open.
        .plugin(tauri_plugin_single_instance::init(|app, _, _| {
            if let Some(window) = app.get_webview_window("main") {
                window.unminimize().ok();
                window.set_focus().ok();
            }
        }))
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_notification::init())
        .plugin(tauri_plugin_opener::init())
        .setup(|app| {
            app.manage(commands::App::new(app.handle())?);
            Ok(())
        })
        .on_window_event(|window, event| {
            if let tauri::WindowEvent::DragDrop(tauri::DragDropEvent::Drop { paths, .. }) = event {
                window.emit("file-dropped", paths.first()).ok();
            }
        })
        .invoke_handler(tauri::generate_handler![
            commands::start,
            commands::set_choices,
            commands::detect_devices,
            commands::connect_usb,
            commands::phone_info,
            commands::list_files,
            commands::restored_info,
            commands::delete_restored,
            commands::pick_folder,
            commands::pick_archive,
            commands::reveal,
            commands::open_portal,
            commands::open_releases,
            commands::cancel,
            commands::run_backup,
            commands::run_restore,
            commands::inspect_archive,
            commands::verify_archive,
            commands::check_update,
            commands::skip_update,
            commands::download_update,
            commands::notify,
        ])
        .run(tauri::generate_context!())
        .expect("Stow could not open its window");
}
