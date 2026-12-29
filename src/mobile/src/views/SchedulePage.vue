<script setup lang="ts">
import PullRefresh from '@/components/PullRefresh.vue'
import { useCatStore } from '@/stores/cat'
import { computed, onMounted, onUnmounted, ref, watch, nextTick } from 'vue'
import { collectPages, shiftDay, spanLabel, weekOf } from '@/utils/planner'
import SwipeEntry from '@/components/SwipeEntry.vue'
import ScheduleEditPage from './ScheduleEditPage.vue'
import AppToast from '@/components/AppToast.vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import ActionSheet, { type ActionSheetItem } from '@/components/ActionSheet.vue'
import { useLongPress } from '@/utils/longPress'
import type { CalendarDay, MyTask, PageResult, Schedule, ScheduleListResult, UserProfile } from '@web/types'
import {
  countdown,
  dateKeyInTimezone,
  describeRrule,
  isOverdue,
  occursOnDate,
  primaryTime,
  setDisplayTimezone,
  timeTypeLabel,
  urgency,

} from '@web/utils/helpers'

const router = useRouter()
const cat = useCatStore()
const auth = useAuthStore()
const canShare=ref(false)
onMounted(async()=>{
  try {canShare.value=(await auth.authedRequest<{enabled:boolean}>('/community/settings')).enabled}
  catch {canShare.value=false}
})
const toast = useToast()
const actingId = ref<number | null>(null)

/* ---------- 长按操作面板（替代桌面右键菜单） ---------- */
const sheetOpen = ref(false)
const sheetTarget = ref<Schedule | null>(null)
const { onTouchStart, onTouchMove, onTouchEnd, onTouchCancel } = useLongPress(() => {
  if (longPressItem) openSheet(longPressItem)
})
let longPressItem: Schedule | null = null

function bindLongPress(item: Schedule) {
  return {
    onTouchstart: (e: TouchEvent) => { longPressItem = item; onTouchStart(e) },
    onTouchmove: onTouchMove,
    onTouchend: onTouchEnd,
    onTouchcancel: onTouchCancel,
  }
}

function openSheet(item: Schedule) {
  sheetTarget.value = item
  sheetOpen.value = true
}

const copy=ref<Schedule>()
const defer=ref(false)
const undo=ref<Schedule>()
const owner=ref(0)
const pins=ref<number[]>([])
const pinKey=()=> 'dayliane.mobile.pins.'+owner.value
function pin(item:Schedule){
  if(!owner.value){toast.error('无法确认当前账号，请刷新后重试');return}
  const ids=pins.value.includes(item.id)?pins.value.filter(id=>id!==item.id):[item.id,...pins.value]
  try {localStorage.setItem(pinKey(),JSON.stringify(ids));pins.value=ids}
  catch {toast.error('置顶保存失败')}
}
function detail(item:Schedule){
  if(sheetOpen.value)return
  // Only the history entry for this visit remembers the selected calendar date.
  history.replaceState({...history.state,selectedDay:date.value},'')
  router.push('/schedules/'+item.id)
}
async function share(item:Schedule){
  const text=item.title+' · '+(Number.isFinite(start(item))?dateKeyInTimezone(start(item),cachedTimezone.value || undefined)+' '+clock.value.format(start(item)):'全天')
  try{
    if(navigator.share)await navigator.share({text})
    else {await navigator.clipboard.writeText(text);toast.success('已复制标题和时间')}
  }catch(e:any){if(e.name!=='AbortError')toast.error('当前设备暂不支持分享')}
}
function remove(item:Schedule){
  const what=item.seriesId?(item.occurrenceDate?'此日程实例':'整个重复系列'):'日程及其附件'
  void runAction(item,'delete','确定删除「'+item.title+'」的'+what+'？删除后不可撤销。')
}
let undoTimer:number
async function refreshDay(){
  if(viewMode.value==='month')await loadMonth()
  else await load()
}
const sheetItems = computed<ActionSheetItem[]>(() => {
  const item = sheetTarget.value
  if (!item) return []
  const list: ActionSheetItem[] = [
    { label: '查看详情', handler: () => detail(item) },
    { label: '编辑', handler: () => openEditor(item.id) },
    { label: '复制日程', handler: () => openEditor(undefined,item) },
    { label: pins.value.includes(item.id)?'取消置顶':'置顶（本机）',handler:()=>pin(item) },
    { label: '分享标题与时间', handler: () => share(item) },
  ]
  if (item.status === 'pending') {
    list.unshift({ label:item.progressTrackingEnabled?'更新进度':'完成', handler: () => runAction(item, 'complete') })
    list.push({label:'延期一天',handler:()=>openEditor(item.id,undefined,true)})
    if(!item.recoveryType)list.push({label:'开始专注',handler:()=>router.push({path:'/',query:{focus:item.id}})})
    list.push({ label: '取消日程', danger: true, handler: () => runAction(item, 'cancel', '确认取消此日程？') })
  }
  if (item.status === 'cancelled') {
    list.unshift({ label: '恢复', handler: () => runAction(item, 'restore') })
  }
  list.push({label:'删除',danger:true,handler:()=>remove(item)})
  return list
})

