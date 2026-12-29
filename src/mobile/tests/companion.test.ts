import { expect, it } from 'vitest'
import type { FatigueProfile, NotificationPreference } from '@web/types'
import { completedTarget, allowReminder, clockText, minute, newDay, pause, remaining, settle, startBreak, startFocus } from '../src/utils/companion'

const date = '2026-12-27'
const zone = 'Asia/Shanghai'
const start = Date.parse(date + 'T13:00:00+08:00')

it('刷新恢复与暂停按时间戳计算，到期仅计入一次', () => {
  const state = newDay(date)
  state.focus = startFocus(25,start)
  pause(state.focus, start+minute)
  expect(clockText(remaining(state.focus,start+10*minute))).toBe('24:00')
  state.focus.until = start + 34*minute
  const saved = JSON.parse(JSON.stringify(state))
  settle(saved,start + 35*minute,date,zone)
  settle(saved,start + 36*minute,date,zone)
  expect(saved).toMatchObject({rounds:1,minutes:25,finished:'focus'})
  expect(saved.focus).toBeUndefined()
})

it('休息中暂停计时，结束后等待手动继续', () => {
  const s = newDay(date)
  s.focus = startFocus(45,start)
  startBreak(s,start+26*minute)
  settle(s,start+32*minute,date,zone)
  expect(s.finished).toBe('rest')
  expect(s.focus.until).toBe(0)
  expect(s.focus.remaining).toBe(19*minute)
  expect(s.rounds).toBe(0)
})

it('跨午夜计入结束日，清除昨日免打扰和累计时长', () => {
  const s = newDay(date)
  Object.assign(s,{rounds:3,minutes:75,dismissed:true})
  const late = Date.parse(date+'T23:50:00+08:00')
  s.focus = startFocus(25,late)
  settle(s,late+30*minute,'2026-12-28',zone)
  expect(s).toMatchObject({minutes:25,rounds:1,dismissed:false})
  settle(s,late+1500*minute,'2026-12-29',zone)
  expect(s.minutes).toBe(0)
  expect(s.finished).toBeUndefined()
})

it('不把离线期间昨天结束的轮次记到今天', () => {
  const s = newDay(date)
  s.focus = startFocus(15,start)
  settle(s,start+1440*minute,'2026-12-28',zone)
  expect(s.minutes).toBe(0)
  expect(s.focus).toBeUndefined()
})

it('遵守免打扰边界和服务端疲劳开关，偏好未知时不打扰', () => {
  const profile = {fatigueTrackingEnabled:true,fatigueAlertEnabled:true} as FatigueProfile
  const prefs = {fatigueAlertEnabled:true,quietStartTime:'22:00:00',quietEndTime:'07:00:00'} as NotificationPreference
  expect(allowReminder(profile,prefs,'22:00',date)).toBe(false)
  expect(allowReminder(profile,prefs,'07:00',date)).toBe(true)
  expect(allowReminder(profile,undefined,'12:00',date)).toBe(false)
  expect(allowReminder({...profile,alertsFeatureEnabled:false},prefs,'12:00',date)).toBe(false)
  expect(allowReminder({...profile,alertSuppressedDate:date},prefs,'12:00',date)).toBe(false)
  expect(allowReminder(profile,{...prefs,fatigueAlertEnabled:false},'12:00',date)).toBe(false)
  expect(allowReminder(profile,{...prefs,quietEndTime:'22:00'},'12:00',date)).toBe(false)
  expect(allowReminder(profile,{...prefs,quietStartTime:'06:00'},'06:30',date)).toBe(false)
})

it('credits the full task round once when the user leaves home',()=>{
  const target={kind:'team_task' as const,id:17}
  const timer={...startFocus(25,1000),target,startedAt:1000}
  expect(completedTarget(timer,1000)).toBeUndefined()
  expect(completedTarget({...timer,until:0},timer.until)).toBeUndefined()
  expect(completedTarget(timer,timer.until)).toEqual({target,round:{startedAt:1000,minutes:25}})
  expect(completedTarget({...timer,reported:true},timer.until)).toBeUndefined()
  expect(completedTarget(startFocus(25,1000),timer.until)).toBeUndefined()
})
