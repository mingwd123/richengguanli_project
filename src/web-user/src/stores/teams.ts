import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { useAppStore } from './app'

/** 团队模块关闭时后端返回的统一业务标识。 */
export const TEAM_DISABLED_MESSAGE = 'TEAM_FEATURE_DISABLED'
const SETTINGS_THROTTLE_MS = 60_000

interface TeamSettings {
  enabled: boolean
  version: number
  updatedAt: string
}

/**
 * 团队模块开关（管理端可关闭）。
 *
 * 与工单开关（stores/tickets.ts）同一套写法，差别在**初始默认值为开启**：
 * 团队是既有在用功能，若默认按关闭处理，首屏会先隐藏入口再闪出来。
 * 读取失败时仍按关闭处理，避免在拿不到状态时假装可用。
 */
export const useTeamsStore = defineStore('teams', () => {
  const appStore = useAppStore()

  const settings = ref<TeamSettings>({ enabled: true, version: 0, updatedAt: '' })
  const settingsLoaded = ref(false)

  const enabled = computed(() => settings.value.enabled)

  let lastSettingsFetch = 0
  let settingsSequence = 0

  /** 登录后、页面导航、窗口重新聚焦时刷新；在线期间最多 60 秒一次。 */
  async function loadSettings(force = false) {
    if (!appStore.loggedIn) {
      settings.value = { enabled: true, version: 0, updatedAt: '' }
      settingsLoaded.value = false
      return settings.value
    }
    const now = Date.now()
    if (!force && settingsLoaded.value && now - lastSettingsFetch < SETTINGS_THROTTLE_MS) {
      return settings.value
    }
    const sequence = ++settingsSequence
    lastSettingsFetch = now
    try {
      const data = await appStore.request<TeamSettings>('/teams/settings')
      if (sequence !== settingsSequence) return settings.value
      settings.value = data
      settingsLoaded.value = true
    } catch {
      // 状态拿不到时按关闭处理，不误报“团队可用”。
      settings.value = { enabled: false, version: 0, updatedAt: '' }
      settingsLoaded.value = false
    }
    return settings.value
  }

  function requireEnabled() {
    if (!settings.value.enabled) {
      appStore.notify('团队模块当前已关闭')
      return false
    }
    return true
  }

  function isDisabledError(error: any) {
    return error?.code === 503 || error?.message === TEAM_DISABLED_MESSAGE
  }

  return { settings, settingsLoaded, enabled, loadSettings, requireEnabled, isDisabledError }
})
