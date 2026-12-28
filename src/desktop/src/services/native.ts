import { invoke, isTauri } from '@tauri-apps/api/core'
import { listen } from '@tauri-apps/api/event'
import { currentMonitor, getCurrentWindow } from '@tauri-apps/api/window'
import { LogicalSize } from '@tauri-apps/api/dpi'
import {
  isPermissionGranted,
  onAction,
  requestPermission,
  sendNotification,
} from '@tauri-apps/plugin-notification'
import type { Notification } from '@web/types'
import {
  normalizeDesktopNavigationIntent,
  notificationNavigationIntent,
  type DesktopNavigationIntent,
  type StoredNotificationNavigation,
} from '../utils/desktopNavigation'

export const runningInTauri = isTauri()

/** 阶段 9：把前端日志写进 Rust 侧的 log 链（落盘到应用日志目录）。浏览器环境静默跳过。 */
export function writeAppLog(level: 'info' | 'warn' | 'error', message: string) {
  if (!runningInTauri) return
  void invoke('write_app_log', { level, message }).catch(() => {
    // 日志写入失败不能反过来影响业务
  })
}

const QUICK_TIMELINE_SIZE = { width: 468, height: 760 }
const WORKSPACE_MIN_SIZE = { width: 1024, height: 680 }
const QUICK_TIMELINE_MIN_SIZE = { width: 420, height: 600 }
const NATIVE_NAVIGATION_KEY = 'dayliane_desktop_notification_navigation'

type WindowSize = { width: number; height: number }

const WORKSPACE_GEOMETRY_KEY = 'dayliane_desktop_workspace_geometry'
let workspaceSize: WindowSize | null = null
let workspaceWasMaximized = false

try {
  const saved = JSON.parse(localStorage.getItem(WORKSPACE_GEOMETRY_KEY) || 'null')
  if (saved && Number.isFinite(saved.width)
    && saved.width >= QUICK_TIMELINE_MIN_SIZE.width && saved.width <= 4096
    && Number.isFinite(saved.height)
    && saved.height >= QUICK_TIMELINE_MIN_SIZE.height && saved.height <= 4096) {
    workspaceSize = { width: saved.width, height: saved.height }
    workspaceWasMaximized = saved.maximized === true
  }
} catch {
  // Invalid geometry is replaced after the next workspace resize.
}

function currentWindow() {
  return runningInTauri ? getCurrentWindow() : null
}

export async function minimizeWindow() {
  await currentWindow()?.minimize()
}

export async function toggleMaximizeWindow() {
  await currentWindow()?.toggleMaximize()
}

export async function closeWindow() {
  await currentWindow()?.close()
}

export async function startWindowDrag() {
  await currentWindow()?.startDragging()
}

export async function setWindowAlwaysOnTop(enabled: boolean) {
  await currentWindow()?.setAlwaysOnTop(enabled)
}

/**
 * Switches between the full workspace and the narrow quick-timeline window.
 * Browser previews keep the same responsive layout without attempting native APIs.
 */
export async function setQuickTimelineWindow(enabled: boolean) {
  const window = currentWindow()
  if (!window) return
  const monitor = await currentMonitor()
  const available = monitor?.workArea.size.toLogical(monitor.scaleFactor)
  const fitSize = (size: WindowSize) => new LogicalSize(
    Math.min(size.width, available?.width ?? size.width),
    Math.min(size.height, available?.height ?? size.height),
  )

  if (enabled) {
    const maximized = await window.isMaximized()
    if (maximized) await window.unmaximize()
    const [size, scaleFactor] = await Promise.all([window.innerSize(), window.scaleFactor()])
    const logicalSize = size.toLogical(scaleFactor)
    // A remembered quick window must retain the previous full-workspace geometry.
    if (logicalSize.width > QUICK_TIMELINE_SIZE.width * 1.25 || !workspaceSize) {
      workspaceSize = { width: logicalSize.width, height: logicalSize.height }
      workspaceWasMaximized = maximized
      localStorage.setItem(WORKSPACE_GEOMETRY_KEY, JSON.stringify({
        ...workspaceSize, maximized: workspaceWasMaximized,
      }))
    }
    await window.setMaximizable(false)
    await window.setMinSize(fitSize(QUICK_TIMELINE_MIN_SIZE))
    await window.setSize(fitSize(QUICK_TIMELINE_SIZE))
    return
  }

  await window.setMaximizable(true)
  await window.setMinSize(fitSize(WORKSPACE_MIN_SIZE))
  if (workspaceSize) await window.setSize(fitSize(workspaceSize))
  if (workspaceWasMaximized) await window.maximize()
  workspaceSize = null
  workspaceWasMaximized = false
}

