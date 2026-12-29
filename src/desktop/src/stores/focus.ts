import { computed, ref } from 'vue'
import { sendPlainNotification, updateTrayFocus } from '../services/native'

/**
 * 专注计时（番茄钟）：25/5 默认节奏，可在桌面偏好中自定义。
 * 专注记录暂存本地（actual_minutes 后端字段未落地，按疲劳计划口径先采集）。
 */

const WORK_MINUTES_KEY = 'dayliane_desktop_focus_work_minutes'
const BREAK_MINUTES_KEY = 'dayliane_desktop_focus_break_minutes'
const SUPPRESS_KEY = 'dayliane_desktop_focus_suppress_notifications'
const RECORDS_KEY = 'dayliane_desktop_focus_records'
const MAX_RECORDS = 100

type FocusPhase = 'idle' | 'work' | 'break'

export interface FocusTarget {
  kind: 'schedule' | 'team_task'
  id: number
  title: string
}

export interface FocusRecord {
  target?: FocusTarget
  title: string
  startedAt: string
  plannedMinutes: number
  actualMinutes: number
  finished: boolean
}

const storage = typeof localStorage === 'undefined' ? null : localStorage

const phase = ref<FocusPhase>('idle')
const paused = ref(false)
const target = ref<FocusTarget | null>(null)
const remainingSec = ref(0)
const workMinutes = ref(Number(storage?.getItem(WORK_MINUTES_KEY)) || 25)
const breakMinutes = ref(Number(storage?.getItem(BREAK_MINUTES_KEY)) || 5)
const suppressNotifications = ref(storage?.getItem(SUPPRESS_KEY) !== 'false')
let owner: number | undefined
let report:((kind:'focus'|'rest',end:number,minutes:number,task?:FocusTarget|null,start?:number)=>void)|undefined
let restMinutes=0
let sessionMinutes = workMinutes.value
const records = ref<FocusRecord[]>([])
function recordKey() { return RECORDS_KEY + ':' + owner }

let endsAt = 0
let startedAt = ''
let timer: ReturnType<typeof setInterval> | null = null
let lastTrayMinute = -1

function loadRecords(): FocusRecord[] {
  try {
    const parsed = JSON.parse(storage?.getItem(recordKey()) || '[]')
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
}

function persistRecords() {
  records.value.splice(MAX_RECORDS)
  if (owner) {
    try { storage?.setItem(recordKey(), JSON.stringify(records.value)) } catch { /* keep in memory */ }
  }
}

function formatClock(seconds: number) {
  const m = Math.floor(seconds / 60)
  const s = seconds % 60
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
}

function trayLabel() {
  const prefix = phase.value === 'work' ? '专注' : '休息'
  const title = phase.value === 'work' && target.value ? ` · ${target.value.title}` : ''
  return `${prefix} ${formatClock(remainingSec.value)}${title}`
}

function syncTray(force = false) {
  const minute = Math.ceil(remainingSec.value / 60)
  if (!force && minute === lastTrayMinute) return
  lastTrayMinute = minute
  void updateTrayFocus({ running: true, paused: paused.value, label: trayLabel() })
}

function appendRecord(finished: boolean) {
  if (!startedAt || phase.value !== 'work') return
  const planned = sessionMinutes
  const left = paused.value ? remainingSec.value : Math.max(0, (endsAt - Date.now()) / 1000)
  const actual = finished ? planned : Math.max(0, Math.round(planned - left / 60))
  if (!actual) return
  records.value.unshift({
    target: target.value || undefined,
    title: target.value?.title || '自由专注',
    startedAt,
    plannedMinutes: planned,
    actualMinutes: Math.min(actual, planned),
    finished,
  })
  persistRecords()
}

async function enterBreak() {
  report?.('focus',endsAt,sessionMinutes,target.value,Date.parse(startedAt))
  restMinutes=breakMinutes.value
  appendRecord(true)
  phase.value = 'break'
  paused.value = false
  remainingSec.value = breakMinutes.value * 60
  endsAt = Date.now() + remainingSec.value * 1000
  lastTrayMinute = -1
  syncTray(true)
  await sendPlainNotification('专注结束', `休息 ${breakMinutes.value} 分钟`)
}

async function finishCycle() {
  report?.('rest',endsAt,restMinutes)
  stopInternal()
  await sendPlainNotification('休息结束', '可以开始下一段专注了')
}

function stopInternal() {
  if (timer) clearInterval(timer)
  timer = null
  phase.value = 'idle'
  paused.value = false
  target.value = null
  remainingSec.value = 0
  startedAt = ''
  lastTrayMinute = -1
  void updateTrayFocus(null)
}

function tick() {
  if (paused.value || phase.value === 'idle') return
  const left = Math.max(0, Math.round((endsAt - Date.now()) / 1000))
  remainingSec.value = left
  if (left <= 0) {
    if (phase.value === 'work') void enterBreak()
    else void finishCycle()
    return
  }
  syncTray()
}

function ensureTimer() {
  if (timer) return
  timer = setInterval(tick, 1000)
}

export function useFocus() {
  function setOwner(id?: number,notify?:typeof report) {
    report=notify
    if (owner === id) return
    if (phase.value !== 'idle') stop()
    owner = id
    records.value = id ? loadRecords() : []
  }

  function rest() {
    if (phase.value !== 'idle') return
    restMinutes=breakMinutes.value
    phase.value = 'break'
    remainingSec.value = breakMinutes.value * 60
    endsAt = Date.now() + remainingSec.value * 1000
    syncTray(true)
    ensureTimer()
  }

  function start(nextTarget?: FocusTarget) {
    if (phase.value !== 'idle') return
    sessionMinutes = workMinutes.value
    target.value = nextTarget || null
    phase.value = 'work'
    paused.value = false
    remainingSec.value = workMinutes.value * 60
    endsAt = Date.now() + remainingSec.value * 1000
    startedAt = new Date().toISOString()
    lastTrayMinute = -1
    syncTray(true)
    ensureTimer()
  }

  function toggle() {
    if (phase.value === 'idle') return
    if (paused.value) {
      paused.value = false
      endsAt = Date.now() + remainingSec.value * 1000
    } else {
      paused.value = true
      remainingSec.value = Math.max(0, Math.round((endsAt - Date.now()) / 1000))
    }
    syncTray(true)
  }

  function stop() {
    if (phase.value !== 'idle') appendRecord(false)
    stopInternal()
  }

  function setWorkMinutes(value: number) {
    workMinutes.value = Math.min(120, Math.max(5, Math.round(value) || 25))
    storage?.setItem(WORK_MINUTES_KEY, String(workMinutes.value))
  }

  function setBreakMinutes(value: number) {
    breakMinutes.value = Math.min(30, Math.max(1, Math.round(value) || 5))
    storage?.setItem(BREAK_MINUTES_KEY, String(breakMinutes.value))
  }

  function setSuppressNotifications(value: boolean) {
    suppressNotifications.value = value
    storage?.setItem(SUPPRESS_KEY, String(value))
  }

  const running = computed(() => phase.value !== 'idle')
  const todayMinutes = computed(() => {
    const today = new Date().toDateString()
    return records.value
      .filter(record => new Date(record.startedAt).toDateString() === today)
      .reduce((sum, record) => sum + record.actualMinutes, 0)
  })

  return {
    phase,
    paused,
    target,
    remainingSec,
    workMinutes,
    breakMinutes,
    suppressNotifications,
    records,
    running,
    todayMinutes,
    setOwner, rest, start,
    toggle,
    stop,
    setWorkMinutes,
    setBreakMinutes,
    setSuppressNotifications,
  }
}
