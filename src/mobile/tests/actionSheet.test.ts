// @vitest-environment jsdom
import { describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import ActionSheet from '@/components/ActionSheet.vue'

describe('ActionSheet 组件', () => {
  it('关闭时不渲染', () => {
    const wrapper = mount(ActionSheet, { props: { open: false, items: [] } })
    expect(document.body.querySelector('.action-sheet')).toBeNull()
    wrapper.unmount()
  })

  it('打开时渲染标题与操作项，点击触发 handler 并关闭', async () => {
    const handler = vi.fn()
    const wrapper = mount(ActionSheet, {
      props: {
        open: true,
        title: '测试日程',
        items: [
          { label: '完成', handler },
          { label: '删除', danger: true, handler: vi.fn() },
        ],
      },
      attachTo: document.body,
    })
    const sheet = document.body.querySelector('.action-sheet')!
    expect(sheet.textContent).toContain('测试日程')
    const buttons = sheet.querySelectorAll('.action-sheet-item')
    expect(buttons).toHaveLength(3) // 两项 + 取消
    expect(buttons[1].classList.contains('danger')).toBe(true)
    ;(buttons[0] as HTMLButtonElement).click()
    expect(handler).toHaveBeenCalled()
    expect(wrapper.emitted('close')).toBeTruthy()
    wrapper.unmount()
  })

  it('点击遮罩关闭', async () => {
    const wrapper = mount(ActionSheet, {
      props: { open: true, items: [] },
      attachTo: document.body,
    })
    const backdrop = document.body.querySelector('.action-sheet-backdrop') as HTMLElement
    backdrop.click()
    expect(wrapper.emitted('close')).toBeTruthy()
    wrapper.unmount()
  })
})
