// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@capacitor/core', () => ({
  Capacitor: { isNativePlatform: () => false },
}))
vi.mock('@/platform/push', () => ({
  push: { syncDeviceRegistration: vi.fn(), unregisterDevice: vi.fn() },
}))

import { createPinia, setActivePinia } from 'pinia'
import { useAuthStore } from '@/stores/auth'
import { useUnreadStore } from '@/stores/unread'

function jsonResponse(body: any, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('unread store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    localStorage.clear()
  })

  it('拉取未读数', async () => {
    useAuthStore().accessToken = 'a1'
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonResponse({ code: 0, data: { count: 7 } })))
    const unread = useUnreadStore()
    await unread.refresh()
    expect(unread.count).toBe(7)
  })

  it('未登录时归零且不请求', async () => {
    const fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    const unread = useUnreadStore()
    unread.count = 3
    await unread.refresh()
    expect(unread.count).toBe(0)
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('请求失败保留原值不阻塞页面', async () => {
    useAuthStore().accessToken = 'a1'
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('offline')))
    const unread = useUnreadStore()
    unread.count = 5
    await unread.refresh()
    expect(unread.count).toBe(5)
  })
})
