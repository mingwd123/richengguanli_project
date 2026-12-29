import { dateKeyInTimezone, toDatetimeLocalInTimezone, zonedDateTimeToIso } from '@web/utils/helpers'
import { shiftDay } from './planner'

export function parseQuick(text:string, zone:string, now=Date.now()) {
  const today = dateKeyInTimezone(now, zone)
  const value = text.trim()
  const relative = value.match(/^(\d{1,4})\s*(分钟|小时)后\s*(.*)$/)
  if (relative) {
    const delta = Number(relative[1]) * (relative[2] === '小时' ? 60 : 1)
    if (!delta) return null
    return { time:toDatetimeLocalInTimezone(new Date(now + delta * 60000).toISOString(),zone), title:relative[3].trim() }
  }
  const match = value.match(/^(今天|明天|后天|今晚|明晚|下周[一二三四五六日天])?\s*(上午|中午|下午|晚上|早上)?\s*(\d{1,2}|[一二三四五六七八九十两]{1,3})(?:[:：](\d{2})|[点时](半|\d{1,2}分?)?)\s*(.*)$/)
  if (!match) return null
  const [,day,period,num,mm,part,title] = match
  const digit = (n:string) => '零一二三四五六七八九'.indexOf(n.replace('两','二'))
  const [tens,ones] = num.split('十')
  let hour = /^\d+$/.test(num) ? Number(num) : num.includes('十') ?
    (tens ? digit(tens) : 1)*10 + (ones ? digit(ones) : 0) : digit(num)
  const minute = part === '半' ? 30 : parseInt(mm || part || '0',10)
  if (hour < 0 || hour > 23 || minute > 59 || ((period || day?.endsWith('晚')) && hour > 12)) return null
  if (hour < 12 && (day?.endsWith('晚') || ['下午','晚上','中午'].includes(period))) hour += 12
  const weekday = (new Date(today+'T00:00:00Z').getUTCDay()+6)%7
  const offset = day?.startsWith('下周') ? 7-weekday+'一二三四五六日'.indexOf(day[2].replace('天','日')) :
    day?.startsWith('明') ? 1 : day === '后天' ? 2 : 0
  const time = shiftDay(today,offset)+'T'+String(hour).padStart(2,'0')+':'+String(minute).padStart(2,'0')
  if (toDatetimeLocalInTimezone(zonedDateTimeToIso(time,zone),zone)!==time) return null
  return {time,title:title.trim()}
}

export function addReminder(time:string, minutes:number, zone:string) {
  return minutes < 0 || !time ? '' : toDatetimeLocalInTimezone(
    new Date(Date.parse(zonedDateTimeToIso(time,zone))-minutes*60000).toISOString(),zone)
}
