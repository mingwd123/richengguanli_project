// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { useToast } from '@/stores/toast'

describe('toast store', () => {
  beforeEach(() => {
    const toast = useToast()
    // 模块级队列跨用例共享，逐条清理
    for (const item of [...toast.toasts.value]) toast.dismiss(item.id)
    vi.useFakeTimers()
  })

  it('success/error 入队', () => {
    const toast = useToast()
    toast.success('好')
    toast.error('坏')
    expect(toast.toasts.value).toHaveLength(2)
    expect(toast.toasts.value[0].kind).toBe('success')
    expect(toast.toasts.value[1].kind).toBe('error')
  })

  it('自动消失', () => {
    const toast = useToast()
    toast.success('会消失')
    expect(toast.toasts.value).toHaveLength(1)
    vi.advanceTimersByTime(2400)
    expect(toast.toasts.value).toHaveLength(0)
  })

  it('手动移除', () => {
    const toast = useToast()
    toast.success('x')
    toast.dismiss(toast.toasts.value[0].id)
    expect(toast.toasts.value).toHaveLength(0)
  })
})
