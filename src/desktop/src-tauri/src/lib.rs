use std::sync::Mutex;
use tauri::{
    image::Image,
    menu::{Menu, MenuItem, PredefinedMenuItem},
    tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent},
    AppHandle, Emitter, Manager, WindowEvent, Wry,
};
use tauri_plugin_global_shortcut::{GlobalShortcutExt, Shortcut, ShortcutState};
use tauri_plugin_autostart::Builder as AutostartBuilder;
use tauri_plugin_window_state::StateFlags;

const MAIN_WINDOW_LABEL: &str = "main";
const PET_LABEL: &str = "cat-pet";
const MINI_TODOS_WINDOW_LABEL: &str = "mini-todos";
const TRAY_ID: &str = "main-tray";
const MENU_WORKSPACE_ID: &str = "workspace";
const MENU_QUICK_TIMELINE_ID: &str = "quick-timeline";
const MENU_FATIGUE_SURVEY_ID: &str = "fatigue-survey";
const MENU_QUIT_ID: &str = "quit";
const MENU_CLIPBOARD_SCHEDULE_ID: &str = "clipboard-schedule";
const FOCUS_TOGGLE_ID: &str = "focus:toggle";
const FOCUS_STOP_ID: &str = "focus:stop";
const MAX_TRAY_TODOS: usize = 3;

/// 待办条目：标题与倒计时文案均由前端（后端物化数据 + 用户时区）计算，
/// Rust 层只展示，不展开 RRULE。
#[derive(Clone, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
struct TrayTodoPayload {
    id: i64,
    kind: String,
    title: String,
    countdown: String,
}

/// 专注状态：label 形如 "专注 12:30 · 写周报"，由前端按剩余时间生成。
#[derive(Clone, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
struct TrayFocusPayload {
    running: bool,
    paused: bool,
    label: String,
}

#[derive(Default)]
struct TrayDynamicState {
    todos: Vec<TrayTodoPayload>,
    focus: Option<TrayFocusPayload>,
    pending_survey: bool,
}

/// 两个全局快捷键：quick = 快速录入，search = 搜索启动器。
#[derive(Default)]
struct GlobalShortcutState {
    quick: Option<Shortcut>,
    search: Option<Shortcut>,
}

impl GlobalShortcutState {
    fn matches(&self, shortcut: &Shortcut, kind: &str) -> bool {
        let target = if kind == "quick" { &self.quick } else { &self.search };
        target.as_ref().is_some_and(|stored| stored == shortcut)
    }

    fn replace(
        &mut self,
        kind: &str,
        shortcut: Shortcut,
        mut register: impl FnMut(Shortcut) -> Result<(), String>,
        mut unregister: impl FnMut(Shortcut) -> Result<(), String>,
    ) -> Result<(), String> {
        let (current, other) = if kind == "quick" {
            (&mut self.quick, &self.search)
        } else {
            (&mut self.search, &self.quick)
        };
        if other.as_ref() == Some(&shortcut) {
            return Err("快速录入与搜索启动器快捷键不能相同".to_string());
        }
        if current.as_ref() == Some(&shortcut) {
            return Ok(());
        }
        // Keep the previous registration until the replacement is available.
        register(shortcut)?;
        if let Some(previous) = current {
            if let Err(error) = unregister(*previous) {
                let _ = unregister(shortcut);
                return Err(error);
            }
        }
        *current = Some(shortcut);
        Ok(())
    }
}

fn show_main_window(app: &AppHandle) {
    if let Some(window) = app.get_webview_window(MAIN_WINDOW_LABEL) {
        let _ = window.unminimize();
        let _ = window.show();
        let _ = window.set_focus();
    }
}

fn navigate_from_tray(app: &AppHandle, target: &str) {
    show_main_window(app);
    let _ = app.emit("desktop:navigate", target);
}