async function runAction(item: Schedule, action: 'complete' | 'cancel' | 'restore' | 'uncomplete' | 'delete', confirmText = '') {
  if (actingId.value !== null) return
  if(action==='complete'&&item.progressTrackingEnabled){detail(item);return}
  if(action==='complete'&&item.sourceTeamTaskId)confirmText='这将同时完成关联的团队任务，确认继续？'
  if (confirmText && !window.confirm(confirmText)) return
  actingId.value = item.id
  try {
    if(action==='delete')await auth.authedRequest('/schedules/'+item.id,{method:'DELETE'})
    else await auth.authedRequest('/schedules/'+item.id+'/'+action,{method:'PUT'})
    undo.value=undefined
    clearTimeout(undoTimer)
    if(action==='complete'){
      cat.note('/schedules/'+item.id)
      if(!item.sourceTeamTaskId){
        undo.value=item
        undoTimer=window.setTimeout(()=>undo.value=undefined,6000)
      }else toast.success('团队任务已同步完成')
    }else{
      if(action==='delete'&&pins.value.includes(item.id))pin(item)
      toast.success(action==='delete'?'已删除':action==='cancel'?'日程已取消':'已恢复待办')
    }
    await load()
  } catch (e: any) {
    toast.error(e?.message || '操作失败')
  } finally {
    actingId.value = null
  }
}
const route = useRoute()
const editor = ref<HTMLDialogElement>()
const editing = computed(() => typeof route.query.editor === 'string' && /^(new|[1-9]\d*)$/.test(route.query.editor) ? route.query.editor : '')
function openEditor(id?: number, source?:Schedule, postpone=false) {
  copy.value=source
  defer.value=postpone
  if (!sheetOpen.value) router.push({query:{...route.query, editor:id || 'new'}})
}
function closeEditor(saved = false) {
  if (window.history.state?.back?.split('?')[0] === '/schedule') router.back()
  else router.replace({query:{...route.query, editor:undefined}})
  copy.value=undefined
  defer.value=false
  if (saved) {
    load()
    if (viewMode.value === 'month') loadMonth()
  }
}
watch(editing, async value => {
  await nextTick()
  if (value) editor.value?.showModal()
  else editor.value?.close()
}, {immediate:true})

const now = ref(Date.now())
const previousDay=window.history.state?.selectedDay
const rememberedDay=typeof previousDay==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(previousDay)?previousDay:''
const date = ref(rememberedDay||dateKeyInTimezone())
const week = computed(() => weekOf(date.value))
const today = computed(() => dateKeyInTimezone(now.value, cachedTimezone.value || undefined))
const weekdays = ['一','二','三','四','五','六','日']
function selectDate(key: string) {
  date.value = key
  viewMode.value = 'day'
  load()
}
let startX = 0, startY = 0
function swipeStart(e: TouchEvent) {
  startX = e.touches[0].clientX
  startY = e.touches[0].clientY
}
function swipeEnd(e: TouchEvent) {
  const dx = e.changedTouches[0].clientX - startX
  if (Math.abs(dx) > 42 && Math.abs(dx) > Math.abs(e.changedTouches[0].clientY - startY) * 1.5) {
    selectDate(shiftDay(date.value, dx < 0 ? 7 : -7))
  }
}
const loading = ref(true)
const error = ref('')
const items = ref<Schedule[]>([])

