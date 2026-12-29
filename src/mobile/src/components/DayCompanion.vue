<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { completedTarget } from '../utils/companion'
import { execution, type Target } from '@web/utils/execution'
import { logRound } from '@web/utils/catDiary'
import { catProfile } from '@web/utils/companion'
import DaiCat from '@web/components/DaiCat.vue'
import { dateKeyInTimezone } from '@web/utils/helpers'
import { shiftDay } from '@/utils/planner'
import type { FatigueReport, FatigueProfile, NotificationPreference } from '@web/types'
import type { agenda, todayMood } from '@/utils/today'
import { allowReminder, clockText, minute, newDay, pause, remaining, settle, startBreak, startFocus, type Companion } from '@/utils/companion'

const props = defineProps<{
  user: number
  date: string
  zone: string
  hour: number
  rows: ReturnType<typeof agenda>
  mood: ReturnType<typeof todayMood>
  profile?: FatigueProfile
}>()
const catName = computed(()=>catProfile.value.name)
const auth = useAuthStore()
const key = 'dayliane.companion.v1.' + props.user
const prefs = ref<NotificationPreference>()
const temporary = ref(false)
const now = ref(Date.now())
const minutes = ref(25)
const yesterday = ref<number | null>(null)
const change = computed(() => {
  if (!props.mood.rated || props.mood.rating == null || yesterday.value == null) return ''
  const diff = props.mood.rating - yesterday.value
  return diff ? '比昨天' + (diff > 0 ? '高' : '低') + Math.abs(diff) + ' 分' : '与昨天持平'
})
const panel = ref<HTMLDialogElement>()
const view = ref<'focus'|'review'>('focus')
const localClock = new Intl.DateTimeFormat('en-GB',{hour:'2-digit',minute:'2-digit',hourCycle:'h23',timeZone:props.zone})
const state = ref<Companion>(newDay(props.date))
function restore() {
  try {
    const saved = localStorage.getItem(key)
    if (saved) {
      const data: Companion = JSON.parse(saved)
      if (typeof data.date === 'string' && Number.isFinite(data.minutes) && Number.isFinite(data.rounds)) state.value = data
    } else state.value = newDay(props.date)
  } catch { temporary.value = true }
  tick()
}
function tick() {
  now.value = Date.now()
  // When a sleeping tab wakes, the parent may still be displaying yesterday.
  const date = dateKeyInTimezone(now.value, props.zone)
  const {focus,restUntil}=state.value
  if(focus?.until && focus.until<=now.value){
    logRound(props.user,auth.authedRequest,'focus',focus.until,focus.duration/minute)
    const finished=completedTarget(focus,now.value)
    if(finished)execution(props.user,finished.target,auth.authedRequest).enqueue([finished.round])
  }
  if(restUntil && restUntil<=now.value)logRound(props.user,auth.authedRequest,'rest',restUntil,5)
  settle(state.value,now.value,date,props.zone)
}
function sync(event: StorageEvent) {
  if (event.key === key || event.key === null) restore()
}
let interval: number
watch(state, () => {
  try { localStorage.setItem(key, JSON.stringify(state.value)) }
  catch { temporary.value = true }
}, {deep:true})
onMounted(() => {
  restore()
  interval = window.setInterval(tick,1000)
  document.addEventListener('visibilitychange',tick)
  window.addEventListener('storage',sync)
  if (props.mood.enabled) auth.authedRequest<NotificationPreference>('/notifications/preferences')
    .then(result => { prefs.value = result }).catch(() => { /* No prompts without verified preferences. */ })
})
onUnmounted(() => {
  clearInterval(interval)
  document.removeEventListener('visibilitychange',tick)
  window.removeEventListener('storage',sync)
})

const personal = computed(() => props.rows.filter(row => !row.team))
const team = computed(() => props.rows.filter(row => row.team))
const done = computed(() => props.rows.filter(row => row.done).length)
const pending = computed(() => props.rows.filter(row => !row.done))
const left = computed(() => state.value.restUntil ? state.value.restUntil - now.value :
  state.value.focus ? remaining(state.value.focus, now.value) : minutes.value * minute)