fn build_tray_menu(app: &AppHandle, state: &TrayDynamicState) -> tauri::Result<Menu<Wry>> {
    let workspace = MenuItem::with_id(app, MENU_WORKSPACE_ID, "打开工作台", true, None::<&str>)?;
    let quick_timeline = MenuItem::with_id(app, MENU_QUICK_TIMELINE_ID, "快捷时间轴", true, None::<&str>)?;
    let clipboard_schedule = MenuItem::with_id(
        app,
        MENU_CLIPBOARD_SCHEDULE_ID,
        "从剪贴板记日程",
        true,
        None::<&str>,
    )?;
    let countdown_text = state
        .todos
        .first()
        .map(|todo| format!("⏰ {} · {}", todo.title, todo.countdown))
        .unwrap_or_else(|| "今日无待办".to_string());
    let countdown = MenuItem::with_id(app, "tray-countdown", countdown_text, false, None::<&str>)?;
    let sep_top = PredefinedMenuItem::separator(app)?;

    let mut items: Vec<&dyn tauri::menu::IsMenuItem<Wry>> =
        vec![&workspace, &quick_timeline, &clipboard_schedule, &sep_top, &countdown];

    let mut owned: Vec<MenuItem<Wry>> = Vec::new();
    for todo in state.todos.iter().take(MAX_TRAY_TODOS) {
        owned.push(MenuItem::with_id(
            app,
            format!("complete:{}:{}", todo.kind, todo.id),
            format!("完成：{}", todo.title),
            true,
            None::<&str>,
        )?);
        owned.push(MenuItem::with_id(
            app,
            format!("focus:{}:{}", todo.kind, todo.id),
            format!("专注：{}", todo.title),
            true,
            None::<&str>,
        )?);
    }

    let sep_focus = PredefinedMenuItem::separator(app)?;
    let (status_text, focus_running) = match &state.focus {
        Some(focus) if focus.running => (
            format!("{} {}", if focus.paused { "⏸" } else { "▶" }, focus.label),
            true,
        ),
        _ => ("未在专注".to_string(), false),
    };
    let status = MenuItem::with_id(app, "tray-focus-status", status_text, false, None::<&str>)?;
    let toggle_label = match &state.focus {
        Some(focus) if focus.paused => "继续专注",
        _ => "暂停专注",
    };
    let toggle = MenuItem::with_id(app, FOCUS_TOGGLE_ID, toggle_label, focus_running, None::<&str>)?;
    let stop = MenuItem::with_id(app, FOCUS_STOP_ID, "结束专注", focus_running, None::<&str>)?;
    let sep_bottom = PredefinedMenuItem::separator(app)?;
    let fatigue_survey = MenuItem::with_id(
        app,
        MENU_FATIGUE_SURVEY_ID,
        "填写今日日终调查",
        state.pending_survey,
        None::<&str>,
    )?;
    let quit = MenuItem::with_id(app, MENU_QUIT_ID, "退出", true, None::<&str>)?;

    for item in &owned {
        items.push(item);
    }
    items.extend([&sep_focus as &dyn tauri::menu::IsMenuItem<Wry>, &status, &toggle, &stop, &sep_bottom, &fatigue_survey, &quit]);
    Menu::with_items(app, &items)
}

fn refresh_tray_menu(app: &AppHandle) {
    let state = app.state::<Mutex<TrayDynamicState>>();
    let state = state.lock().unwrap();
    if let Some(tray) = app.tray_by_id(TRAY_ID) {
        if let Ok(menu) = build_tray_menu(app, &state) {
            let _ = tray.set_menu(Some(menu));
        }
    }
}

#[tauri::command]
fn set_pending_survey_menu(app: AppHandle, pending: bool) -> Result<(), String> {
    {
        let state = app.state::<Mutex<TrayDynamicState>>();
        state.lock().unwrap().pending_survey = pending;
    }
    refresh_tray_menu(&app);
    Ok(())
}

/// 阶段 9：前端异常落盘。前端只通过这个命令写日志，避免额外引入 npm 侧的 log 插件包。
#[tauri::command]
fn write_app_log(level: String, message: String) {
    match level.as_str() {
        "error" => tauri_plugin_log::log::error!("{message}"),
        "warn" => tauri_plugin_log::log::warn!("{message}"),
        _ => tauri_plugin_log::log::info!("{message}"),
    }
}

