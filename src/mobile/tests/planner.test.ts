import { expect, it } from 'vitest'
import type { MyTask } from '@web/types'
import { collectPages, shiftDay, taskState, weekOf } from '../src/utils/planner'

it('周一开头，跨年、闰日和夏令时按日历移动', () => {
  expect(weekOf('2027-01-03')).toEqual(['2026-12-28','2026-12-29','2026-12-30','2026-12-31','2027-01-01','2027-01-02','2027-01-03'])
  expect(shiftDay('2024-03-01',-1)).toBe('2024-02-29')
  expect(shiftDay('2026-03-08',7)).toBe('2026-03-15')
})

it('取消、审批、拒绝和完成状态不显示接受操作', () => {
  const state = (status: string,assignStatus = 'pending') => taskState({status,assignStatus} as MyTask)
  expect(state('cancelled')).toBe('已取消')
  expect(state('pending_approval')).toBe('待审批')
  expect(state('completed')).toBe('已完成')
  expect(state('active','rejected')).toBe('已拒绝')
  expect(state('active')).toBe('待接受')
  expect(state('active','accepted')).toBe('进行中')
})

it('汇总分页结果，末页为空时停止', async () => {
  const pages = [[1,2],[3],[]]
  expect(await collectPages(async page => ({list:pages[page-1],page,total:4,size:2}))).toEqual([1,2,3])
})
