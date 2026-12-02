mod config;
mod microsoft;
mod minecraft;
mod mods;
mod rpc;
mod site;
mod store;
mod updater;

use config::AppConfig;
use microsoft::MinecraftAuth;
use rpc::RpcManager;
use serde::Serialize;
use serde_json::{json, Value};
use site::SiteClient;
use std::path::PathBuf;
use std::sync::Mutex;
use store::{read_secrets, read_settings, write_secrets, write_settings, Settings};
use tauri::{AppHandle, Emitter, Manager, State};

struct AppState {
    cfg: AppConfig,
    mc_auth: Mutex<Option<MinecraftAuth>>,
    playing: Mutex<bool>,
    rpc: RpcManager,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct BootstrapPayload {
    version: String,
    site_origin: String,
    ms_configured: bool,
    site_user: Option<Value>,
    saved_accounts: Vec<String>,
    mc_profile: Option<Value>,
    announcement: Option<String>,
    settings: Settings,
    max_ram_mb: u32,
    recommended_ram_mb: u32,
    playing: bool,
}

fn bundled_jars(app: &AppHandle) -> Vec<PathBuf> {
    let mut out = Vec::new();
    let mut dirs_to_check = Vec::new();
    if let Ok(res) = app.path().resource_dir() {
        dirs_to_check.push(res.join("bundled"));
        dirs_to_check.push(res.join("src").join("bundled"));
        dirs_to_check.push(res.join("_up_").join("src").join("bundled"));
        dirs_to_check.push(res);
    }
    if let Ok(exe) = std::env::current_exe() {
        if let Some(parent) = exe.parent() {
            dirs_to_check.push(parent.join("bundled"));
            dirs_to_check.push(parent.join("resources").join("bundled"));
            dirs_to_check.push(parent.join("_up_").join("src").join("bundled"));
        }
    }
    if let Ok(cwd) = std::env::current_dir() {
        dirs_to_check.push(cwd.join("src").join("bundled"));
        dirs_to_check.push(cwd.join("..").join("src").join("bundled"));
    }
    for dir in dirs_to_check {
        if let Ok(entries) = std::fs::read_dir(dir) {
            for e in entries.flatten() {
                let p = e.path();
                if p.is_file() && p.extension().and_then(|s| s.to_str()) == Some("jar") {
                    out.push(p);
                }
            }
            if !out.is_empty() { break; }
        }
    }
    out
}

pub(crate) fn is_playing(app: &AppHandle) -> bool {
    app.try_state::<AppState>().map(|s| *s.playing.lock().unwrap()).unwrap_or(false)
}

fn show_main(app: &AppHandle) {
    if let Some(w) = app.get_webview_window("main") {
        let _ = w.show();
        let _ = w.unminimize();
        let _ = w.set_focus();
    }
}

fn remember_ms(res: &microsoft::MsLoginResult) {
    let mut sec = read_secrets();
    sec.ms_refresh_token = Some(res.refresh_token.clone());
    sec.ms_name = Some(res.minecraft.name.clone());
    sec.ms_uuid = Some(res.minecraft.uuid.clone());
    let _ = write_secrets(&sec);
}

/// Bağlı Microsoft hesabı için geçerli oturum; gerekiyorsa yeniler. Hesap bağlı değilse None.
async fn minecraft_session(state: &AppState) -> Result<Option<MinecraftAuth>, String> {
    let Some(token) = read_secrets().ms_refresh_token.filter(|t| !t.is_empty()) else {
        return Ok(None);
    };
    let cached = state.mc_auth.lock().unwrap().clone();
    if let Some(auth) = cached.filter(|a| !microsoft::expired(a)) {
        return Ok(Some(auth));
    }
    let res = microsoft::refresh(&state.cfg, &token)
        .await
        .map_err(|e| format!("Microsoft oturumu yenilenemedi: {e}"))?;
    remember_ms(&res);
    *state.mc_auth.lock().unwrap() = Some(res.minecraft.clone());
    Ok(Some(res.minecraft))
}

#[tauri::command]
async fn bootstrap(state: State<'_, AppState>) -> Result<BootstrapPayload, String> {
    let secrets = read_secrets();
    let settings = read_settings();
    let client = SiteClient::new(&state.cfg)?;
    let mut announcement = None;
    let site_user = match secrets.site_token.as_deref() {
        Some(tok) if !tok.is_empty() => {
            // İki istek birlikte gider: açılış tek istek kadar sürer.
            let (manifest, me) = tokio::join!(client.manifest(tok), client.me(tok));
            if let Ok(m) = manifest {
                announcement = m.announcement.filter(|s| !s.trim().is_empty());
            }
            match me {
                Ok(me) => {
                    if let Some(u) = me.get("username").and_then(|v| v.as_str()) {
                        if secrets.site_user.as_deref() != Some(u) {
                            let mut next = secrets.clone();
                            next.site_user = Some(u.to_string());
                            let _ = write_secrets(&next);
                        }
                    }
                    Some(me)
                }
                Err(_) => secrets
                    .site_user
                    .as_ref()
                    .filter(|u| !u.is_empty())
                    .map(|u| json!({ "username": u })),
            }
        }
        _ => None,
    };
    if announcement.is_none() {
        announcement = client.public_news().await;
    }
    // Kayıtlı Microsoft hesabı beklemeden gösterilir; oturum "Oyna"ya basınca yenilenir.
    let mc_profile = match (&secrets.ms_refresh_token, &secrets.ms_name, &secrets.ms_uuid) {
        (Some(rt), Some(name), Some(uuid)) if !rt.is_empty() => Some(json!({ "name": name, "uuid": uuid })),
        (Some(rt), _, _) if !rt.is_empty() => minecraft_session(&state)
            .await
            .ok()
            .flatten()
            .map(|a| json!({ "name": a.name, "uuid": a.uuid })),
        _ => None,
    };
    let playing = *state.playing.lock().unwrap();
    state.rpc.set_status(
        settings.discord_rpc,
        if playing { "LumSMP Oynuyor" } else { "LumSMP Launcher" },
        if playing { "lumcraft.com.tr" } else { "Oyuna hazırlanıyor" },
    );
    let saved_accounts: Vec<String> = read_secrets()
        .saved_accounts
        .into_iter()
        .map(|a| a.username)
        .collect();
    Ok(BootstrapPayload {
        version: env!("CARGO_PKG_VERSION").into(),
        site_origin: state.cfg.site_origin.clone(),
        ms_configured: state.cfg.ms_configured(),
        site_user,
        saved_accounts,
        mc_profile,
        announcement,
        max_ram_mb: store::max_ram_mb(),
        recommended_ram_mb: store::recommended_ram_mb(settings.mods.len()),
        settings,
        playing,
    })
}

#[tauri::command]
async fn site_login(state: State<'_, AppState>, username: String, password: String) -> Result<Value, String> {
    let trimmed = username.trim();
    if trimmed.len() < 3 || trimmed.len() > 16 || !trimmed.chars().all(|c| c.is_ascii_alphanumeric() || c == '_') {
        return Err("Kullanıcı adı 3-16 karakter; yalnızca harf, rakam ve _ olabilir.".into());
    }
    if password.is_empty() {
        return Err("Parolanı yaz.".into());
    }
    let client = SiteClient::new(&state.cfg)?;
    let res = client.login(trimmed, &password).await?;
    let token = res.get("token").and_then(|v| v.as_str()).ok_or("Oturum anahtarı alınamadı.")?;
    let account_name = res
        .pointer("/account/username")
        .and_then(|v| v.as_str())
        .unwrap_or(trimmed)
        .to_string();
    let mut sec = read_secrets();
    sec.site_token = Some(token.to_string());
    sec.site_user = Some(account_name.clone());
    sec.saved_accounts.retain(|a| !a.username.eq_ignore_ascii_case(&account_name));
    sec.saved_accounts.insert(0, store::SavedAccount {
        username: account_name,
        token: token.to_string(),
    });
    sec.saved_accounts.truncate(8);
    write_secrets(&sec)?;
    Ok(res)
}

#[tauri::command]
fn switch_account(username: String) -> Result<(), String> {
    let mut sec = read_secrets();
    let acc = sec
        .saved_accounts
        .iter()
        .find(|a| a.username.eq_ignore_ascii_case(&username))
        .cloned()
        .ok_or("Kayıtlı hesap bulunamadı.")?;
    sec.site_token = Some(acc.token);
    sec.site_user = Some(acc.username);
    write_secrets(&sec)
}

#[tauri::command]
fn remove_saved_account(username: String) -> Result<(), String> {
    let mut sec = read_secrets();
    sec.saved_accounts.retain(|a| !a.username.eq_ignore_ascii_case(&username));
    if sec.site_user.as_deref().map(|u| u.eq_ignore_ascii_case(&username)).unwrap_or(false) {
        if let Some(first) = sec.saved_accounts.first().cloned() {
            sec.site_token = Some(first.token);
            sec.site_user = Some(first.username);
        } else {
            sec.site_token = None;
            sec.site_user = None;
        }
    }
    write_secrets(&sec)
}

#[tauri::command]
async fn site_logout(state: State<'_, AppState>) -> Result<(), String> {
    let mut sec = read_secrets();
    if let Some(tok) = sec.site_token.take() {
        if let Ok(client) = SiteClient::new(&state.cfg) {
            let _ = client.logout(&tok).await;
        }
    }
    sec.site_user = None;
    write_secrets(&sec)
}

#[tauri::command]
async fn ms_login(app: AppHandle, state: State<'_, AppState>) -> Result<Value, String> {
    let res = microsoft::login(&app, &state.cfg).await?;
    remember_ms(&res);
    let profile = json!({ "name": res.minecraft.name, "uuid": res.minecraft.uuid });
    *state.mc_auth.lock().unwrap() = Some(res.minecraft);
    Ok(profile)
}

#[tauri::command]
async fn ms_logout(state: State<'_, AppState>) -> Result<(), String> {
    let mut sec = read_secrets();
    sec.ms_refresh_token = None;
    sec.ms_name = None;
    sec.ms_uuid = None;
    write_secrets(&sec)?;
    *state.mc_auth.lock().unwrap() = None;
    Ok(())
}

#[tauri::command]
async fn get_server_status(state: State<'_, AppState>) -> Result<Value, String> {
    let client = SiteClient::new(&state.cfg)?;
    client.server_status().await
}

#[tauri::command]
async fn get_store_products(state: State<'_, AppState>) -> Result<Value, String> {
    let client = SiteClient::new(&state.cfg)?;
    client.products().await
}

#[tauri::command]
async fn refresh_news(state: State<'_, AppState>) -> Result<Option<String>, String> {
    let client = SiteClient::new(&state.cfg)?;
    Ok(client.public_news().await)
}

#[tauri::command]
fn open_external_url(app: AppHandle, url: String) -> Result<(), String> {
    let trimmed = url.trim();
    if !(trimmed.starts_with("https://lumcraft.com.tr") || trimmed.starts_with("https://discord.gg/") || trimmed.starts_with("https://discord.com/")) {
        return Err("Yalnızca resmi LumSMP adresleri açılabilir.".into());
    }
    tauri_plugin_opener::OpenerExt::opener(&app)
        .open_url(trimmed, None::<&str>)
        .map_err(|e| format!("Tarayıcı açılamadı: {e}"))
}

#[tauri::command]
fn get_catalog() -> Vec<mods::CatalogMod> {
    mods::catalog()
}

#[tauri::command]
async fn get_mod_conflicts(minecraft: Option<String>) -> mods::ConflictMap {
    mods::detect_conflicts(&store::game_dir(), minecraft.as_deref().unwrap_or("26.3")).await
}

#[tauri::command]
fn get_shader_catalog() -> Vec<mods::ShaderItem> {
    mods::shader_catalog()
}

#[tauri::command]
async fn install_shader(state: State<'_, AppState>, slug: String) -> Result<String, String> {
    mods::install_shader(&store::game_dir(), &state.cfg, &slug).await
}

#[tauri::command]
fn read_screenshot_data(name: String) -> Result<String, String> {
    mods::read_screenshot_data_url(&store::game_dir(), &name)
}

#[tauri::command]
fn delete_media(sub: String, name: String) -> Result<(), String> {
    mods::delete_media_file(&store::game_dir(), &sub, &name)
}

#[tauri::command]
fn read_game_log() -> String {
    mods::read_game_log_tail(&store::game_dir())
}

#[tauri::command]
async fn save_settings(state: State<'_, AppState>, next: Settings) -> Result<Settings, String> {
    let prev = read_settings();
    let saved = write_settings(next)?;
    if prev.discord_rpc != saved.discord_rpc {
        let playing = *state.playing.lock().unwrap();
        state.rpc.set_status(
            saved.discord_rpc,
            if playing { "LumSMP Oynuyor" } else { "LumSMP Launcher" },
            if playing { "lumcraft.com.tr" } else { "Oyuna hazırlanıyor" },
        );
    }
    Ok(saved)
}

#[tauri::command]
fn list_screenshots() -> Vec<mods::MediaEntry> {
    mods::list_folder_files(&store::game_dir(), "screenshots", &[".png", ".jpg", ".jpeg"])
}

#[tauri::command]
fn get_resourcepack_catalog() -> Vec<mods::ShaderItem> {
    mods::resourcepack_catalog()
}

#[tauri::command]
async fn install_resourcepack(state: State<'_, AppState>, slug: String) -> Result<String, String> {
    mods::install_resourcepack(&store::game_dir(), &state.cfg, &slug).await
}

#[tauri::command]
fn list_resourcepacks() -> Vec<mods::MediaEntry> {
    mods::list_folder_files(&store::game_dir(), "resourcepacks", &[".zip"])
}

#[tauri::command]
fn backup_profile() -> Result<Value, String> {
    let (folder, count) = mods::backup_user_data(&store::game_dir())?;
    Ok(json!({ "folder": folder, "count": count }))
}

#[tauri::command]
async fn cloud_backup_settings(state: State<'_, AppState>) -> Result<Value, String> {
    let secrets = read_secrets();
    let token = secrets.site_token.ok_or("Bulut senkronizasyonu için önce site hesabınla giriş yap.")?;
    let settings = read_settings();
    let hud_path = store::game_dir().join("config").join("lumsmp-client.properties");
    let hud_props = std::fs::read_to_string(&hud_path).unwrap_or_default();
    let payload = json!({
        "settings": settings,
        "hudProps": hud_props
    });
    let client = SiteClient::new(&state.cfg)?;
    client.cloud_save(&token, payload).await
}

#[tauri::command]
async fn cloud_restore_settings(state: State<'_, AppState>) -> Result<Value, String> {
    let secrets = read_secrets();
    let token = secrets.site_token.ok_or("Bulut senkronizasyonu için önce site hesabınla giriş yap.")?;
    let client = SiteClient::new(&state.cfg)?;
    let res = client.cloud_get(&token).await?;
    if res.get("found").and_then(|v| v.as_bool()) != Some(true) {
        return Err("Hesabında kayıtlı bulut ayarı bulunamadı.".into());
    }
    let payload = res.get("payload").ok_or("Bulut verisi boş.")?;
    if let Some(s_val) = payload.get("settings") {
        let parsed: Settings = serde_json::from_value(s_val.clone()).map_err(|e| format!("Ayarlar okunamadı: {e}"))?;
        write_settings(parsed)?;
    }
    if let Some(hud) = payload.get("hudProps").and_then(|v| v.as_str()) {
        if !hud.is_empty() {
            let hud_path = store::game_dir().join("config").join("lumsmp-client.properties");
            if let Some(p) = hud_path.parent() {
                let _ = std::fs::create_dir_all(p);
            }
            let _ = std::fs::write(&hud_path, hud);
        }
    }
    Ok(json!({
        "ok": true,
        "updatedAt": res.get("updatedAt"),
        "settings": read_settings()
    }))
}

#[tauri::command]
fn list_shaders() -> Vec<mods::MediaEntry> {
    mods::list_folder_files(&store::game_dir(), "shaderpacks", &[".zip"])
}

#[tauri::command]
fn open_folder(sub: String) -> Result<(), String> {
    let target = if sub.is_empty() {
        store::game_dir()
    } else {
        minecraft::safe_join(&store::game_dir(), &sub)?
    };
    let _ = std::fs::create_dir_all(&target);
    #[cfg(windows)]
    {
        std::process::Command::new("explorer").arg(&target).spawn().map_err(|e| e.to_string())?;
    }
    Ok(())
}

#[tauri::command]
async fn launch_game(app: AppHandle, state: State<'_, AppState>) -> Result<Value, String> {
    {
        let mut p = state.playing.lock().unwrap();
        if *p {
            return Err("Oyun zaten çalışıyor.".into());
        }
        *p = true;
    }

    let result: Result<Value, String> = async {
        let secrets = read_secrets();
        let site_token = secrets.site_token.clone().ok_or("Önce lumcraft.com.tr hesabınla giriş yap.")?;
        let client = SiteClient::new(&state.cfg)?;
        let site_username = match secrets.site_user.clone().filter(|u| !u.is_empty()) {
            Some(u) => u,
            None => client
                .me(&site_token)
                .await?
                .get("username")
                .and_then(|v| v.as_str())
                .ok_or("Site kullanıcı adı okunamadı. Tekrar giriş yap.")?
                .to_string(),
        };

        let _ = app.emit("launch-progress", json!({ "stage": "auth", "done": 0, "total": 1 }));
        // Microsoft doğrulaması başarısız olursa oyun yine site hesabıyla açılır (2.9.0 öncesi davranış);
        // neden başarısız olduğu ekranda gösterilir ve microsoft.log'a yazılır.
        let session = match minecraft_session(&state).await {
            Ok(session) => session,
            Err(message) => {
                let _ = app.emit("ms-warning", message);
                None
            }
        };
        let mc_auth = match session {
            Some(ms) => {
                if !ms.name.eq_ignore_ascii_case(&site_username) {
                    return Err(format!(
                        "LumSMP hesabın '{}', Microsoft adın '{}'. İkisi aynı olmalı.",
                        site_username, ms.name
                    ));
                }
                ms
            }
            None => microsoft::offline_auth(&site_username),
        };

        let manifest = client.manifest(&site_token).await?;
        let root = store::game_dir();
        let settings = read_settings();

        let app_prog = app.clone();
        let emit_progress = move |stage: &str, done: usize, total: usize| {
            let _ = app_prog.emit(
                "launch-progress",
                json!({ "stage": stage, "done": done, "total": total }),
            );
        };

        let installed = minecraft::install_game(
            &root,
            &state.cfg,
            &manifest.minecraft,
            manifest.fabric_loader.as_deref(),
            emit_progress.clone(),
        )
        .await?;

        let bundled = bundled_jars(&app);
        let has_client_mod = !bundled.is_empty();
        mods::sync_mods(
            &root,
            &state.cfg,
            &manifest.mods,
            &bundled,
            &settings.mods,
            &manifest.minecraft,
            &site_token,
            emit_progress,
        )
        .await?;

        // Issue single-use LuminLauncherGate join ticket right before launching
        client.play_ticket(&site_token, &mc_auth.name).await?;

        let mut child = minecraft::spawn_game(
            &root,
            &installed,
            &mc_auth,
            settings.ram_mb,
            &settings.perf_mode,
            &settings.profile,
            &manifest.server,
            has_client_mod,
        )?;

        state.rpc.set_status(
            settings.discord_rpc,
            &format!("LumSMP Oynuyor · {}", mc_auth.name),
            "lumcraft.com.tr",
        );

        let app_exit = app.clone();
        let root_exit = root.clone();
        let rpc_enabled = settings.discord_rpc;
        let running_flag = std::sync::Arc::new(std::sync::atomic::AtomicBool::new(true));
        let hb_flag = std::sync::Arc::clone(&running_flag);
        let hb_cfg = state.cfg.clone();
        let hb_token = site_token.clone();
        let hb_name = mc_auth.name.clone();
        tauri::async_runtime::spawn(async move {
            while hb_flag.load(std::sync::atomic::Ordering::Relaxed) {
                tokio::time::sleep(std::time::Duration::from_secs(60)).await;
                if !hb_flag.load(std::sync::atomic::Ordering::Relaxed) {
                    break;
                }
                if let Ok(c) = SiteClient::new(&hb_cfg) {
                    let _ = c.play_ticket(&hb_token, &hb_name).await;
                }
            }
        });
        if settings.close_on_launch {
            // Oyun penceresi görünene kadar bekle, sonra launcher'ı ortadan kaldır. Süreç arkada kalır:
            // sunucunun giriş bileti her dakika yenilenmeli.
            let app_hide = app.clone();
            let log_path = root.join("logs").join("launcher-game.log");
            let alive = std::sync::Arc::clone(&running_flag);
            tauri::async_runtime::spawn(async move {
                for _ in 0..90 {
                    tokio::time::sleep(std::time::Duration::from_millis(500)).await;
                    if !alive.load(std::sync::atomic::Ordering::Relaxed) {
                        return;
                    }
                    if std::fs::read_to_string(&log_path).map(|t| t.contains("Sound engine started")).unwrap_or(false) {
                        break;
                    }
                }
                if alive.load(std::sync::atomic::Ordering::Relaxed) {
                    if let Some(w) = app_hide.get_webview_window("main") {
                        let _ = w.hide();
                    }
                }
            });
        }
        let enabled_slugs = settings.mods.clone();
        std::thread::spawn(move || {
            let code = child.wait().ok().and_then(|s| s.code()).unwrap_or(-1);
            running_flag.store(false, std::sync::atomic::Ordering::Relaxed);
            let crash = if code != 0 { minecraft::analyze_crash(&root_exit, &enabled_slugs) } else { None };
            if let Some(st) = app_exit.try_state::<AppState>() {
                *st.playing.lock().unwrap() = false;
                st.rpc.set_status(rpc_enabled, "LumSMP Launcher", "Oyuna hazırlanıyor");
            }
            let hidden = app_exit
                .get_webview_window("main")
                .map(|w| !w.is_visible().unwrap_or(true))
                .unwrap_or(false);
            // Oyun sorunsuz kapandıysa görünmeyen launcher da kapanır; hata varsa geri gelir.
            if hidden && code == 0 {
                app_exit.exit(0);
                return;
            }
            show_main(&app_exit);
            let _ = app_exit.emit(
                "game-exit",
                json!({
                    "code": code,
                    "crashHint": crash.as_ref().map(|c| c.hint.clone()),
                    "suspectMod": crash.and_then(|c| c.suspect_mod)
                }),
            );
        });

        Ok(json!({ "started": true, "server": format!("{}:{}", manifest.server.host, manifest.server.port) }))
    }
    .await;

    if result.is_err() {
        *state.playing.lock().unwrap() = false;
    }
    result
}

#[tauri::command]
async fn check_for_updates(app: AppHandle) -> Result<updater::UpdateEvent, String> {
    updater::run_check(&app, true).await
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        // Oyun açıkken launcher'a tekrar tıklanırsa yeni kopya yerine var olan pencere gelir.
        .plugin(tauri_plugin_single_instance::init(|app, _args, _cwd| show_main(app)))
        .plugin(tauri_plugin_shell::init())
        .plugin(tauri_plugin_opener::init())
        .setup(|app| {
            let res_dir = app.path().resource_dir().ok();
            let cfg = AppConfig::load(res_dir).expect("launcher.config.json yüklenemedi");
            app.manage(AppState {
                cfg,
                mc_auth: Mutex::new(None),
                playing: Mutex::new(false),
                rpc: RpcManager::new(),
            });
            updater::start_background_check(app.handle().clone());
            if let Some(window) = app.get_webview_window("main") {
                let handle = app.handle().clone();
                window.on_window_event(move |event| {
                    // Oyun açıkken "kapat" yalnız gizler: kapanırsa giriş bileti yenilenmez.
                    if let tauri::WindowEvent::CloseRequested { api, .. } = event {
                        if is_playing(&handle) {
                            api.prevent_close();
                            if let Some(w) = handle.get_webview_window("main") {
                                let _ = w.hide();
                            }
                        }
                    }
                });
            }
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            bootstrap,
            check_for_updates,
            site_login,
            site_logout,
            switch_account,
            remove_saved_account,
            ms_login,
            ms_logout,
            get_server_status,
            get_store_products,
            refresh_news,
            open_external_url,
            get_catalog,
            get_mod_conflicts,
            get_shader_catalog,
            install_shader,
            get_resourcepack_catalog,
            install_resourcepack,
            list_resourcepacks,
            backup_profile,
            cloud_backup_settings,
            cloud_restore_settings,
            read_screenshot_data,
            delete_media,
            read_game_log,
            save_settings,
            list_screenshots,
            list_shaders,
            open_folder,
            launch_game
        ])
        .run(tauri::generate_context!())
        .expect("LumSMP Launcher başlatılamadı");
}