/// 前端推送未读/逾期数量：托盘 tooltip 始终更新；任务栏角标在支持的平台
///（macOS Dock / Linux）生效，Windows 不支持 overlay 时静默跳过。
#[tauri::command]
fn update_badge(app: AppHandle, unread: i64, overdue: i64) -> Result<(), String> {
    if let Some(tray) = app.tray_by_id(TRAY_ID) {
        let tooltip = if unread + overdue > 0 {
            format!("Dayliane · 未读 {unread} · 逾期 {overdue}")
        } else {
            "Dayliane".to_string()
        };
        let _ = tray.set_tooltip(Some(&tooltip));
    }
    if let Some(window) = app.get_webview_window(MAIN_WINDOW_LABEL) {
        let total = unread + overdue;
        let _ = window.set_badge_count(if total > 0 { Some(total) } else { None });
    }
    Ok(())
}

/// 前端推送最近待办（含倒计时文案），托盘展示倒计时并提供快速完成/专注入口。
#[tauri::command]
fn update_tray_todos(app: AppHandle, todos: Vec<TrayTodoPayload>) -> Result<(), String> {
    {
        let state = app.state::<Mutex<TrayDynamicState>>();
        state.lock().unwrap().todos = todos;
    }
    refresh_tray_menu(&app);
    Ok(())
}

/// 前端推送专注状态；`focus = null` 表示未在专注。
#[tauri::command]
fn update_tray_focus(app: AppHandle, focus: Option<TrayFocusPayload>) -> Result<(), String> {
    {
        let state = app.state::<Mutex<TrayDynamicState>>();
        state.lock().unwrap().focus = focus;
    }
    refresh_tray_menu(&app);
    Ok(())
}

/// Replaces the registered global quick-entry shortcut. The frontend persists the
/// user's choice and invokes this on startup and whenever the shortcut changes.
#[tauri::command]
async fn update_global_shortcut(app: AppHandle, shortcut: String) -> Result<(), String> {
    update_shortcut(&app, "quick", &shortcut)
}

/// Replaces the registered global search-launcher shortcut.
#[tauri::command]
async fn update_search_shortcut(app: AppHandle, shortcut: String) -> Result<(), String> {
    update_shortcut(&app, "search", &shortcut)
}

fn update_shortcut(app: &AppHandle, kind: &str, shortcut: &str) -> Result<(), String> {
    let parsed: Shortcut = shortcut
        .parse()
        .map_err(|error| format!("无法识别的快捷键“{shortcut}”：{error}"))?;
    let state = app.state::<Mutex<GlobalShortcutState>>();
    let mut state = state.lock().unwrap();
    let manager = app.global_shortcut();
    state.replace(
        kind,
        parsed,
        |candidate| manager.register(candidate)
            .map_err(|error| format!("快捷键注册失败，可能与系统或其他应用冲突：{error}")),
        |candidate| manager.unregister(candidate).map_err(|error| error.to_string()),
    )
}

// Keep the pet inside the current monitor work area, including negative origins.
fn pet_bounds(start: i32, available: u32, size: u32, value: i32, snap: i32) -> i32 {
    let last = start + available.saturating_sub(size) as i32;
    if value <= start + snap {
        start
    } else if value >= last - snap {
        last
    } else {
        value
    }
}

