//! What the page may ask for. Anything that takes time runs on its own thread.

use std::path::PathBuf;
use std::sync::{Mutex, MutexGuard, PoisonError};
use std::time::{SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use stow_core::backup::{self, Selection};
use stow_core::phone::{Phone, PhoneFile, PhoneInfo};
use stow_core::prefs::Prefs;
use stow_core::updater::{self, Install, Update, Updater};
use stow_core::{adb, archive, restore, CancelToken, Progress, Result, StowError};
use tauri::window::{ProgressBarState, ProgressBarStatus};
use tauri::{AppHandle, Emitter, Manager, State, WebviewWindow};
use tauri_plugin_dialog::DialogExt;
use tauri_plugin_notification::NotificationExt;
use tauri_plugin_opener::OpenerExt;

pub struct App {
    prefs_path: PathBuf,
    prefs: Mutex<Prefs>,
    /// The one transfer, check or download that may run at a time.
    job: Mutex<Option<CancelToken>>,
    /// Kept here so the page can't choose what gets downloaded.
    update: Mutex<Option<Update>>,
}

fn lock<T>(value: &Mutex<T>) -> MutexGuard<'_, T> {
    value.lock().unwrap_or_else(PoisonError::into_inner)
}

impl App {
    pub fn new(app: &AppHandle) -> tauri::Result<Self> {
        let prefs_path = app.path().app_config_dir()?.join("preferences.json");
        Ok(Self {
            prefs: Mutex::new(Prefs::load(&prefs_path)),
            prefs_path,
            job: Mutex::new(None),
            update: Mutex::new(None),
        })
    }

    fn edit_prefs(&self, edit: impl FnOnce(&mut Prefs)) -> Result<()> {
        let mut prefs = lock(&self.prefs);
        edit(&mut prefs);
        prefs.save(&self.prefs_path)
    }

    fn backup_dir(&self, app: &AppHandle) -> PathBuf {
        match &lock(&self.prefs).backup_dir {
            Some(dir) => dir.into(),
            None => app
                .path()
                .home_dir()
                .unwrap_or_default()
                .join("Backups")
                .join("Stow"),
        }
    }
}

/// Runs slow work away from the window's thread.
async fn background<T: Send + 'static>(
    work: impl FnOnce() -> Result<T> + Send + 'static,
) -> Result<T> {
    tauri::async_runtime::spawn_blocking(work)
        .await
        .unwrap_or_else(|e| Err(StowError::new("internal").with("detail", e)))
}

/// Marks a job as running until dropped, and keeps the computer awake meanwhile.
struct Job {
    app: AppHandle,
    token: CancelToken,
    _awake: Option<keepawake::KeepAwake>,
}

impl Job {
    fn begin(app: &AppHandle) -> Result<Self> {
        let state = app.state::<App>();
        let mut job = lock(&state.job);
        if job.is_some() {
            return Err(StowError::new("busy"));
        }
        let token = CancelToken::default();
        *job = Some(token.clone());
        Ok(Self {
            app: app.clone(),
            token,
            _awake: keepawake::Builder::default()
                .idle(true)
                .sleep(true)
                .reason("Copying files")
                .app_name("Stow")
                .app_reverse_domain("dev.stow.desktop")
                .create()
                .ok(),
        })
    }

    fn show(&self, event: &str, payload: impl Serialize + Clone, percent: u64) {
        self.app.emit(event, payload).ok();
        self.taskbar(ProgressBarStatus::Normal, percent);
    }

    fn taskbar(&self, status: ProgressBarStatus, percent: u64) {
        if let Some(window) = self.app.get_webview_window("main") {
            window
                .set_progress_bar(ProgressBarState {
                    status: Some(status),
                    progress: Some(percent),
                })
                .ok();
        }
    }
}

impl Drop for Job {
    fn drop(&mut self) {
        self.taskbar(ProgressBarStatus::None, 0);
        *lock(&self.app.state::<App>().job) = None;
    }
}

/// Runs a transfer that reports [`Progress`] to the page.
async fn transfer<T: Send + 'static>(
    app: AppHandle,
    work: impl FnOnce(&mut dyn FnMut(Progress), &CancelToken) -> Result<T> + Send + 'static,
) -> Result<T> {
    let job = Job::begin(&app)?;
    background(move || {
        let mut report = |p: Progress| {
            let percent = p.percent.into();
            job.show("progress", p, percent);
        };
        work(&mut report, &job.token)
    })
    .await
}

