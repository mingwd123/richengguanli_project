import { expect, it } from 'vitest'
import type { MyTask } from '@web/types'
import { collectPages, shiftDay, spanLabel, taskState, weekOf } from '../src/utils/planner'

it('跨天日程按账号时区标注完整区间，次日标为延续', () => {
  const clock = new Intl.DateTimeFormat('zh-CN', {timeZone:'Asia/Shanghai',hour:'2-digit',minute:'2-digit',hourCycle:'h23'})
  const start='2026-12-31T15:30:00Z'
  const end='2026-12-31T17:00:00Z'
  expect(spanLabel(start,end,'2026-12-31',clock)).toEqual({continued:false,range:'12-31 23:30 至 2027-01-01 01:00'})
  expect(spanLabel(start,end,'2027-01-01',clock)).toEqual({continued:true,range:'2026-12-31 23:30 至 01-01 01:00'})
  expect(spanLabel(start,'2026-12-31T15:55:00Z','2026-12-31',clock)).toBeUndefined()
})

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