#[tauri::command]
async fn pet_layout(
    app: AppHandle,
    expanded: bool,
    percent: u32,
    saved: Option<(i32, i32)>,
) -> Result<(i32, i32), String> {
    let window = app.get_webview_window(PET_LABEL).ok_or("桌宠已关闭")?;
    let monitors = window.available_monitors().map_err(|e| e.to_string())?;
    let target = saved
        .and_then(|(x, y)| {
            monitors.iter().find(|m| {
                let a = m.work_area();
                x >= a.position.x
                    && x.abs_diff(a.position.x) < a.size.width
                    && y >= a.position.y
                    && y.abs_diff(a.position.y) < a.size.height
            })
        })
        .cloned();
    let restore = target.is_some();
    let monitor = target
        .or(window.current_monitor().map_err(|e| e.to_string())?)
        .or(app.primary_monitor().map_err(|e| e.to_string())?)
        .ok_or("找不到显示器")?;
    let area = monitor.work_area();
    let scale = monitor.scale_factor();
    let zoom = percent.clamp(75, 200) as f64 / 100.;
    let (w, h) = if expanded {
        (254., 344.)
    } else {
        (144. * zoom, 154. * zoom)
    };
    let width = (w * scale).round() as u32;
    let height = (h * scale).round() as u32;
    let old = window.outer_position().map_err(|e| e.to_string())?;
    let size = window.outer_size().map_err(|e| e.to_string())?;
    let (x, y) = match saved {
        Some(point) if restore => point,
        Some(_) => (
            area.position.x + area.size.width.saturating_sub(width) as i32 - 36,
            area.position.y + area.size.height.saturating_sub(height) as i32 - 40,
        ),
        None => (
            old.x + (size.width as i32 - width as i32) / 2,
            old.y + size.height as i32 - height as i32,
        ),
    };
    let snap = (14.0 * scale) as i32;
    let pos = tauri::PhysicalPosition::new(
        pet_bounds(area.position.x, area.size.width, width, x, snap),
        pet_bounds(area.position.y, area.size.height, height, y, snap),
    );
    if size.width != width || size.height != height {
        window
            .set_size(tauri::PhysicalSize::new(width, height))
            .map_err(|e| e.to_string())?;
    }
    if pos != old {
        window.set_position(pos).map_err(|e| e.to_string())?;
    }
    Ok((pos.x, pos.y))
}

#[tauri::command]
async fn pet_stride(app: AppHandle, direction: i32) -> Result<bool, String> {
    let w = app.get_webview_window(PET_LABEL).ok_or("已关闭")?;
    let m = w
        .current_monitor()
        .map_err(|e| e.to_string())?
        .ok_or("找不到显示器")?;
    let area = m.work_area();
    let mut pos = w.outer_position().map_err(|e| e.to_string())?;
    let size = w.outer_size().map_err(|e| e.to_string())?;
    let bottom = area.position.y + area.size.height.saturating_sub(size.height) as i32;
    if (pos.y - bottom).abs() > 80 {
        return Ok(false);
    }
    let x = pet_bounds(
        area.position.x,
        area.size.width,
        size.width,
        pos.x + direction.signum() * (3. * m.scale_factor()).round() as i32,
        0,
    );
    if x == pos.x {
        return Ok(false);
    }
    pos.x = x;
    w.set_position(pos).map_err(|e| e.to_string())?;
    Ok(true)
}

#[cfg(windows)]
fn fullscreen_on(m: &tauri::Monitor) -> bool {
    #[link(name = "user32")]
    extern "system" {
        fn GetForegroundWindow() -> isize;
        fn GetShellWindow() -> isize;
        fn GetWindowRect(hwnd: isize, rect: *mut i32) -> i32;
        fn GetClassNameW(hwnd: isize, name: *mut u16, n: i32) -> i32;
    }
    let mut rect = [0i32; 4];
    let mut class = [0u16; 80];
    unsafe {
        let handle = GetForegroundWindow();
        if handle == 0
            || handle == GetShellWindow()
            || GetWindowRect(handle, rect.as_mut_ptr()) == 0
        {
            return false;
        }
        let len = GetClassNameW(handle, class.as_mut_ptr(), 80);
        if matches!(
            String::from_utf16_lossy(&class[..len as usize]).as_str(),
            "WorkerW" | "Progman"
        ) {
            return false;
        }
    }
    let pos = m.position();
    rect[0] <= pos.x
        && rect[1] <= pos.y
        && rect[2] >= pos.x + m.size().width as i32
        && rect[3] >= pos.y + m.size().height as i32
}