const viewMode = ref<'day' | 'month'>('day')
const monthCursor = ref(new Date())
const monthItems = ref<Array<((Schedule | MyTask) & { sourceType: 'schedule' | 'team_task' })>>([])
const monthLoading = ref(false)
const monthError = ref('')
const cachedTimezone = ref('')

const monthLabel = computed(() => {
  const y = monthCursor.value.getFullYear()
  const m = String(monthCursor.value.getMonth() + 1).padStart(2, '0')
  return `${y}-${m}`
})
// web 的 buildMonthDays 只支持当月；这里按月份游标构建，日期归属沿用同一个 occursOnDate 口径
const monthDays = computed<CalendarDay[]>(() => {
  const year = monthCursor.value.getFullYear()
  const month = monthCursor.value.getMonth() + 1
  const tz = cachedTimezone.value || undefined
  const pad = (n: number) => String(n).padStart(2, '0')
  const firstDay = new Date(year, month - 1, 1).getDay()
  const days: CalendarDay[] = []
  for (let i = 0; i < (firstDay + 6) % 7; i++) days.push({ day: '', today: false, items: [] })
  const count = new Date(year, month, 0).getDate()
  const todayKey = today.value
  for (let d = 1; d <= count; d++) {
    const key = `${year}-${pad(month)}-${pad(d)}`
    days.push({ day: d, today: key === todayKey, items: monthItems.value.filter(item => occursOnDate(item, key, tz)) })
  }
  return days
})

let loadId = 0, monthId = 0
async function load() {
  const id = ++loadId
  loading.value = true
  error.value = ''
  try {
    const day = date.value
    const rows = await collectPages(page => auth.authedRequest<ScheduleListResult>(
      `/schedules?dateFrom=${day}&dateTo=${day}&sort=time_asc&page=${page}&size=100`,
    ))
    if (id === loadId) items.value = rows
  } catch (e: any) {
    if (id === loadId) error.value = e?.message || '加载失败'
  } finally {
    if (id === loadId) loading.value = false
  }
}

async function loadMonth() {
  const id = ++monthId
  monthLoading.value = true
  monthError.value = ''
  const year = monthCursor.value.getFullYear()
  const month = monthCursor.value.getMonth() + 1
  const dateFrom = `${monthLabel.value}-01`
  const dateTo = `${monthLabel.value}-${String(new Date(year, month, 0).getDate()).padStart(2, '0')}`
  try {
    if (!cachedTimezone.value) {
      const profile = await auth.authedRequest<UserProfile>('/user/profile')
      cachedTimezone.value = profile.timezone
      setDisplayTimezone(profile.timezone)
    }
    const query = `dateFrom=${dateFrom}&dateTo=${dateTo}&sort=time_asc&size=200`
    const [personal, assigned] = await Promise.all([
      collectPages(page => auth.authedRequest<PageResult<Schedule>>(`/schedules?${query}&page=${page}`)),
      collectPages(page => auth.authedRequest<PageResult<MyTask>>(`/team-tasks/my?${query}&page=${page}`)),
    ])
    if (id !== monthId) return
    monthItems.value = [
      ...personal.map(item => ({ ...item, sourceType: 'schedule' as const })),
      // 与 web 端口径一致：待审批与审批驳回的任务不上月历
      ...assigned
        .filter(item => !['pending_approval', 'approval_rejected'].includes(item.status))
        .map(item => ({ ...item, sourceType: 'team_task' as const })),
    ]
  } catch (e: any) {
    if (id === monthId) monthError.value = e?.message || '月历加载失败'
  } finally {
    if (id === monthId) monthLoading.value = false
  }
}

function enterMonth() {
  viewMode.value = 'month'
  const [y, m] = date.value.split('-').map(Number)
  monthCursor.value = new Date(y, m - 1, 1)
  loadMonth()
}

