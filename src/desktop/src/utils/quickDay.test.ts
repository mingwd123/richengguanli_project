import { describe, expect, it } from 'vitest'
import type { Schedule } from '@web/types'
import { draftTime, planDay } from './quickDay'

describe('quick entry',()=>{
  const base='2027-01-01T00:15'
  it('recognizes Chinese and numeric time across midnight',()=>{
    expect(draftTime('明天下午3点半 开会',base,'Asia/Shanghai','2026-12-31')).toEqual({start:'2027-01-01T15:30',title:'开会'})
    expect(draftTime('09:05 复习',base,'Asia/Shanghai')).toEqual({start:'2027-01-01T09:05',title:'复习'})
  })
  it('preserves titles and prevents invalid timestamps',()=>{
    expect(draftTime('第3次复盘',base,'UTC').title).toBe('第3次复盘')
    expect(draftTime('25:00 运动',base,'UTC').error).toBeTruthy()
  })
})
describe('day plan',()=>{
  const now=Date.parse('2026-12-27T10:00Z')
  const item={id:1,status:'pending',timeType:'deadline_task',deadlineTime:'2026-12-27T18:00Z',urgencyLevel:3,fatigueLevel:4,expectedMinutes:30} as Schedule
  const light={...item,id:2,fatigueLevel:1,urgencyLevel:1}
  it('prefers lighter work when tired without hiding urgent tasks',()=>{
    expect(planDay([item,light],now,true,[]).next.id).toBe(2)
    expect(planDay([{...item,urgencyLevel:5},light],now,true,[]).next.id).toBe(1)
    expect(planDay([item,light],now,true,[2]).next.id).toBe(1)
  })
  it('detects overlapping durations and excludes cancelled items',()=>{
    const a={...item,timeType:'duration_task',deadlineTime:'',startTime:'2026-12-27T09:00Z',endTime:'2026-12-27T11:00Z'} as Schedule
    const b={...a,id:2,startTime:'2026-12-27T10:30Z'}
    expect(planDay([a,b],now,false,[]).conflict).toBe(true)
    expect(planDay([a,{...b,status:'cancelled'}],now,false,[])).toMatchObject({pending:1,conflict:false,minutes:30})
  })
})

it('keeps breaks out of work recommendations and planned work minutes', () => {
  const rest={id:42, status:'pending', recoveryType:'nap', expectedMinutes:30} as Schedule
  const result=planDay([rest],Date.now(),true,[])
  expect(result.next).toBeUndefined()
  expect(result.minutes).toBe(0)
  expect(result.recovery).toBe(rest)
})