// Only the elapsed idle time is needed. No input events or window titles are stored.
#[cfg(windows)]
fn pet_idle_seconds() -> u32 {
    #[repr(C)]
    struct LastInput {
        size: u32,
        tick: u32,
    }
    #[link(name = "user32")]
    extern "system" {
        fn GetLastInputInfo(input: *mut LastInput) -> i32;
    }
    #[link(name = "kernel32")]
    extern "system" {
        fn GetTickCount() -> u32;
    }
    let mut info = LastInput {
        size: std::mem::size_of::<LastInput>() as u32,
        tick: 0,
    };
    unsafe {
        if GetLastInputInfo(&mut info) == 0 {
            return 0;
        }
        GetTickCount().wrapping_sub(info.tick) / 1000
    }
}

#[tauri::command]
async fn pet_environment(
    app: AppHandle,
    passthrough: bool,
    auto_hide: bool,
) -> Result<u32, String> {
    if let Some(w) = app.get_webview_window(PET_LABEL) {
        w.set_ignore_cursor_events(passthrough)
            .map_err(|e| e.to_string())?;
        #[cfg(windows)]
        if let Some(m) = w.current_monitor().map_err(|e| e.to_string())? {
            let hidden = auto_hide && fullscreen_on(&m);
            if hidden == w.is_visible().map_err(|e| e.to_string())? {
                if hidden { w.hide() } else { w.show() }.map_err(|e| e.to_string())?;
            }
        }
    }
    #[cfg(windows)]
    return Ok(pet_idle_seconds());
    #[cfg(not(windows))]
    Ok(0)
}

#[tauri::command]
async fn pet_toggle(app: AppHandle, show: bool) -> Result<(), String> {
    if let Some(window) = app.get_webview_window(PET_LABEL) {
        return if show {
            window.show()
        } else {
            window.destroy()
        }
        .map_err(|e| e.to_string());
    }
    if !show {
        return Ok(());
    }
    let window = tauri::WebviewWindowBuilder::new(
        &app,
        PET_LABEL,
        tauri::WebviewUrl::App("index.html#/cat-pet".into()),
    )
    .title("Dayliane · 猫猫陪伴")
    .decorations(false)
    .transparent(true)
    .shadow(false)
    .resizable(false)
    .skip_taskbar(true)
    .always_on_top(true)
    .visible(false)
    .focused(false)
    .inner_size(144.0, 154.0)
    .build()
    .map_err(|e| e.to_string())?;
    pet_layout(app, false, 100, Some((-100000, -100000))).await?;
    window.show().map_err(|e| e.to_string())
}

/// Shows or closes the floating mini-todos window. The window is created lazily
/// and destroyed on close so it never lingers in the taskbar.
#[tauri::command]
fn mini_todos_toggle(app: AppHandle, show: bool) -> Result<(), String> {
    if show {
        if let Some(window) = app.get_webview_window(MINI_TODOS_WINDOW_LABEL) {
            let _ = window.show();
            let _ = window.set_focus();
            return Ok(());
        }
        let window = tauri::WebviewWindowBuilder::new(
            &app,
            MINI_TODOS_WINDOW_LABEL,
            tauri::WebviewUrl::App("index.html#/mini-todos".into()),
        )
        .title("今日待办")
        .decorations(false)
        .always_on_top(true)
        .skip_taskbar(true)
        .resizable(false)
        .inner_size(300.0, 380.0)
        .build()
        .map_err(|error| format!("创建悬浮待办窗口失败：{error}"))?;
        let _ = window.show();
    } else if let Some(window) = app.get_webview_window(MINI_TODOS_WINDOW_LABEL) {
        let _ = window.close();
    }
    Ok(())
}

/// Bridge for the mini-todos window: focuses the main window and forwards a
/// navigation intent. `target` is either a route path or "quick-timeline".
#[tauri::command]
fn mini_todos_navigate(app: AppHandle, target: String) -> Result<(), String> {
    show_main_window(&app);
    if target == "quick-timeline" {
        app.emit("desktop:navigate", target)
    } else {
        app.emit(
            "desktop:navigate",
            serde_json::json!({ "kind": "route", "targetRoute": target }),
        )
    }
    .map_err(|error| error.to_string())
}

