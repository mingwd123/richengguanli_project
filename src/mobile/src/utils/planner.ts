import type { MyTask, PageResult } from '@web/types'

// Work with calendar dates in UTC so DST and the device timezone cannot shift a day.
export function shiftDay(date: string, delta: number) {
  const d = new Date(date + 'T00:00:00Z')
  d.setUTCDate(d.getUTCDate() + delta)
  return d.toISOString().slice(0,10)
}

export function weekOf(date: string) {
  const offset = (new Date(date + 'T00:00:00Z').getUTCDay() + 6) % 7
  return Array.from({length:7}, (_, i) => shiftDay(date, i - offset))
}

export function taskState(t: MyTask) {
  if (t.status === 'cancelled') return '已取消'
  if (t.status === 'approval_rejected') return '审批驳回'
  if (t.status === 'pending_approval') return '待审批'
  if (t.assignStatus === 'rejected' || t.status === 'all_rejected') return '已拒绝'
  if (t.assignStatus === 'completed' || t.status === 'completed') return '已完成'
  if (t.assignStatus === 'pending') return '待接受'
  return t.status === 'unassigned' ? '待分配' : '进行中'
}

// Counts and filters use the full range, including days with multiple pages.
export async function collectPages<T>(fetchPage: (page: number) => Promise<PageResult<T>>) {
  const first = await fetchPage(1)
  const rows = [...first.list]
  for (let page = 2; rows.length && rows.length < first.total; page++) {
    const next = await fetchPage(page)
    if (!next.list.length || next.page !== page) break
    rows.push(...next.list)
  }
  return rows
}
