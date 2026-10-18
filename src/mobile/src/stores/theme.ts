import { defineStore } from 'pinia'
import { ref, watch } from 'vue'

type ThemeMode = 'system' | 'light' | 'dark'
const MODE_KEY = 'dayliane_mobile_theme_mode'
// 与 web/桌面端共用同一 key，保证三端主题值一致
const THEME_KEY = 'dayliane_theme'
const storage = typeof localStorage === 'undefined' ? null : localStorage

function systemTheme(): 'light' | 'dark' {
  if (typeof window === 'undefined' || !window.matchMedia) return 'light'
  return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'
}

/** 主题：跟随系统 / 日间 / 夜间。 */
export const useThemeStore = defineStore('mobile-theme', () => {
  const mode = ref<ThemeMode>((storage?.getItem(MODE_KEY) as ThemeMode) || 'system')
  let media: MediaQueryList | null = null

  function apply() {
    const resolved = mode.value === 'system' ? systemTheme() : mode.value
    document.documentElement.dataset.theme = resolved
    storage?.setItem(THEME_KEY, resolved)
  }

  function setMode(next: ThemeMode) {
    mode.value = next
    storage?.setItem(MODE_KEY, next)
    apply()
  }

  function initialize() {
    apply()
    if (!media && typeof window !== 'undefined' && window.matchMedia) {
      media = window.matchMedia('(prefers-color-scheme: dark)')
      media.addEventListener('change', () => { if (mode.value === 'system') apply() })
    }
  }

  watch(mode, apply)
  return { mode, setMode, initialize }
})
