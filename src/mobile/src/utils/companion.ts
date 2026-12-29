import { dateKeyInTimezone } from '@web/utils/helpers'
import type { FatigueProfile, NotificationPreference } from '@web/types'

export const minute = 60000
export type Timer = { reported?:boolean; title?:string; target?:import('@web/utils/execution').Target; startedAt?:number; duration: number; remaining: number; until: number }
export interface Companion {
  date: string
  minutes: number
  rounds: number
  focus?: Timer
  restUntil?: number
  finished?: 'focus' | 'rest'
  mutedUntil: number
  dismissed?: boolean
}

export function newDay(date: string): Companion {
  return {date, minutes:0, rounds:0, mutedUntil:0}
}

export function startFocus(minutes: number, now: number): Timer {
  const duration = minutes * minute
  return {duration, remaining:duration, until:now + duration}
}

export function completedTarget(timer:Timer|undefined, now:number){
  if(!timer?.until || timer.until>now || timer.reported || !timer.target || !timer.startedAt)return
  return {target:timer.target,round:{startedAt:timer.startedAt,minutes:timer.duration/minute}}
}

export function remaining(timer: Timer, now: number) {
  return timer.until ? Math.max(0, Math.min(timer.remaining,timer.until-now)) : timer.remaining
}

export function pause(timer: Timer, now: number) {
  timer.remaining = remaining(timer,now)
  timer.until = 0
}

export function startBreak(state: Companion, now: number) {
  if (state.focus) pause(state.focus,now)
  state.finished = undefined
  state.restUntil = now + 5 * minute
  state.mutedUntil = state.restUntil + 60 * minute
}

// Only completed rounds count, assigned to the calendar day on which they end.
export function settle(state: Companion, now: number, date: string, zone: string) {
  if (state.date !== date) {
    const {focus,restUntil} = state
    Object.assign(state,newDay(date),{focus,restUntil,finished:undefined,dismissed:false})
  }
  if (state.restUntil && state.restUntil <= now) {
    if (dateKeyInTimezone(state.restUntil,zone) === date) state.finished = 'rest'
    state.restUntil = undefined
  }
  const timer = state.focus
  if (timer?.until && timer.until <= now) {
    if (dateKeyInTimezone(timer.until,zone) === date) {
      state.minutes += timer.duration / minute
      state.rounds++
      state.finished = 'focus'
    }
    state.focus = undefined
  }
}

export function allowReminder(profile: FatigueProfile | undefined, prefs: NotificationPreference | undefined, time: string, date: string) {
  if (!profile?.fatigueAlertEnabled || !profile.fatigueTrackingEnabled || profile.featureEnabled === false ||
      profile.alertsFeatureEnabled === false || !prefs?.fatigueAlertEnabled || profile.alertSuppressedDate === date) return false
  const start = prefs.quietStartTime?.slice(0,5)
  const end = prefs.quietEndTime?.slice(0,5)
  if (!start || !end) return true
  return start < end ? time < start || time >= end : time >= end && time < start
}

export function clockText(milliseconds: number) {
  const seconds = Math.max(0,Math.ceil(milliseconds/1000))
  return [Math.floor(seconds/60),seconds%60].map(v=>String(v).padStart(2,'0')).join(':')
}
