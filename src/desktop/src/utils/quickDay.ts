import type { Schedule } from '@web/types'
import { isoToZonedDatetimeLocal, zonedDatetimeLocalToIso } from './timezone'

export function draftTime(input: string, base: string, zone: string, today=base.slice(0,10)) {
  const text = input.trim()
  const match = text.match(/^(今天|明天|后天)?\s*(上午|下午|晚上|中午|早上)?\s*(\d{1,2})(?:[:：](\d{2})|[点时](半|\d{1,2}分?)?)\s*(.+)$/)
  if (!match) return { title: text, start: base }
  const [,day,period,h,m,other,title] = match
  let hour = Number(h)
  const minute = other === '半' ? 30 : parseInt(m || other || '0',10)
  if (period && hour < 12 && ['下午','晚上','中午'].includes(period)) hour += 12
  if (hour > 23 || minute > 59) return { title: text, start: base, error: '请检查时间' }
  const date = new Date(today+'T00:00:00Z')
  date.setUTCDate(date.getUTCDate() + (day === '明天' ? 1 : day === '后天' ? 2 : 0))
  const start = date.toISOString().slice(0,10)+'T'+String(hour).padStart(2,'0')+':'+String(minute).padStart(2,'0')
  try {
    if (isoToZonedDatetimeLocal(zonedDatetimeLocalToIso(start,zone),zone) !== start) throw Error()
    return { title: title.trim(), start }
  } catch { return { title:text, start, error:'该时区不存在这个时间' } }
}

export function planDay(items: Schedule[], now: number, tired: boolean, skipped: number[]) {
  const all = items.filter(i => i.status === 'pending')
  const pending = all.filter(i=>!i.recoveryType)
  const recovery = all.find(i=>i.recoveryType)
  const end = (i: Schedule) => Date.parse(i.deadlineTime || i.endTime || i.startTime)
  const timed = all.filter(i => i.timeType === 'duration_task' && end(i)>now)
  const conflict = timed.some((a,k) => timed.slice(k+1).some(b =>
    Date.parse(a.startTime)<end(b) && Date.parse(b.startTime)<end(a)))
  const minutes = pending.map(i => i.expectedMinutes
    ? Math.ceil(i.expectedMinutes * (100-(i.progressPercent || 0))/100)
    : i.timeType === 'duration_task' ? Math.max(0,Math.ceil((end(i)-Math.max(now,Date.parse(i.startTime)))/60000)) : 0)
  const rank = (i: Schedule) => {
    const begins = Date.parse(i.startTime)
    if (i.timeType === 'duration_task' && begins <= now && end(i)>now) return 0
    if (i.timeType !== 'deadline_task') return begins > now ? 4 : 5
    if (end(i) - now <= 3600000 || i.urgencyLevel >= 4) return 1
    if (tired && i.fatigueLevel <= 2) return 2
    return 3
  }
  const sorted = pending.filter(i=>!skipped.includes(i.id)).sort((a,b) =>
    rank(a)-rank(b) || (rank(a) === 4 ? Date.parse(a.startTime)-Date.parse(b.startTime) : b.urgencyLevel-a.urgencyLevel) || end(a)-end(b))
  const next = sorted[0]
  const reason = next ? ['正在进行','优先处理','轻量任务','今天截止','接下来','待确认进度'][rank(next)] : ''
  return { next, recovery, reason, conflict, minutes: minutes.reduce((a,b)=>a+b,0), unknown: minutes.filter(m=>!m).length,
    pending:all.length, done:items.filter(i=>i.status==='completed').length }
}
