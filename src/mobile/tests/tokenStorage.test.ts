// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@capacitor/core', () => ({
  Capacitor: { isNativePlatform: () => false },
}))

import { tokenStorage } from '@/platform/tokenStorage'

describe('tokenStorage（浏览器回退 localStorage）', () => {
  beforeEach(() => localStorage.clear())

  it('写入后可读取', async () => {
    await tokenStorage.setRefreshToken('refresh-abc')
    expect(await tokenStorage.getRefreshToken()).toBe('refresh-abc')
  })

  it('空值返回空字符串', async () => {
    expect(await tokenStorage.getRefreshToken()).toBe('')
  })

  it('clear 后清空', async () => {
    await tokenStorage.setRefreshToken('x')
    await tokenStorage.clear()
    expect(await tokenStorage.getRefreshToken()).toBe('')
  })
})