function shiftMonth(delta: number) {
  monthCursor.value = new Date(monthCursor.value.getFullYear(), monthCursor.value.getMonth() + delta, 1)
  loadMonth()
}

function pickDay(day: number | '') {
  if (day === '') return
  date.value = `${monthLabel.value}-${String(day).padStart(2, '0')}`
  viewMode.value = 'day'
  load()
}

let timer: number
onMounted(async () => {
  timer = window.setInterval(() => {
    const previous = today.value
    now.value = Date.now()
    if (previous !== today.value && date.value === previous && !editing.value && viewMode.value === 'day') selectDate(today.value)
  }, 15000)
  const profile = await auth.authedRequest<UserProfile>('/user/profile').catch(() => null)
  if (profile?.timezone) {
    owner.value=profile.id
    try{
      const stored=JSON.parse(localStorage.getItem(pinKey())||'[]')
      if(Array.isArray(stored))pins.value=stored.filter(Number.isSafeInteger)
    }catch{}
    cachedTimezone.value = profile.timezone
    setDisplayTimezone(cachedTimezone.value)
    now.value = Date.now()
    if (!loadId && !rememberedDay) date.value = dateKeyInTimezone()
  }
  load()
})
onUnmounted(() => {clearInterval(timer);clearTimeout(undoTimer)})
const clock = computed(() => new Intl.DateTimeFormat('zh-CN', {
  timeZone: cachedTimezone.value || undefined, hour:'2-digit', minute:'2-digit', hour12:false,
}))
function start(item: Schedule) {
  return Date.parse(item.startTime || item.deadlineTime || item.endTime) || Infinity
}
const spans = computed(() => new Map(items.value.map(item => [
  item.id, item.startTime && item.endTime ? spanLabel(item.startTime, item.endTime, date.value, clock.value) : undefined
])))
const sortedItems = computed(() => [...items.value].sort((a,b) => Number(pins.value.includes(b.id))-Number(pins.value.includes(a.id)) || start(a) - start(b)))
const nowIndex = computed(() => {
  if (date.value !== today.value) return -1
  const i = sortedItems.value.findIndex(item => !pins.value.includes(item.id) && start(item) > now.value)
  return i < 0 ? items.value.length : i
})
const completed = computed(() => items.value.filter(i => i.status === 'completed').length)
const colors = ['#218574','#ce8544','#7883d1','#c66583','#398db2']
function tone(item:Schedule) {
  return colors[(item.groupId || 0) % colors.length]
}

function countdownOf(item: Schedule) {
  if (item.status !== 'pending') return ''
  return countdown(primaryTime(item), item.timeType)
}

</script>