fn now_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| d.as_millis() as i64)
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Start {
    version: String,
    backup_dir: PathBuf,
    prefs: Prefs,
}

#[tauri::command]
pub fn start(app: AppHandle, state: State<App>) -> Start {
    Start {
        version: app.package_info().version.to_string(),
        backup_dir: state.backup_dir(&app),
        prefs: lock(&state.prefs).clone(),
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Choices {
    categories: Vec<String>,
    compression: String,
    conflict: String,
    auto_update_check: bool,
    language: Option<String>,
}

#[tauri::command]
pub fn set_choices(state: State<App>, choices: Choices) -> Result<()> {
    state.edit_prefs(|p| {
        p.categories = choices.categories;
        p.compression = choices.compression;
        p.conflict = choices.conflict;
        p.auto_update_check = choices.auto_update_check;
        p.language = choices.language;
    })
}

#[tauri::command]
pub async fn detect_devices() -> Result<Vec<adb::Device>> {
    background(adb::devices).await
}

#[tauri::command]
pub async fn connect_usb(serial: String) -> Result<u16> {
    background(move || adb::connect(&serial)).await
}

#[tauri::command]
pub async fn phone_info(port: u16, pin: String) -> Result<PhoneInfo> {
    background(move || Phone::new(port, pin).info()).await
}

#[tauri::command]
pub async fn list_files(port: u16, pin: String) -> Result<Vec<PhoneFile>> {
    background(move || {
        let list = Phone::new(port, pin).files("all", &CancelToken::default())?;
        Ok(list.files)
    })
    .await
}

#[tauri::command]
pub async fn restored_info(port: u16, pin: String) -> Result<serde_json::Value> {
    background(move || Phone::new(port, pin).restored_files()).await
}

#[tauri::command]
pub async fn delete_restored(app: AppHandle, port: u16, pin: String) -> Result<serde_json::Value> {
    let job = Job::begin(&app)?;
    background(move || {
        let _job = job;
        Phone::new(port, pin).delete_restored_files()
    })
    .await
}

#[tauri::command]
pub async fn pick_folder(
    app: AppHandle,
    window: WebviewWindow,
    title: String,
) -> Result<Option<PathBuf>> {
    background(move || {
        let state = app.state::<App>();
        let picked = app
            .dialog()
            .file()
            .set_parent(&window)
            .set_title(title)
            .set_directory(state.backup_dir(&app))
            .blocking_pick_folder()
            .and_then(|p| p.into_path().ok());
        if let Some(dir) = &picked {
            let text = dir.to_string_lossy().into_owned();
            state.edit_prefs(|p| p.backup_dir = Some(text))?;
        }
        Ok(picked)
    })
    .await
}

#[tauri::command]
pub async fn pick_archive(
    app: AppHandle,
    window: WebviewWindow,
    title: String,
) -> Result<Option<PathBuf>> {
    background(move || {
        let dir = app.state::<App>().backup_dir(&app);
        Ok(app
            .dialog()
            .file()
            .set_parent(&window)
            .set_title(title)
            .set_directory(dir)
            .add_filter("Stow (.zip, .stow.enc)", &["zip", "enc"])
            .blocking_pick_file()
            .and_then(|p| p.into_path().ok()))
    })
    .await
}

/// Shows a file in Explorer, Finder or the file manager. It is never opened or run.
#[tauri::command]
pub fn reveal(app: AppHandle, path: PathBuf) -> Result<()> {
    app.opener()
        .reveal_item_in_dir(path)
        .map_err(|e| StowError::new("open_failed").with("detail", e))
}

fn open_url(app: &AppHandle, url: String) -> Result<()> {
    app.opener()
        .open_url(url, None::<&str>)
        .map_err(|e| StowError::new("open_failed").with("detail", e))
}

#[tauri::command]
pub fn open_portal(app: AppHandle, port: u16, pin: String) -> Result<()> {
    let pin = stow_core::phone::encode(&pin);
    open_url(&app, format!("http://127.0.0.1:{port}/?pin={pin}"))
}

/// The page of the release on offer, or the list of all releases.
#[tauri::command]
pub fn open_releases(app: AppHandle, state: State<App>) -> Result<()> {
    let url = lock(&state.update)
        .as_ref()
        .map_or(updater::RELEASES_PAGE.to_string(), |u| u.page_url.clone());
    open_url(&app, url)
}

#[tauri::command]
pub fn cancel(state: State<App>) {
    if let Some(token) = &*lock(&state.job) {
        token.cancel();
    }
}

#[tauri::command]
pub async fn run_backup(
    app: AppHandle,
    port: u16,
    pin: String,
    selection: Selection,
    compression: String,
) -> Result<backup::Outcome> {
    let options = backup::Options {
        out_dir: app.state::<App>().backup_dir(&app),
        selection,
        compression,
    };
    transfer(app, move |report, token| {
        backup::run(&Phone::new(port, pin), &options, report, token)
    })
    .await
}

#[tauri::command]
pub async fn run_restore(
    app: AppHandle,
    port: u16,
    pin: String,
    options: restore::Options,
) -> Result<restore::Outcome> {
    transfer(app, move |report, token| {
        restore::run(&Phone::new(port, pin), &options, report, token)
    })
    .await
}

#[tauri::command]
pub async fn inspect_archive(path: PathBuf) -> Result<archive::Contents> {
    background(move || archive::inspect(&path)).await
}

#[tauri::command]
pub async fn verify_archive(app: AppHandle, path: PathBuf) -> Result<archive::Report> {
    transfer(app, move |report, token| {
        archive::verify(&path, report, token)
    })
    .await
}

fn updater_for(app: &AppHandle) -> Updater {
    Updater::new(&app.package_info().version.to_string(), Install::detect())
}

/// Looks for a newer version. An automatic check runs at most daily and respects "skip".
#[tauri::command]
pub async fn check_update(app: AppHandle, manual: bool) -> Result<Option<Update>> {
    let state = app.state::<App>();
    if !manual {
        let prefs = lock(&state.prefs).clone();
        if !updater::is_check_due(
            prefs.auto_update_check,
            prefs.last_update_check_ms,
            now_ms(),
        ) {
            return Ok(None);
        }
    }
    let updater = updater_for(&app);
    let found = background(move || updater.check()).await?;
    state.edit_prefs(|p| p.last_update_check_ms = now_ms())?;
    let skipped = lock(&state.prefs).skipped_version.clone();
    let found = found.filter(|u| manual || skipped.as_ref() != Some(&u.version));
    lock(&state.update).clone_from(&found);
    Ok(found)
}

#[tauri::command]
pub fn skip_update(state: State<App>) -> Result<()> {
    let version = lock(&state.update).take().map(|u| u.version);
    state.edit_prefs(|p| p.skipped_version = version)
}

/// Downloads and checks the update, then hands it to the system's installer where there is one.
#[tauri::command]
pub async fn download_update(app: AppHandle) -> Result<PathBuf> {
    let update = lock(&app.state::<App>().update)
        .clone()
        .ok_or_else(|| StowError::new("update_no_checksum"))?;
    let job = Job::begin(&app)?;
    background(move || {
        let dir = app
            .path()
            .download_dir()
            .map_err(|e| StowError::new("internal").with("detail", e))?;
        let mut report = |p: updater::DownloadProgress| {
            let percent = p.downloaded_bytes * 100 / p.total_bytes.max(1);
            job.show("update-progress", p, percent);
        };
        let path = updater_for(&app).download(&update, &dir, &mut report, &job.token)?;
        let starts_installer = matches!(
            Install::detect(),
            Install::WindowsSetup | Install::MacArm | Install::MacIntel
        );
        let opened = if starts_installer {
            app.opener().open_path(path.to_string_lossy(), None::<&str>)
        } else {
            app.opener().reveal_item_in_dir(&path)
        };
        // The page says where the file is, so a missing file manager is no reason to fail.
        opened.ok();
        Ok(path)
    })
    .await
}

/// Shows a system notification, unless the user is already looking at the window.
#[tauri::command]
pub fn notify(app: AppHandle, window: WebviewWindow, title: String, body: String) {
    if !window.is_focused().unwrap_or(false) {
        app.notification()
            .builder()
            .title(title)
            .body(body)
            .show()
            .ok();
    }
}
