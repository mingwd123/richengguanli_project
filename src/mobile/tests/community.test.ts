// @vitest-environment jsdom
import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { mount, flushPromises } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import MobileCommunity from '@/views/CommunityPage.vue'
import { communityClientKey } from '@web/stores/communityClient'

beforeEach(() => localStorage.clear())

async function screen(postFields: Record<string, unknown> = {}) {
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/community', component: MobileCommunity }, { path: '/notifications', component: { template: '<div />' } }, { path: '/mine', component: { template: '<div />' } }
  ] })
  await router.push('/community')
  const request = vi.fn(async (url: string, options?: RequestInit): Promise<unknown> => {
    if (url.endsWith('/settings')) return { enabled: true }
    if (url.endsWith('/preview')) return { dates: ['2027-02-01'], timezone: 'Asia/Shanghai', scores: [], conflicts: ['时间重叠'], conflictVersion: 'old' }
    if (url.endsWith('/import')) throw new Error('时间冲突已变化，请重新预览')
    if (url === '/community/appeals?page=1') return { items: [{ id: 4, kind: 'post', state: 'open', summary: '测试计划' }], more: false }
    if (url === '/community/appeals/4' && options?.method === 'POST') return true
    if (url.endsWith('/imports')) return []
    if (url.endsWith('/reports')) return true
    if (url.startsWith('/community/posts?')) return { items: [{
      id: 5, title: '阅读计划', author: '读者', content: '每天阅读', createdAt: new Date().toISOString(),
      items: [{ day: 1, time: '12:15', minutes: 25, level: 2, title: '阅读' }], ...postFields
    }], more: false }
    throw new Error('unexpected request ' + url)
  })
  const client = { loggedIn: true, profile: { id: 15 }, request, loadAll: vi.fn(), schedulesPath: '/schedule' }
  const wrapper = mount(MobileCommunity, { global: {
    plugins: [createPinia(), router], provide: { [communityClientKey as symbol]: client },
  } })
  await flushPromises()
  async function click(label: string) {
    const button = wrapper.findAll('button').find(b => b.text().includes(label))
    if (!button) throw Error('找不到按钮 ' + label + ' ' + wrapper.text())
    await button.trigger('click')
    await flushPromises()
  }
  return { wrapper, click, request }
}

it('我的帖子显示配图审核状态和修改入口', async () => {
  const pending = await screen({ mine: true, imageState: 'pending' })
  expect(pending.wrapper.text()).toContain('配图审核中')
  pending.wrapper.unmount()
  const { wrapper, click } = await screen({ mine: true, imageState: 'rejected', imageNote: '请遮盖个人信息' })
  expect(wrapper.text()).toContain('请遮盖个人信息')
  await click('编辑并替换配图')
  expect(wrapper.text()).toContain('编辑帖子')
  wrapper.unmount()
})

it('举报帖子时带上浏览时的版本', async () => {
  const { wrapper, click, request } = await screen({ revision: 8 })
  await click('举报 / 屏蔽')
  await wrapper.get('textarea[aria-label="举报原因"]').setValue('配图与正文无关')
  await click('提交举报')
  const body = request.mock.calls.find(([url]) => url.endsWith('/reports'))?.[1]?.body
  expect(JSON.parse(String(body))).toEqual({ revision: 8, reason: '配图与正文无关' })
  wrapper.unmount()
})

it('移动端使用独立认证接口，草稿按账号恢复，记录入口可以返回列表', async () => {
  const { wrapper, click } = await screen()
  expect(wrapper.text()).toContain('阅读计划')
  await click('发布到社区')
  await wrapper.get('input[aria-label="标题"]').setValue('一份草稿')
  await click('返回列表')
  await click('继续本机草稿')
  expect((wrapper.get('input[aria-label="标题"]').element as HTMLInputElement).value).toBe('一份草稿')
  await click('舍弃草稿')
  await click('导入记录')
  expect(wrapper.text()).toContain('暂无记录')
  await click('最新动态')
  expect(wrapper.text()).toContain('阅读计划')
  wrapper.unmount()
})

it('发生冲突时需主动勾选，改动时间自动清除旧预览', async () => {
  const { wrapper, click, request } = await screen()
  await click('查看与使用')
  await wrapper.get('form.plan-block').trigger('submit')
  await flushPromises()
  expect(wrapper.text()).toContain('有时间冲突')
  expect(wrapper.get('.plan-block button[type="submit"]').attributes('disabled')).toBeDefined()
  await wrapper.get('.conflicts input').setValue(true)
  expect(wrapper.get('.plan-block button[type="submit"]').attributes('disabled')).toBeUndefined()
  await wrapper.get('input[type="time"]').setValue('14:00')
  expect(wrapper.text()).not.toContain('有时间冲突')
  expect(request.mock.calls.some(([url]) => url.endsWith('/import'))).toBe(false)
  wrapper.unmount()
})

it('已确认的冲突变化后要求重新预览并取消勾选', async () => {
  const { wrapper, click, request } = await screen()
  await click('查看与使用')
  const form = wrapper.get('form.plan-block')
  await form.trigger('submit')
  await flushPromises()
  await wrapper.get('.conflicts input').setValue(true)
  await form.trigger('submit')
  await flushPromises()
  const body = request.mock.calls.find(([url]) => url.endsWith('/import'))?.[1]?.body
  expect(JSON.parse(String(body)).acceptedConflicts).toBe('old')
  expect(wrapper.text()).toContain('请重新预览')
  expect(wrapper.find('.conflicts').exists()).toBe(false)
  await form.trigger('submit')
  await flushPromises()
  expect((wrapper.get('.conflicts input').element as HTMLInputElement).checked).toBe(false)
  wrapper.unmount()
})

it('我的申诉提交说明后显示复核中且不能重复提交', async () => {
  const { wrapper, click, request } = await screen()
  await click('我的申诉')
  expect(wrapper.text()).toContain('测试计划')
  await wrapper.get('textarea').setValue('  请核实  ')
  await wrapper.get('article form').trigger('submit')
  await flushPromises()
  expect(request).toHaveBeenCalledWith('/community/appeals/4', { method: 'POST', body: JSON.stringify({ reason: '请核实' }) })
  expect(wrapper.text()).toContain('等待复核')
  expect(wrapper.find('article form').exists()).toBe(false)
  wrapper.unmount()
})

it('按日期时间预览，展开后保留原始导入顺序', async () => {
  const items = ['18:00','09:00','10:00','11:00'].map((time,i) => ({
    time, day:1, minutes:15, title:'读书'+i, level:2,
  }))
  const {wrapper,click,request} = await screen({items})
  expect(wrapper.findAll('.preview-list time').map(t => t.text())).toEqual(['第1天 09:00','第1天 10:00','第1天 11:00'])
  await click('展开其余')
  expect(wrapper.findAll('.preview-list li')).toHaveLength(4)
  await click('查看与使用')
  await wrapper.get('form.plan-block').trigger('submit')
  await flushPromises()
  const body = request.mock.calls.find(([url]) => url.endsWith('/preview'))?.[1]?.body
  expect(JSON.parse(String(body)).selected[0]).toMatchObject({index:0,time:'18:00'})
  wrapper.unmount()
})