<template>
  <div class="page planner">
    <PullRefresh :refresh="refreshDay" :disabled="loading || monthLoading || !!editing || sheetOpen || actingId!==null"/>
    <header class="page-header">
      <div><h1>日程</h1><p class="page-subtitle">{{ date.slice(0,4) }} 年 {{ Number(date.slice(5,7)) }} 月</p></div>
      <router-link v-if="canShare" to="/community?shareSchedule=1" class="share-link">分享日程</router-link>
      <button class="add" @click="openEditor()">＋ 新建</button>
    </header>
    <section class="calendar card">
      <div class="controls">
        <button :aria-label="viewMode === 'day' ? '上一周' : '上一月'" @click="viewMode === 'day' ? selectDate(shiftDay(date,-7)) : shiftMonth(-1)">‹</button>
        <button class="expand" :aria-expanded="viewMode === 'month'" @click="viewMode === 'day' ? enterMonth() : viewMode = 'day'">
          {{ viewMode === 'day' ? '展开月历 ﹀' : monthLabel + ' ︿' }}
        </button>
        <button :aria-label="viewMode === 'day' ? '下一周' : '下一月'" @click="viewMode === 'day' ? selectDate(shiftDay(date,7)) : shiftMonth(1)">›</button>
        <button class="back-today" @click="selectDate(today)">今天</button>
      </div>
      <div v-if="viewMode === 'day'" class="seven week" @touchstart.passive="swipeStart" @touchend.passive="swipeEnd">
        <button v-for="(key,i) in week" :key="key" :aria-label="key" :aria-pressed="key === date"
          :class="{current:key===today}" @click="selectDate(key)">
          <small>{{ weekdays[i] }}</small><b>{{ Number(key.slice(-2)) }}</b>
        </button>
      </div>
      <StateBlock v-else-if="monthLoading" kind="loading"/>
      <StateBlock v-else-if="monthError" kind="error" :detail="monthError" @retry="loadMonth"/>
      <div v-else class="seven month" aria-label="个人日程和团队任务总数">
        <small v-for="day in weekdays" :key="day">{{ day }}</small>
        <button v-for="(cell,index) in monthDays" :key="index" :disabled="!cell.day" :class="{current:cell.today}"
          :aria-pressed="!!cell.day && date === monthLabel + '-' + String(cell.day).padStart(2,'0')" @click="pickDay(cell.day)">
          {{ cell.day }}<small v-if="cell.items.length">{{ cell.items.length }}项</small>
        </button>
      </div>
    </section>
    <div class="summary">
      <h2>{{ date === today ? '今天' : Number(date.slice(5,7)) + '月' + Number(date.slice(-2)) + '日' }} · 个人日程</h2>
      <small v-if="!loading && !error">已完成 {{ completed }} / {{ items.length }}</small>
    </div>
    <StateBlock v-if="loading" kind="loading"/>
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load"/>
    <section v-else-if="!items.length" class="card blank">
      <h2>这一天还没有安排</h2><button class="ghost-button" @click="openEditor()">＋ 添加日程</button>
    </section>
    <div v-else class="rail">
      <template v-for="(item,index) in sortedItems" :key="item.id + '-' + item.occurrenceDate">
        <div v-if="index === nowIndex" class="now">{{ clock.format(now) }} 现在</div>
        <article @click.capture="sheetOpen && $event.stopPropagation()" v-bind="bindLongPress(item)" :style="{'--tone':tone(item)}" @contextmenu.prevent="openSheet(item)">
          <time>{{ spans.get(item.id)?.continued ? '延续' : isFinite(start(item)) ? clock.format(start(item)) : '全天' }}</time>
          <SwipeEntry :title="item.title" :pending="item.status==='pending'" :locked="actingId!==null" :progress="item.progressTrackingEnabled" @complete="runAction(item,'complete')" @defer="openEditor(item.id,undefined,true)" @remove="remove(item)">
          <div class="entry card">
            <button class="main" @click="detail(item)">
              <small v-if="pins.includes(item.id)">置顶</small>
              <small>{{ item.groupName || '个人' }} · {{ timeTypeLabel(item.timeType) }}<template v-if="item.rrule"> · {{ describeRrule(item.rrule) }}</template></small>
              <strong :class="{done:item.status !== 'pending'}">{{ item.title }}</strong><span v-if="item.recoveryType" class="recovery-badge">恢复 · {{ item.fatigueLabel }}</span>
              <small v-if="spans.get(item.id)">{{ spans.get(item.id)?.range }}</small>
              <small v-else-if="item.endTime">结束 {{ clock.format(new Date(item.endTime)) }}</small>
            </button>
            <div class="tools">
              <small :class="item.status === 'pending' ? (isOverdue(item) ? 'late' : 'countdown-' + urgency(primaryTime(item), item.timeType)) : ''">{{ item.status === 'completed' ? '已完成' : item.status === 'cancelled' ? '已取消' : countdownOf(item) || '待办' }}</small>
              <button v-if="item.status !== 'completed'" :disabled="actingId !== null" @click="runAction(item,item.status === 'pending' ? 'complete' : 'restore')">{{ item.status === 'pending' ? item.progressTrackingEnabled?'进度':'完成' : '恢复' }}</button>
              <button aria-label="更多操作" @click="openSheet(item)">•••</button>
            </div>
          </div>
          </SwipeEntry>
        </article>
      </template>
      <div v-if="nowIndex === items.length" class="now">{{ clock.format(now) }} 现在</div>
    </div>
    <div v-if="undo" class="undo" role="status">已完成日程 <button :disabled="actingId!==null" @click="runAction(undo,'uncomplete')">撤销</button></div>
    <dialog ref="editor" aria-label="日程编辑面板" @cancel.prevent="closeEditor()">
      <ScheduleEditPage v-if="editing" :key="editing" :editor-id="editing" :copy="copy" :defer="defer" :selected-date="date" @close="closeEditor"/>
      <AppToast/>
    </dialog>
    <ActionSheet :open="sheetOpen" :title="sheetTarget?.title" :items="sheetItems" @close="sheetOpen = false"/>
  </div>
