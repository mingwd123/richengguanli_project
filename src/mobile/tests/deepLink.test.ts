import { describe, expect, it, vi } from 'vitest'

vi.mock('@capacitor/core', () => ({
  Capacitor: { isNativePlatform: () => true },
}))
vi.mock('@capacitor/app', () => ({
  App: { addListener: vi.fn(), getLaunchUrl: vi.fn().mockResolvedValue(null) },
}))

import { parseDeepLink } from '@/platform/deepLink'

describe('parseDeepLink', () => {
  it('解析工单深链', () => {
    expect(parseDeepLink('dayline://tickets/12')).toBe('/tickets/12')
  })

  it('解析任务深链并归一化多余斜杠', () => {
    expect(parseDeepLink('dayline://tasks/5')).toBe('/tasks/5')
    expect(parseDeepLink('dayline:///notifications')).toBe('/notifications')
  })

  it('拒绝非 dayline 协议与空路径', () => {
    expect(parseDeepLink('https://evil.com/tickets/1')).toBe('')
    expect(parseDeepLink('dayline://')).toBe('')
    expect(parseDeepLink('')).toBe('')
  })

  it('任何输入都只产出站内绝对路径，不可能外跳', () => {
    for (const url of ['dayline:////evil.com', 'dayline:///%2f%2fevil.com', 'dayline://tickets/1?x=http://a.b']) {
      const route = parseDeepLink(url)
      if (route) {
        expect(route.startsWith('/')).toBe(true)
        expect(route.startsWith('//')).toBe(false)
      }
    }
    expect(parseDeepLink('dayline:////evil.com')).toBe('/evil.com')
  })
})