const progress = computed(() => 1 - left.value / (state.value.restUntil ? 5*minute : state.value.focus?.duration || minutes.value*minute))
const label = computed(() => state.value.restUntil ? '休息中' : state.value.finished === 'rest' ? '休息结束' :
  state.value.finished === 'focus' ? '专注完成' : state.value.focus ? state.value.focus.until ? '专注中' : '已暂停' : '专注陪伴')
const reminder = computed(() => {
  const s = state.value
  if (!props.mood.enabled || s.dismissed || s.restUntil || s.mutedUntil > now.value ||
    !allowReminder(props.profile,prefs.value,localClock.format(now.value),props.date)) return ''
  if (s.finished === 'focus') return '这一轮完成啦，和'+catProfile.value.name+'一起伸个懒腰吧。'
  if (s.finished === 'rest') return ''
  if (s.focus) {
    if (!s.focus.until || s.focus.duration - left.value < 25*minute) return ''
    return '这一轮已专注 ' + Math.floor((s.focus.duration - left.value) / minute) + ' 分钟，要不要歇一会儿？'
  }
  if (props.mood.dynamic) return props.mood.dynamic.score>=70 ? '当前疲劳偏高，先休息一下再继续吧。' : ''
  if (props.mood.pose >= 3) return props.mood.rated ? '你今天感觉很累，先歇一会儿吧。' : '今天安排较满，给自己留点空吧。'
  return ''
})

function open(tab: 'focus'|'review') {
  tick()
  view.value = tab
  if (!panel.value?.open) panel.value?.showModal()
  if (tab === 'review' && props.mood.rated && yesterday.value === null) {
    auth.authedRequest<FatigueReport>('/fatigue/report?period=week').then(data => {
      yesterday.value = data.trend.find(t => t.localDate === shiftDay(props.date,-1))?.surveyScore ?? null
    }).catch(() => { /* The daily summary remains available offline. */ })
  }
}
function focusOn(title:string,target:Target){
  tick()
  open('focus')
  if(!state.value.focus && !state.value.restUntil){
    state.value.finished=undefined
    state.value.focus={...startFocus(minutes.value,now.value),title,target,startedAt:now.value}
    return true
  }
  return false
}
defineExpose({focusOn})
function toggle() {
  tick()
  const s = state.value
  if (s.finished === 'focus' || s.restUntil) return
  s.finished = undefined
  if (!s.focus) s.focus = startFocus(minutes.value, now.value)
  else if (s.focus.until) pause(s.focus,now.value)
  else s.focus.until = now.value + s.focus.remaining
}
function rest() {
  tick()
  startBreak(state.value,now.value)
  open('focus')
}
function stop() {
  if (state.value.restUntil) {
    state.value.restUntil = undefined
    state.value.mutedUntil = now.value + 15*minute
  } else if (state.value.focus) {
    if (!window.confirm('结束本轮专注？未完成的时间不会计入今日总结。')) return
    state.value.focus = undefined
  }
  state.value.finished = undefined
}
</script>