</template>

<style scoped>
.undo {position:fixed;bottom:calc(82px + var(--safe-bottom));left:50%;transform:translateX(-50%);background:#163733;color:white;border-radius:18px;padding:4px 18px;display:flex;align-items:center;gap:20px;z-index:6;white-space:nowrap}
.undo button {color:#90ecd8;font-weight:600}
button {border:0;background:none;color:inherit;padding:0;min-height:44px;cursor:pointer}
.calendar {padding:4px 6px 10px;border-radius:22px}
.controls,.summary,.tools,.now {display:flex;align-items:center}
.controls button {min-width:44px;font-size:23px}
.controls .expand,.controls .back-today {font-size:14px;font-weight:600}
.controls .back-today {margin-left:auto;color:var(--brand-strong);padding-right:8px}
.seven {display:grid;grid-template-columns:repeat(7,minmax(0,1fr));text-align:center}
.seven button {position:relative;border-radius:14px;display:grid;place-content:center;gap:5px;font-size:15px}
.seven small,.summary small,.tools small {color:var(--text-secondary);font-size:12px}
.week {touch-action:pan-y}
.week button {height:65px}
.current {color:var(--brand-strong);background:var(--mist)}
.week .current:after {content:"";position:absolute;bottom:3px;left:45%;width:5px;height:5px;background:currentColor;border-radius:50%}
.seven [aria-pressed=true] {color:white;background:#137969}
.seven [aria-pressed=true] small {color:white}
.month button {gap:0;font-size:14px;height:48px}
.month>small {padding:8px}
.summary {justify-content:space-between;margin-top:6px}
.summary h2 {font-size:17px;margin:0}
.blank {text-align:center;padding:36px 12px}
.blank .ghost-button {padding:0 16px;color:var(--brand-strong);background:var(--mist)}
.rail {background:linear-gradient(var(--border),var(--border)) 54px 0/2px 100% no-repeat}
article {display:grid;grid-template-columns:70px minmax(0,1fr);padding:6px 0}
time {position:relative;font-size:13px;font-weight:600;padding-top:14px;font-variant-numeric:tabular-nums}
time:after {content:"";position:absolute;top:16px;left:48px;width:10px;height:10px;border:2px solid var(--surface);border-radius:50%;background:var(--tone)}
.entry {padding:0 10px 0 14px;box-shadow:0 4px 18px #15312806;border-radius:18px;background:linear-gradient(100deg,color-mix(in srgb,var(--tone) 8%,var(--card)),var(--card))}
.main {text-align:left;width:100%;display:grid;gap:6px;overflow-wrap:anywhere;padding:12px 0 5px}
.main small {font-size:12px;color:color-mix(in srgb,var(--tone) 60%,var(--text))}
.done {text-decoration:line-through;color:var(--text-secondary)}
.tools small {margin-right:auto}
.tools button {min-width:44px;color:var(--brand-strong);font-size:14px;font-weight:600}
.tools .late {color:var(--danger)}
.now {color:var(--brand-strong);font-size:12px;font-weight:bold;gap:6px;background:var(--surface);padding:6px 0}
.now:after {content:"";height:1px;flex:1;background:currentColor}
dialog {position:fixed;inset:auto 0 0;padding:0;border:0;width:min(100%,650px);max-width:none;margin:0 auto;max-height:94dvh;border-radius:26px 26px 0 0;color:var(--text);background:var(--surface);overscroll-behavior:contain}
dialog::backdrop {background:#092b2b70}
.share-link {margin-left:auto;margin-right:10px;color:var(--brand-strong);font-size:14px;font-weight:600;text-decoration:none}
</style>
