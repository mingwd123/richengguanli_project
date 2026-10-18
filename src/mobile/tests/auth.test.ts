// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@capacitor/core', () => ({
  Capacitor: { isNativePlatform: () => false },
}))
vi.mock('@/platform/push', () => ({
  push: { syncDeviceRegistration: vi.fn(), unregisterDevice: vi.fn() },
}))
vi.mock('@web/api/auth', () => ({
  loginAccount: vi.fn(),
  registerAccount: vi.fn(),
  sendEmailVerificationCode: vi.fn(),
  resetAccountPassword: vi.fn(),
  fetchRegistrationStatus: vi.fn(),
}))

import { createPinia, setActivePinia } from 'pinia'
import { loginAccount } from '@web/api/auth'
import { useAuthStore } from '@/stores/auth'

function jsonResponse(body: any, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

describe('auth store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    localStorage.clear()
    vi.restoreAllMocks()
  })

  it('登录后 Access Token 仅内存持有，Refresh Token 落盘', async () => {
    vi.mocked(loginAccount).mockResolvedValue({ accessToken: 'a1', refreshToken: 'r1' })
    const auth = useAuthStore()
    await auth.login({ account: 'u@x.com', password: 'p' })
    expect(auth.accessToken).toBe('a1')
    expect(localStorage.getItem('dayline_refresh_token')).toBe('r1')
    expect(localStorage.getItem('dayline_access_token')).toBeNull()
  })

  it('authedRequest 成功时直接返回数据', async () => {
    localStorage.setItem('dayline_refresh_token', 'r1')
    const auth = useAuthStore()
    auth.accessToken = 'a1'
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonResponse({ code: 0, data: { ok: 1 } })))
    const data = await auth.authedRequest<{ ok: number }>('/x')
    expect(data.ok).toBe(1)
  })

  it('401 时先刷新再重试一次（API mock）', async () => {
    localStorage.setItem('dayline_refresh_token', 'r1')
    const auth = useAuthStore()
    auth.accessToken = 'expired'
    const fetchMock = vi.fn()
      // 第一次业务请求：401
      .mockResolvedValueOnce(jsonResponse({ code: 401, message: 'unauthorized' }))
      // 刷新请求：新 Token
      .mockResolvedValueOnce(jsonResponse({ code: 0, data: { accessToken: 'a2', refreshToken: 'r2' } }))
      // 重试业务请求：成功
      .mockResolvedValueOnce(jsonResponse({ code: 0, data: { ok: 2 } }))
    vi.stubGlobal('fetch', fetchMock)
    const data = await auth.authedRequest<{ ok: number }>('/x')
    expect(data.ok).toBe(2)
    expect(fetchMock).toHaveBeenCalledTimes(3)
    expect(auth.accessToken).toBe('a2')
    expect(localStorage.getItem('dayline_refresh_token')).toBe('r2')
  })

  it('刷新失败时清理会话并抛出原 401', async () => {
    localStorage.setItem('dayline_refresh_token', 'r1')
    const auth = useAuthStore()
    auth.accessToken = 'expired'
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(jsonResponse({ code: 401, message: 'unauthorized' }))
      .mockResolvedValueOnce(jsonResponse({ code: 401, message: 'refresh expired' }))
    vi.stubGlobal('fetch', fetchMock)
    await expect(auth.authedRequest('/x')).rejects.toMatchObject({ code: 401 })
    expect(auth.accessToken).toBe('')
    expect(localStorage.getItem('dayline_refresh_token')).toBeNull()
  })

  it('并发 authedRequest 只触发一次刷新（单飞）', async () => {
    localStorage.setItem('dayline_refresh_token', 'r1')
    const auth = useAuthStore()
    auth.accessToken = 'expired'
    let refreshCalls = 0
    vi.stubGlobal('fetch', vi.fn().mockImplementation(async (url: string) => {
      if (url.includes('/auth/refresh-token')) {
        refreshCalls++
        return jsonResponse({ code: 0, data: { accessToken: 'a2', refreshToken: 'r2' } })
      }
      if (refreshCalls === 0) return jsonResponse({ code: 401, message: 'unauthorized' })
      return jsonResponse({ code: 0, data: {} })
    }))
    await Promise.all([auth.authedRequest('/a'), auth.authedRequest('/b')])
    expect(refreshCalls).toBe(1)
  })

  it('非 401 错误不触发刷新', async () => {
    const auth = useAuthStore()
    auth.accessToken = 'a1'
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(jsonResponse({ code: 500, message: 'boom' })))
    await expect(auth.authedRequest('/x')).rejects.toMatchObject({ code: 500 })
    expect(auth.accessToken).toBe('a1')
  })

  it('退出登录清理 Token 并注销推送设备', async () => {
    const { push } = await import('@/platform/push')
    localStorage.setItem('dayline_refresh_token', 'r1')
    const auth = useAuthStore()
    auth.accessToken = 'a1'
    await auth.logout()
    expect(auth.accessToken).toBe('')
    expect(localStorage.getItem('dayline_refresh_token')).toBeNull()
    expect(push.unregisterDevice).toHaveBeenCalled()
  })
})
