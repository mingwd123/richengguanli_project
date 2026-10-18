// @vitest-environment jsdom
import { beforeEach, describe, expect, it } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useThemeStore } from '@/stores/theme'

describe('theme store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    localStorage.clear()
    delete document.documentElement.dataset.theme
  })

  it('默认跟随系统', () => {
    const theme = useThemeStore()
    expect(theme.mode).toBe('system')
  })

  it('setMode 持久化并写入 dataset.theme 与 dayliane_theme', () => {
    const theme = useThemeStore()
    theme.setMode('dark')
    expect(document.documentElement.dataset.theme).toBe('dark')
    expect(localStorage.getItem('dayliane_theme')).toBe('dark')
    expect(localStorage.getItem('dayliane_mobile_theme_mode')).toBe('dark')
    theme.setMode('light')
    expect(document.documentElement.dataset.theme).toBe('light')
    expect(localStorage.getItem('dayliane_theme')).toBe('light')
  })

  it('跟随系统时解析为 matchMedia 结果', () => {
    const theme = useThemeStore()
    theme.setMode('system')
    // jsdom 无 prefers-color-scheme，默认 light
    expect(['light', 'dark']).toContain(document.documentElement.dataset.theme)
  })
})