<template>
  <div class="companion">
    <div class="quick">
      <button @click="open('focus')">
        <svg viewBox="0 0 24 24"><circle cx="12" cy="14" r="8"/><path d="M10 2h4m-2 0v4m0 4v4l3 2m3-8 2-2"/></svg>
        <span>{{ label }}<small v-if="(state.focus || state.restUntil) && !state.finished">{{ clockText(left) }}</small>
          <small v-else>{{ state.minutes ? '今日 '+state.minutes+' 分钟' : '和'+catName+'一起' }}</small></span>
      </button>
      <button @click="open('review')">
        <svg viewBox="0 0 24 24"><rect x="4" y="4" width="16" height="17" rx="3"/><path d="M8 2v4m8-4v4M8 11h8m-8 5h5"/></svg>
        <span>每日总结<small>{{ hour >= 18 ? '晚间回顾 · ' : '' }}完成 {{ done }}/{{ rows.length }}</small></span>
      </button>
    </div>
    <section v-if="reminder" class="prompt" role="status">
      <b>{{catName}}提醒</b>　{{ reminder }}
      <div><button @click="rest">休息 5 分钟</button><button @click="state.mutedUntil = now + 15*minute">15 分钟后</button><button @click="state.dismissed=true">今日不再提醒</button></div>
    </section>
    <dialog ref="panel" :aria-label="view==='focus' ? '专注陪伴' : '每日总结'">
      <header><b>{{ view==='focus' ? label : '每日总结' }}</b><button aria-label="关闭" @click="panel?.close()">×</button></header>
      <template v-if="view==='focus'">
        <strong v-if="state.focus?.title" style="overflow-wrap:anywhere">{{state.focus.title}}</strong>
        <div class="dial"  :style="{'--progress':Math.max(0,progress)*360+'deg'}">
          <DaiCat :studying="!!state.focus?.until" :pose="state.restUntil ? 4 : state.finished === 'focus' ? 0 : 1"/>
          <strong role="timer">{{ state.finished ? '00:00' : clockText(left) }}</strong>
        </div>
        <p>{{ state.finished === 'focus' ? '这一轮完成啦，今天已专注 '+state.minutes+' 分钟。' : state.finished === 'rest' ? '休息结束，准备好了再继续。' : state.restUntil ? '放松一下，'+catName+'也打个盹。' : state.focus ? catName+'在陪你，收起面板也能继续计时。' : '选一段时间，和'+catName+'一起专心做一件事。' }}</p>
        <div v-if="!state.focus && !state.restUntil && !state.finished" class="choices">
          <button v-for="n in [15,25,45]" :key="n" :aria-pressed="minutes===n" @click="minutes=n">{{ n }} 分钟</button>
        </div>
        <button v-if="reminder && state.focus?.until" class="take-break" @click="rest">暂停专注，休息 5 分钟</button>
        <div class="controls">
          <button v-if="state.restUntil" class="go" @click="stop">结束休息</button>
          <template v-else-if="state.finished === 'focus'">
            <button @click="state.finished=undefined">再来一轮</button><button class="go" @click="rest">休息 5 分钟</button>
          </template>
          <template v-else>
            <button v-if="state.focus" @click="stop">结束本轮</button>
            <button class="go" @click="toggle">{{ !state.focus ? '开始专注' : state.focus.until ? '暂停' : '继续专注' }}</button>
          </template>
        </div>
        <button v-if="state.finished" @click="state.finished=undefined; panel?.close()">知道了</button>
        <small>{{ temporary ? '本机存储不可用，离开首页后计时可能丢失。' : '本机计时 · 仅统计完整轮次，不会自动完成日程' }}</small>
      </template>
      <template v-else>
        <section class="recap">
          <div>{{ date }}<h2>{{ rows.length ? '已完成 '+done+' / '+rows.length+' 项' : '今天暂无安排' }}</h2>
          {{ !rows.length ? '也可以给自己留白。' : pending.length ? '按自己的节奏来。' : '全部完成，今天辛苦啦！' }}</div>
          <DaiCat :pose="mood.pose"/>
        </section>
        <dl>
          <dt>个人日程</dt><dd>{{ personal.filter(r=>r.done).length }} / {{ personal.length }}</dd>
          <dt>团队任务</dt><dd>{{ team.filter(r=>r.done).length }} / {{ team.length }}</dd>
          <dt>本机专注</dt><dd>{{ state.rounds }} 轮 · {{ state.minutes }} 分钟</dd>
          <template v-if="mood.enabled">
            <template v-if="mood.dynamic"><dt>动态疲劳</dt><dd>{{mood.dynamic.score}} 分 · 已抵扣 {{mood.dynamic.relief}} 分</dd></template>
            <dt>预计负载</dt><dd>{{ mood.prediction ?? '暂无数据' }}</dd>
            <dt>今日自评</dt><dd>{{ mood.rated ? mood.rating : '未记录' }}<small v-if="change">{{ change }}</small></dd>
          </template>
        </dl>
        <details v-if="pending.length"><summary>剩余 {{ pending.length }} 项</summary>
          <router-link v-for="row in pending" :key="row.to" :to="row.to">{{ row.title }} ›</router-link>
        </details>
        <router-link v-if="mood.enabled" class="go" to="/fatigue?tab=report&from=today">查看疲劳趋势</router-link>
      </template>
    </dialog>
  </div>
