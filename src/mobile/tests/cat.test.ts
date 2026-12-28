// @vitest-environment jsdom
import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { mount } from '@vue/test-utils'
import { reactive } from 'vue'
import DaiCat from '@/components/DaiCat.vue'
import { useCatStore } from '@/stores/cat'
import { useAuthStore } from '@/stores/auth'

vi.mock('@/stores/auth', () => {
  const auth = reactive({ accessToken:'session' })
  return { useAuthStore: () => auth }
})

beforeEach(() => {
  setActivePinia(createPinia())
  useAuthStore().accessToken = 'session'
})

it('只播放最近一次，且仅当天相关安排全部完成才庆祝', () => {
  const cat = useCatStore()
  const rows = [{to:'/tasks/1',done:true}]
  cat.note()
  expect(cat.consume(rows)).toBe('write')
  cat.note()
  cat.note('/tasks/1')
  expect(cat.consume(rows)).toBe('celebrate')
  expect(cat.consume(rows)).toBeUndefined()
  cat.note('/tasks/2')
  expect(cat.consume(rows)).toBe('wave')
  cat.note('/tasks/1')
  expect(cat.consume([...rows,{to:'/tasks/2',done:false}])).toBe('wave')
})

it('过期和退出登录后不补播', () => {
  const cat = useCatStore()
  cat.note()
  useAuthStore().accessToken = ''
  expect(cat.consume([])).toBeUndefined()
  const now = Date.now()
  cat.note()
  vi.spyOn(Date,'now').mockReturnValue(now + 121000)
  expect(cat.consume([])).toBeUndefined()
  vi.restoreAllMocks()
})

it('睡着时摸头不唤醒，庆祝结束后恢复最新姿态', async () => {
  const cat = mount(DaiCat, { props:{pose:4, reaction:'pet'} })
  expect(cat.find('.sleep').exists()).toBe(true)
  expect(cat.find('.heart').exists()).toBe(false)
  await cat.setProps({reaction:'celebrate'})
  expect(cat.find('.stars').exists()).toBe(true)
  await cat.setProps({pose:2, reaction:undefined})
  expect(cat.find('.stars').exists()).toBe(false)
  expect(cat.find('.yawn').exists()).toBe(true)
  cat.unmount()
})