export async function nativeNotificationGranted() {
  if (!runningInTauri) return false
  return isPermissionGranted()
}

export async function requestNativeNotificationPermission() {
  if (!runningInTauri) return 'unavailable' as const
  if (await isPermissionGranted()) return 'granted' as const
  const permission = await requestPermission()
  return permission === 'granted' ? 'granted' as const : 'denied' as const
}

function nativeNotificationId(id: number) {
  const normalized = Math.abs(Math.trunc(id)) % 2_147_483_647
  return normalized || 1
}

function readNavigationMap() {
  try {
    return JSON.parse(localStorage.getItem(NATIVE_NAVIGATION_KEY) || '{}') as Record<string, StoredNotificationNavigation>
  } catch {
    return {}
  }
}

function storeNotificationNavigation(id: number, intent: StoredNotificationNavigation) {
  const entries = Object.entries({ ...readNavigationMap(), [String(id)]: intent }).slice(-200)
  localStorage.setItem(NATIVE_NAVIGATION_KEY, JSON.stringify(Object.fromEntries(entries)))
}

export async function sendNativeNotification(item: Notification) {
  if (!runningInTauri || !(await isPermissionGranted())) return false
  const id = nativeNotificationId(item.id)
  storeNotificationNavigation(id, notificationNavigationIntent(item))
  try {
    sendNotification({ id, title: item.title, body: item.content, group: 'dayliane' })
    return true
  } catch {
    return false
  }
}

export async function setPendingSurveyTray(pending: boolean) {
  if (!runningInTauri) return false
  try {
    await invoke('set_pending_survey_menu', { pending })
    return true
  } catch {
    return false
  }
}

export async function autostartIsEnabled() {
  if (!runningInTauri) return false
  try {
    const { isEnabled } = await import('@tauri-apps/plugin-autostart')
    return await isEnabled()
  } catch {
    return false
  }
}

export async function setAutostartEnabled(enabled: boolean) {
  if (!runningInTauri) return false
  try {
    const { enable, disable } = await import('@tauri-apps/plugin-autostart')
    if (enabled) await enable()
    else await disable()
    return true
  } catch {
    return false
  }
}

/** Returns an empty string on success, otherwise a user-facing error message. */
export async function updateGlobalShortcut(shortcut: string) {
  if (!runningInTauri) return '仅桌面应用支持全局快捷键'
  try {
    await invoke('update_global_shortcut', { shortcut })
    return ''
  } catch (error) {
    return typeof error === 'string' ? error : '快捷键注册失败'
  }
}

/** 搜索启动器快捷键（默认 Ctrl+Alt+K）。 */
export async function updateSearchShortcut(shortcut: string) {
  if (!runningInTauri) return '仅桌面应用支持全局快捷键'
  try {
    await invoke('update_search_shortcut', { shortcut })
    return ''
  } catch (error) {
    return typeof error === 'string' ? error : '快捷键注册失败'
  }
}

/** 悬浮迷你待办窗口：懒创建，关闭即销毁。 */
export async function setMiniTodosVisible(visible: boolean) {
  if (!runningInTauri) return false
  try {
    await invoke('mini_todos_toggle', { show: visible })
    return true
  } catch {
    return false
  }
}

/** 悬浮窗跳转：唤起主窗口并转发导航意图（路由路径或 "quick-timeline"）。 */
export async function miniTodosNavigate(target: string) {
  if (!runningInTauri) return
  try {
    await invoke('mini_todos_navigate', { target })
  } catch {
    // Navigation remains optional when the main window is unavailable.
  }
}

export interface TrayTodoPayload {
  id: number
  kind: 'schedule' | 'team_task'
  title: string
  countdown: string
}

export interface TrayFocusPayload {
  running: boolean
  paused: boolean
  label: string
}

/** 推送最近待办到托盘菜单（倒计时 + 快速完成/专注入口）。 */
export async function updateTrayTodos(todos: TrayTodoPayload[]) {
  if (!runningInTauri) return
  try {
    await invoke('update_tray_todos', { todos })
  } catch {
    // Tray sync is best-effort.
  }
}