</template>

<style scoped>
.companion {font-size:14px}
button,a {color:inherit;border:none;background:none;min-height:44px;font-weight:600;cursor:pointer;text-decoration:none}
.quick,.controls,.choices,.prompt div,header,.recap {display:flex;align-items:center}
.quick {padding:10px 0;background:var(--card);border-radius:18px;box-shadow:0 4px 16px #13463809}
.quick button {display:flex;align-items:center;flex:1;gap:9px;padding:0 8px 0 4%;text-align:left}
.quick button+button {border-left:1px solid var(--border)}
.quick svg {width:36px;height:36px;stroke:var(--brand-strong);stroke-width:1.8;stroke-linecap:round;fill:none;background:var(--mist);border-radius:13px;padding:7px}
.quick button+button svg {background:#fff1d9;stroke:#a56520}
small {display:block;font-size:12px;color:var(--text-secondary);font-weight:400;margin-top:3px;line-height:1.55}
.prompt {margin-top:10px;background:var(--mist);padding:14px 12px 6px;border-radius:16px;line-height:1.6}
.prompt b,.prompt button {color:var(--brand-strong)}
.prompt div {justify-content:space-between;flex-wrap:wrap}
.prompt button {font-size:13px;padding:0 3px}
dialog {position:fixed;inset:auto 0 0;margin:0 auto;width:min(100%,480px);max-width:100%;max-height:92dvh;padding:8px 20px calc(24px + var(--safe-bottom));background:var(--card);color:var(--text);border-radius:26px 26px 0 0;border:0;text-align:center;overscroll-behavior:contain}
dialog::backdrop {background:#0d292963}
header {justify-content:space-between;font-size:18px}
header button {font-size:25px;min-width:44px;color:var(--text-secondary)}
.dial {margin:12px auto;width:min(216px,60vw);aspect-ratio:1;display:grid;justify-items:center;align-content:center;border-radius:50%;background:radial-gradient(closest-side,var(--surface) 92%,transparent 93%),conic-gradient(var(--brand) var(--progress),var(--mist) 0)}
.dial svg {width:56%}
.dial strong {font-size:30px;font-variant-numeric:tabular-nums}
dialog p {line-height:1.6}
.controls,.choices {gap:8px;margin:14px 0}
.controls button,.choices button {flex:1;border-radius:14px;background:var(--surface)}
.choices [aria-pressed=true] {background:var(--mist);color:var(--brand-strong);outline:1px solid}
.take-break {color:var(--brand-strong)}
dialog .go {display:grid;place-content:center;border-radius:14px;background:#137969;color:white}
.recap {justify-content:space-between;text-align:left;padding:12px 16px;background:var(--mist);border-radius:18px;margin-top:10px;font-size:13px}
.recap svg {width:36%}
.recap h2 {margin:6px 0;font-size:19px}
dl {display:grid;grid-template-columns:1fr auto;text-align:left;line-height:2.7}
dd {margin:0;font-weight:600;text-align:right}
details {text-align:left;border-top:1px solid var(--border);margin-bottom:12px}
details a,summary {display:block;line-height:1.6;padding:12px 0;overflow-wrap:anywhere;color:var(--brand-strong)}
summary {display:list-item;cursor:pointer}
@media(max-width:370px){.quick button {gap:6px;padding-left:8px}.quick svg {width:30px;height:30px;padding:5px}}
</style>