/// 离线缓存（阶段 7）：本地文件持久化。文件名白名单，存于应用数据目录。
fn offline_cache_path(app: &AppHandle, name: &str) -> Result<std::path::PathBuf, String> {
    let file = match name {
        "snapshots" => "offline-snapshots.json",
        "drafts" => "offline-drafts.json",
        _ => return Err("未知的离线缓存文件".to_string()),
    };
    let dir = app
        .path()
        .app_data_dir()
        .map_err(|error| format!("无法定位应用数据目录：{error}"))?;
    std::fs::create_dir_all(&dir).map_err(|error| format!("创建应用数据目录失败：{error}"))?;
    Ok(dir.join(file))
}

#[tauri::command]
fn offline_cache_read(app: AppHandle, name: String) -> Result<Option<String>, String> {
    let path = offline_cache_path(&app, &name)?;
    match std::fs::read_to_string(path) {
        Ok(contents) => Ok(Some(contents)),
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => Ok(None),
        Err(error) => Err(format!("读取离线缓存失败：{error}")),
    }
}

#[tauri::command]
fn offline_cache_write(app: AppHandle, name: String, contents: String) -> Result<(), String> {
    let path = offline_cache_path(&app, &name)?;
    std::fs::write(path, contents).map_err(|error| format!("写入离线缓存失败：{error}"))
}

