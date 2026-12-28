import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useCommunityStore } from './community'

const app = vi.hoisted(() => ({ loggedIn: true, request: vi.fn() }))
vi.mock('./app', () => ({ useAppStore: () => app }))

describe('社区开关', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    app.loggedIn = true
    app.request.mockReset()
  })

  it('只接受明确开启的状态，获取失败后隐藏入口', async () => {
    const store = useCommunityStore()
    app.request.mockResolvedValueOnce({ enabled: true }).mockRejectedValueOnce(new Error('服务不可用'))
    await store.refresh()
    expect(store.enabled).toBe(true)
    await store.refresh()
    expect(store.enabled).toBe(false)
    expect(store.error).toBe('服务不可用')
    expect(store.loading).toBe(false)
  })

  it('退出后旧请求不能重新打开社区', async () => {
    const store = useCommunityStore()
    let finish!: (value: { enabled: boolean }) => void
    app.request.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
    const stale = store.refresh()
    app.loggedIn = false
    await store.refresh()
    finish({ enabled: true })
    await stale
    expect(store.enabled).toBe(false)
    expect(app.request).toHaveBeenCalledTimes(1)
  })

  it('已打开的帖子遇到服务端关闭时重新检查设置', async () => {
    const store = useCommunityStore()
    store.enabled = true
    app.request.mockRejectedValueOnce(Object.assign(new Error('关闭'), { code: 503 }))
      .mockResolvedValueOnce({ enabled: false })
    await expect(store.posts('/42/comments', 'POST', { content: '测试' })).rejects.toThrow('关闭')
    expect(app.request).toHaveBeenLastCalledWith('/community/settings')
    expect(store.enabled).toBe(false)
  })
})
