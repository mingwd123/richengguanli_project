import { describe, expect, it } from 'vitest'
import { parseQuick, addReminder } from '@/utils/quickSchedule'

const zone='Asia/Shanghai'
const now=Date.parse('2026-12-28T23:45:00+08:00')
describe('手机快捷创建按账号时区识别',()=>{
  it.each([
    ['明天下午3点开会','开会','2026-12-29T15:00'],
    ['今晚8点健身','健身','2026-12-28T20:00'],
    ['后天早上9点交报告','交报告','2026-12-30T09:00'],
    ['30分钟后取快递','取快递','2026-12-29T00:15'],
    ['下周一上午10点面试','面试','2027-01-04T10:00'],
    ['下周日 下午三点半 读书','读书','2027-01-10T15:30'],
    ['明天 16:42 提交','提交','2026-12-29T16:42'],
  ])('%s',(text,title,time)=>expect(parseQuick(text,zone,now)).toEqual({title,time}))
  it('不吞掉标题或无效时间',()=>{
    for(const text of ['项目验收','明天 25:00 复盘','下午三点70分交稿','0分钟后送达'])
      expect(parseQuick(text,zone,now)).toBeNull()
  })
  it('相同的时刻在不同时区跨日',()=>{
    expect(parseQuick('1小时后出发','America/New_York',now)?.time).toBe('2026-12-28T11:45')
    expect(addReminder('2026-12-29T00:05',15,zone)).toBe('2026-12-28T23:50')
    expect(addReminder('2026-12-29T00:05',-1,zone)).toBe('')
  })
})