fn create_tray_icon() -> Image<'static> {
    const SIZE: u32 = 32;
    let mut rgba = vec![0_u8; (SIZE * SIZE * 4) as usize];

    for y in 0..SIZE {
        for x in 0..SIZE {
            let dx = x as i32 - 15;
            let dy = y as i32 - 15;
            let inside_circle = dx * dx + dy * dy <= 14 * 14;
            let clock_hand = (x == 15 && (8..=16).contains(&y))
                || (y == 15 && (15..=22).contains(&x));
            let offset = ((y * SIZE + x) * 4) as usize;

            if inside_circle {
                let color = if clock_hand {
                    [255, 255, 255, 255]
                } else {
                    [47, 128, 237, 255]
                };
                rgba[offset..offset + 4].copy_from_slice(&color);
            }
        }
    }

    Image::new_owned(rgba, SIZE, SIZE)
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    // 阶段 9：Rust panic 不会自动进 log 链，这里显式接进去，
    // 同时保留 stderr 输出，便于开发期直接在终端看到。
    std::panic::set_hook(Box::new(|info| {
        eprintln!("panic: {info}");
        tauri_plugin_log::log::error!("panic: {info}");
    }));
    tauri::Builder::default()
        .plugin(tauri_plugin_single_instance::init(|app, _args, _cwd| {
            if let Some(window) = app.get_webview_window(MAIN_WINDOW_LABEL) {
                let _ = window.unminimize();
                let _ = window.show();
                let _ = window.set_focus();
            }
        }))
        .plugin(
            tauri_plugin_window_state::Builder::default()
                .with_state_flags(StateFlags::SIZE | StateFlags::POSITION | StateFlags::MAXIMIZED)
                .with_denylist(&[MINI_TODOS_WINDOW_LABEL,PET_LABEL])
                .skip_initial_state(MAIN_WINDOW_LABEL)
                .build(),
        )
        .plugin(
            AutostartBuilder::new()
                .arg("--background")
                .build(),
        )
        .plugin(
            tauri_plugin_global_shortcut::Builder::new()
                .with_handler(|app, shortcut, event| {
                    if event.state != ShortcutState::Pressed {
                        return;
                    }
                    let state = app.state::<Mutex<GlobalShortcutState>>();
                    let state = state.lock().unwrap();
                    if let Some(window) = app.get_webview_window(MAIN_WINDOW_LABEL) {
                        let _ = window.unminimize();
                        let _ = window.set_focus();
                    }
                    if state.matches(shortcut, "search") {
                        let _ = app.emit("desktop:navigate", "search-launcher");
                    } else {
                        let _ = app.emit("desktop:navigate", "quick-timeline");
                    }
                })
                .build(),
        )
        .plugin(tauri_plugin_notification::init())
        .plugin(tauri_plugin_clipboard_manager::init())
        // 崩溃 / 运行日志落盘（阶段 9）：写入应用日志目录，单文件 2MB 后轮转。
        .plugin(
            tauri_plugin_log::Builder::new()
                .level(tauri_plugin_log::log::LevelFilter::Info)
                .target(tauri_plugin_log::Target::new(
                    tauri_plugin_log::TargetKind::LogDir { file_name: Some("dayliane".to_string()) },
                ))
                .max_file_size(2 * 1024 * 1024)
                .build(),
        )
        .invoke_handler(tauri::generate_handler![
            set_pending_survey_menu,
            write_app_log,
            update_global_shortcut,
            update_search_shortcut,
            update_badge,
            update_tray_todos,
            update_tray_focus,
            pet_toggle,
            pet_layout,
            pet_environment,
            pet_stride,
            mini_todos_toggle,
            mini_todos_navigate,
            offline_cache_read,
            offline_cache_write
        ])
        .setup(|app| {
            // http 插件初始化在部分安全软件环境下会被拒绝（os error 5），
            // 而 builder 链上的 .plugin() 失败会让整个应用直接崩掉。
            // 这里改为在 setup 中注册并降级为告警：本地 API 请求走 WebView 的 browserFetch
            // （后端 CORS 已放行 tauri.localhost），插件不可用不应导致应用无法启动。
            if let Err(err) = app.handle().plugin(tauri_plugin_http::init()) {
                eprintln!("http plugin init failed, falling back to webview fetch: {err}");
            }
            if let Some(window) = app.get_webview_window(MAIN_WINDOW_LABEL) {
                if let Ok(Some(monitor)) = window.current_monitor() {
                    let available = monitor.work_area().size;
                    let scale = monitor.scale_factor();
                    let work_width = available.width as f64 / scale;
                    let work_height = available.height as f64 / scale;
                    let width = 1280.0_f64.min(work_width).max(800.0_f64.min(work_width));
                    let height = 800.0_f64.min(work_height).max(600.0_f64.min(work_height));
                    let _ = window.set_min_size(Some(tauri::LogicalSize::new(
                        800.0_f64.min(work_width),
                        600.0_f64.min(work_height),
                    )));
                    let _ = window.set_size(tauri::LogicalSize::new(width, height));
                    let _ = window.center();
                }
                if !std::env::args().any(|arg| arg == "--background") {
                    let _ = window.show();
                }
            }
            app.manage(Mutex::new(TrayDynamicState::default()));
            app.manage(Mutex::new(GlobalShortcutState::default()));
            let menu = build_tray_menu(app.handle(), &TrayDynamicState::default())?;

            TrayIconBuilder::with_id(TRAY_ID)
                .icon(create_tray_icon())
                .tooltip("Dayliane")
                .menu(&menu)
                .show_menu_on_left_click(false)
                .on_menu_event(|app, event| {
                    let id = event.id.as_ref();
                    match id {
                        MENU_WORKSPACE_ID => navigate_from_tray(app, "workspace"),
                        MENU_QUICK_TIMELINE_ID => navigate_from_tray(app, "quick-timeline"),
                        MENU_FATIGUE_SURVEY_ID => navigate_from_tray(app, "fatigue-survey"),
                        MENU_CLIPBOARD_SCHEDULE_ID => {
                            let _ = app.emit("desktop:clipboard-schedule", ());
                        }
                        MENU_QUIT_ID => app.exit(0),
                        FOCUS_TOGGLE_ID => {
                            let _ = app.emit("desktop:focus-command", serde_json::json!({ "action": "toggle" }));
                        }
                        FOCUS_STOP_ID => {
                            let _ = app.emit("desktop:focus-command", serde_json::json!({ "action": "stop" }));
                        }
                        _ => {
                            let mut parts = id.splitn(3, ':');
                            match (parts.next(), parts.next(), parts.next()) {
                                (Some("complete"), Some(kind), Some(raw_id)) => {
                                    if let Ok(todo_id) = raw_id.parse::<i64>() {
                                        let _ = app.emit(
                                            "desktop:complete-todo",
                                            serde_json::json!({ "kind": kind, "id": todo_id }),
                                        );
                                    }
                                }
                                (Some("focus"), Some(kind), Some(raw_id)) => {
                                    if let Ok(todo_id) = raw_id.parse::<i64>() {
                                        let _ = app.emit(
                                            "desktop:focus-command",
                                            serde_json::json!({ "action": "start", "kind": kind, "id": todo_id }),
                                        );
                                    }
                                }
                                _ => {}
                            }
                        }
                    }
                })
                .on_tray_icon_event(|tray, event| {
                    if let TrayIconEvent::Click {
                        button: MouseButton::Left,
                        button_state: MouseButtonState::Up,
                        ..
                    } = event
                    {
                        show_main_window(tray.app_handle());
                    }
                })
                .build(app)?;

            Ok(())
        })
        .on_window_event(|window, event| {
            if window.label() == MAIN_WINDOW_LABEL {
                if let WindowEvent::CloseRequested { api, .. } = event {
                    api.prevent_close();
                    let _ = window.hide();
                }
            }
        })
        .run(tauri::generate_context!())
        .expect("failed to run Dayliane desktop application");
}

