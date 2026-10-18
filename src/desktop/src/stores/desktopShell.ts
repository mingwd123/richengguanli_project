import { computed, ref } from 'vue'
import { useAppStore } from '@web/stores/app'
import {
  autostartIsEnabled,
  nativeNotificationGranted,
  requestNativeNotificationPermission,
  runningInTauri,
  setAutostartEnabled,
  setMiniTodosVisible,
  setQuickTimelineWindow,
  setWindowAlwaysOnTop,
  updateGlobalShortcut,
  updateSearchShortcut,
} from '../services/native'
import { clampOpacity } from '../utils/settings'

const OPACITY_KEY = 'dayliane_desktop_opacity'
const ALWAYS_ON_TOP_KEY = 'dayliane_desktop_always_on_top'
const NATIVE_NOTIFICATIONS_KEY = 'dayliane_desktop_native_notifications'
const QUICK_TIMELINE_KEY = 'dayliane_desktop_quick_timeline'
const THEME_FOLLOW_SYSTEM_KEY = 'dayliane_desktop_theme_follow_system'
const APP_THEME_KEY = 'dayliane_theme'
const GLOBAL_SHORTCUT_KEY = 'dayliane_desktop_global_shortcut'
const DEFAULT_GLOBAL_SHORTCUT = 'Ctrl+Alt+Space'
const SEARCH_SHORTCUT_KEY = 'dayliane_desktop_search_shortcut'
const DEFAULT_SEARCH_SHORTCUT = 'Ctrl+Alt+K'
const MINI_TODOS_KEY = 'dayliane_desktop_mini_todos'
const storage = typeof localStorage === 'undefined' ? null : localStorage

type NotificationPermissionState = 'unknown' | 'granted' | 'denied' | 'unavailable'
type QuickTimelineExitGuard = 'none' | 'confirm' | 'blocked'
export type QuickTimelineTarget =
  | { kind: 'timeline' }
  | { kind: 'fatigue-survey'; localDate?: string }

const settingsOpen = ref(false)
const opacity = ref(clampOpacity(Number(storage?.getItem(OPACITY_KEY) || 96)))
const alwaysOnTop = ref(storage?.getItem(ALWAYS_ON_TOP_KEY) === 'true')
const nativeNotificationsEnabled = ref(storage?.getItem(NATIVE_NOTIFICATIONS_KEY) !== 'false')
const quickTimeline = ref(storage?.getItem(QUICK_TIMELINE_KEY) === 'true')
const quickTimelineExitGuard = ref<QuickTimelineExitGuard>('none')
const quickTimelineExitMessage = ref('')
const pendingQuickTarget = ref<QuickTimelineTarget | null>(null)
const quickRefreshRevision = ref(0)
const notificationPermission = ref<NotificationPermissionState>(runningInTauri ? 'unknown' : 'unavailable')
const autostartEnabled = ref(false)
const followSystemTheme = ref(storage?.getItem(THEME_FOLLOW_SYSTEM_KEY) === 'true')
const globalShortcut = ref(storage?.getItem(GLOBAL_SHORTCUT_KEY) || DEFAULT_GLOBAL_SHORTCUT)
const globalShortcutError = ref('')
const searchShortcut = ref(storage?.getItem(SEARCH_SHORTCUT_KEY) || DEFAULT_SEARCH_SHORTCUT)
const searchShortcutError = ref('')
const searchLauncherOpen = ref(false)
const miniTodos = ref(storage?.getItem(MINI_TODOS_KEY) === 'true')
const clipboardScheduleText = ref('')
let initialized = false
let themeMedia: MediaQueryList | null = null

function applyOpacity() {
  document.documentElement.style.setProperty('--desktop-opacity', `${opacity.value}%`)
  document.documentElement.style.setProperty('--desktop-opacity-ratio', String(opacity.value / 100))
}

function systemTheme(): 'light' | 'dark' {
  if (typeof window === 'undefined' || !window.matchMedia) return 'light'
  return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'
}