/** 推送专注状态到托盘菜单；null 表示未在专注。 */
export async function updateTrayFocus(focus: TrayFocusPayload | null) {
  if (!runningInTauri) return
  try {
    await invoke('update_tray_focus', { focus })
  } catch {
    // Tray sync is best-effort.
  }
}

export interface TrayCompleteTodoPayload {
  kind: 'schedule' | 'team_task'
  id: number
}

export interface TrayFocusCommandPayload {
  action: 'start' | 'toggle' | 'stop'
  kind?: 'schedule' | 'team_task'
  id?: number
}

/** 托盘"完成：xxx"菜单项点击。 */
export async function listenTrayCompleteTodo(handler: (payload: TrayCompleteTodoPayload) => void) {
  if (!runningInTauri) return () => {}
  return listen<TrayCompleteTodoPayload>('desktop:complete-todo', event => handler(event.payload))
}

/** 托盘专注菜单命令（start/toggle/stop）。 */
export async function listenTrayFocusCommand(handler: (payload: TrayFocusCommandPayload) => void) {
  if (!runningInTauri) return () => {}
  return listen<TrayFocusCommandPayload>('desktop:focus-command', event => handler(event.payload))
}

/** 专注开始/结束等主动提示（不走通知中心，直接发原生通知）。 */
export async function sendPlainNotification(title: string, body: string) {
  if (!runningInTauri) return false
  try {
    const plugin = await import('@tauri-apps/plugin-notification')
    const granted = (await plugin.isPermissionGranted()) || (await plugin.requestPermission()) === 'granted'
    if (!granted) return false
    plugin.sendNotification({ title, body })
    return true
  } catch {
    return false
  }
}

/** 未读/逾期角标：托盘 tooltip 全平台更新，任务栏角标在支持的平台生效。 */
export async function updateBadge(unread: number, overdue: number) {
  if (!runningInTauri) return
  try {
    await invoke('update_badge', { unread, overdue })
  } catch {
    // Badge sync is best-effort.
  }
}

/** 读取剪贴板文本（托盘"从剪贴板记日程"）。 */
export async function readClipboardText() {
  if (!runningInTauri) return ''
  try {
    const plugin = await import('@tauri-apps/plugin-clipboard-manager')
    return (await plugin.readText()) || ''
  } catch {
    return ''
  }
}

/** 托盘"从剪贴板记日程"菜单项点击。 */
export async function listenClipboardSchedule(handler: () => void) {
  if (!runningInTauri) return () => {}
  return listen('desktop:clipboard-schedule', () => handler())
}

export type OfflineCacheName = 'snapshots' | 'drafts'

/** 离线缓存读取（Rust 本地文件，app_data_dir）。 */
export async function offlineCacheRead(name: OfflineCacheName): Promise<string | null> {
  if (!runningInTauri) return null
  try {
    return await invoke<string | null>('offline_cache_read', { name })
  } catch {
    return null
  }
}

/** 离线缓存写入；失败静默（缓存是锦上添花）。 */
export async function offlineCacheWrite(name: OfflineCacheName, contents: string) {
  if (!runningInTauri) return false
  try {
    await invoke('offline_cache_write', { name, contents })
    return true
  } catch {
    return false
  }
}

export async function showMainWindow() {
  const window = currentWindow()
  if (!window) return
  await window.unminimize()
  await window.show()
  await window.setFocus()
}

export async function listenForDesktopNavigation(handler: (intent: DesktopNavigationIntent) => void | Promise<void>) {
  if (!runningInTauri) return async () => {}

  const cleanups: Array<() => void | Promise<void>> = []
  try {
    const unlisten = await listen<unknown>('desktop:navigate', event => {
      const intent = normalizeDesktopNavigationIntent(event.payload)
      if (intent) void handler(intent)
    })
    cleanups.push(unlisten)
  } catch {
    // Tray navigation remains optional when the platform event bridge is unavailable.
  }

  try {
    const listener = await onAction(options => {
      const intent = options.id == null ? null : readNavigationMap()[String(options.id)]
      if (intent) void showMainWindow().then(() => handler(intent))
    })
    cleanups.push(() => listener.unregister())
  } catch {
    // The in-app notification entry remains available without native action events.
  }

  try {
    const unlistenFocus = await currentWindow()?.onFocusChanged(event => {
      if (event.payload) void handler({ kind: 'refresh' })
    })
    if (unlistenFocus) cleanups.push(unlistenFocus)
  } catch {
    // Visibility and online listeners still refresh the application state.
  }

  return async () => {
    for (const cleanup of cleanups) await cleanup()
  }
}