#[cfg(test)]
mod tests {
    use super::*;

    fn shortcuts() -> GlobalShortcutState {
        GlobalShortcutState {
            quick: Some("Ctrl+Alt+Space".parse().unwrap()),
            search: Some("Ctrl+Alt+K".parse().unwrap()),
        }
    }

    #[test]
    fn conflicting_shortcut_preserves_both_registrations() {
        let mut state = shortcuts();
        let previous = state.quick;
        let result = state.replace("quick", state.search.unwrap(),
            |_| panic!("must reject before registering"),
            |_| panic!("must preserve existing registrations"));
        assert!(result.is_err());
        assert_eq!(state.quick, previous);
    }

    #[test]
    fn failed_registration_preserves_previous_shortcut() {
        let mut state = shortcuts();
        let previous = state.quick;
        let result = state.replace("quick", "Ctrl+Alt+J".parse().unwrap(),
            |_| Err("occupied".to_string()),
            |_| panic!("must preserve the previous shortcut"));
        assert!(result.is_err());
        assert_eq!(state.quick, previous);
    }

    #[test]
    fn replacement_only_unregisters_the_changed_shortcut() {
        let mut state = shortcuts();
        let previous = state.quick.unwrap();
        let search = state.search;
        let replacement = "Ctrl+Alt+J".parse().unwrap();
        state.replace("quick", replacement, |_| Ok(()), |candidate| {
            assert_eq!(candidate, previous);
            Ok(())
        }).unwrap();
        assert_eq!(state.quick, Some(replacement));
        assert_eq!(state.search, search);
    }

    #[test]
    fn failed_unregister_rolls_back_the_new_registration() {
        let mut state = shortcuts();
        let previous = state.quick.unwrap();
        let replacement = "Ctrl+Alt+J".parse().unwrap();
        let mut removed = Vec::new();
        let result = state.replace("quick", replacement, |_| Ok(()), |candidate| {
            removed.push(candidate);
            if candidate == previous { Err("unregister failed".to_string()) } else { Ok(()) }
        });
        assert!(result.is_err());
        assert_eq!(state.quick, Some(previous));
        assert_eq!(removed, vec![previous, replacement]);
    }

    #[test]
    fn unchanged_shortcut_does_not_register_again() {
        let mut state = shortcuts();
        state.replace("quick", state.quick.unwrap(),
            |_| panic!("already registered"),
            |_| panic!("must preserve existing registration")).unwrap();
    }
}

#[test]
fn pet_snaps_on_negative_and_small_displays() {
    assert_eq!(pet_bounds(-1920,1920,144,-1910,14),-1920);
    assert_eq!(pet_bounds(-1920,1920,144,-154,14),-144);
    assert_eq!(pet_bounds(0,90,144,64,14),0);
    assert_eq!(pet_bounds(0,1920,144,140,14),140);
}