function applyAppTheme(mode: 'light' | 'dark') {
  storage?.setItem(APP_THEME_KEY, mode)
  document.documentElement.dataset.theme = mode
  try {
    useAppStore().theme = mode
  } catch {
    // Pinia 尚未激活时仅写入存储与 DOM，store 初始化后会自行读取。
  }
}

function ensureSystemThemeListener() {
  if (themeMedia || typeof window === 'undefined' || !window.matchMedia) return
  themeMedia = window.matchMedia('(prefers-color-scheme: dark)')
  themeMedia.addEventListener('change', () => {
    if (followSystemTheme.value) applyAppTheme(systemTheme())
  })
}

export function useDesktopShell() {
  async function initialize() {
    if (initialized) return
    initialized = true
    document.documentElement.classList.add('desktop-environment')
    applyOpacity()
    ensureSystemThemeListener()
    if (followSystemTheme.value) applyAppTheme(systemTheme())
    if (runningInTauri) {
      await setWindowAlwaysOnTop(alwaysOnTop.value)
      if (quickTimeline.value) {
        try {
          await setQuickTimelineWindow(true)
        } catch {
          // Keep the remembered panel layout available even when native resizing fails.
        }
      }
      notificationPermission.value = await nativeNotificationGranted() ? 'granted' : 'unknown'
      autostartEnabled.value = await autostartIsEnabled()
      globalShortcutError.value = await updateGlobalShortcut(globalShortcut.value)
      searchShortcutError.value = await updateSearchShortcut(searchShortcut.value)
      if (miniTodos.value) await setMiniTodosVisible(true)
    }
  }

  function toggleSettings() {
    settingsOpen.value = !settingsOpen.value
  }

  function closeSettings() {
    settingsOpen.value = false
  }

  function setOpacity(value: number) {
    opacity.value = clampOpacity(value)
    storage?.setItem(OPACITY_KEY, String(opacity.value))
    applyOpacity()
  }

  async function setAlwaysOnTop(enabled: boolean) {
    alwaysOnTop.value = enabled
    storage?.setItem(ALWAYS_ON_TOP_KEY, String(enabled))
    await setWindowAlwaysOnTop(enabled)
  }

  async function setQuickTimeline(enabled: boolean) {
    if (quickTimeline.value === enabled) return
    if (!enabled && quickTimelineExitGuard.value === 'blocked') return false
    if (!enabled && quickTimelineExitGuard.value === 'confirm'
      && !window.confirm(quickTimelineExitMessage.value || '当前内容尚未保存，仍要切换到完整工作台吗？')) return false
    quickTimeline.value = enabled
    storage?.setItem(QUICK_TIMELINE_KEY, String(enabled))
    if (enabled) settingsOpen.value = false
    try {
      await setQuickTimelineWindow(enabled)
    } catch {
      // The panel remains usable when a platform denies native window resizing.
    }
    return true
  }

  function toggleQuickTimeline() {
    return setQuickTimeline(!quickTimeline.value)
  }

  function setQuickTimelineExitGuard(mode: QuickTimelineExitGuard, message = '') {
    quickTimelineExitGuard.value = mode
    quickTimelineExitMessage.value = message
  }

  function requestQuickTarget(target: QuickTimelineTarget) {
    pendingQuickTarget.value = target
  }

  function consumeQuickTarget(target: QuickTimelineTarget) {
    if (pendingQuickTarget.value === target) pendingQuickTarget.value = null
  }

  function requestQuickRefresh() {
    quickRefreshRevision.value += 1
  }

  async function requestNotificationPermission() {
    notificationPermission.value = await requestNativeNotificationPermission()
    if (notificationPermission.value === 'granted') setNativeNotificationsEnabled(true)
    return notificationPermission.value
  }

  function setNativeNotificationsEnabled(enabled: boolean) {
    nativeNotificationsEnabled.value = enabled
    storage?.setItem(NATIVE_NOTIFICATIONS_KEY, String(enabled))
  }

  async function setAutostart(enabled: boolean) {
    const applied = await setAutostartEnabled(enabled)
    if (applied) autostartEnabled.value = enabled
    return applied
  }

  /** 悬浮迷你待办：关闭时即使原生调用失败也更新记忆，避免状态卡住。 */
  async function setMiniTodos(enabled: boolean) {
    const applied = await setMiniTodosVisible(enabled)
    if (applied || !enabled) miniTodos.value = enabled
    storage?.setItem(MINI_TODOS_KEY, String(miniTodos.value))
    return applied
  }

  function setFollowSystemTheme(enabled: boolean) {
    followSystemTheme.value = enabled
    storage?.setItem(THEME_FOLLOW_SYSTEM_KEY, String(enabled))
    ensureSystemThemeListener()
    if (enabled) applyAppTheme(systemTheme())
  }

  /** 手动切换主题；开启“跟随系统主题”时先退出跟随，保留手动覆盖。 */
  function toggleThemeManual() {
    if (followSystemTheme.value) setFollowSystemTheme(false)
    try {
      useAppStore().toggleTheme()
    } catch {
      const current = (storage?.getItem(APP_THEME_KEY) || 'light') === 'dark' ? 'dark' : 'light'
      applyAppTheme(current === 'dark' ? 'light' : 'dark')
    }
  }

  async function setGlobalShortcut(value: string) {
    const shortcut = value.trim() || DEFAULT_GLOBAL_SHORTCUT
    const error = await updateGlobalShortcut(shortcut)
    if (error) {
      globalShortcutError.value = error
      return false
    }
    globalShortcut.value = shortcut
    globalShortcutError.value = ''
    storage?.setItem(GLOBAL_SHORTCUT_KEY, shortcut)
    return true
  }

  async function setSearchShortcut(value: string) {
    const shortcut = value.trim() || DEFAULT_SEARCH_SHORTCUT
    const error = await updateSearchShortcut(shortcut)
    if (error) {
      searchShortcutError.value = error
      return false
    }
    searchShortcut.value = shortcut
    searchShortcutError.value = ''
    storage?.setItem(SEARCH_SHORTCUT_KEY, shortcut)
    return true
  }

  function openSearchLauncher() {
    searchLauncherOpen.value = true
  }

  function closeSearchLauncher() {
    searchLauncherOpen.value = false
  }

  /** 托盘“从剪贴板记日程”：暂存剪贴板文本，快捷时间轴打开后消费并预填。 */
  function requestClipboardSchedule(text: string) {
    clipboardScheduleText.value = text
  }

  function consumeClipboardSchedule() {
    const text = clipboardScheduleText.value
    clipboardScheduleText.value = ''
    return text
  }

  return {
    settingsOpen,
    opacity,
    alwaysOnTop,
    nativeNotificationsEnabled,
    quickTimeline,
    quickTimelineExitGuard,
    pendingQuickTarget,
    quickRefreshRevision,
    notificationPermission,
    autostartEnabled,
    followSystemTheme,
    globalShortcut,
    globalShortcutError,
    searchShortcut,
    searchShortcutError,
    searchLauncherOpen,
    miniTodos,
    clipboardScheduleText,
    runningInTauri: computed(() => runningInTauri),
    initialize,
    toggleSettings,
    closeSettings,
    setOpacity,
    setAlwaysOnTop,
    setQuickTimeline,
    toggleQuickTimeline,
    setQuickTimelineExitGuard,
    requestQuickTarget,
    consumeQuickTarget,
    requestQuickRefresh,
    requestNotificationPermission,
    setNativeNotificationsEnabled,
    setAutostart,
    setMiniTodos,
    setFollowSystemTheme,
    toggleThemeManual,
    setGlobalShortcut,
    setSearchShortcut,
    openSearchLauncher,
    closeSearchLauncher,
    requestClipboardSchedule,
    consumeClipboardSchedule,
  }
}
