<script setup lang="ts">
import DynamicSummary from '@web/components/DynamicSummary.vue'
import PullRefresh from '@/components/PullRefresh.vue'
import { useToast } from '@/stores/toast'
import { useRoute, useRouter } from 'vue-router'
import ScheduleEditPage from './ScheduleEditPage.vue'
import AppToast from '@/components/AppToast.vue'
import CatHouse from '@web/components/CatHouse.vue'
import { catProfile, petCat, occasion } from '@web/utils/companion'
import PlanningAssistant from '@web/components/PlanningAssistant.vue'
import { computed, onMounted, onUnmounted, watch, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { useCatStore, type CatReaction } from '@/stores/cat'
import DayCompanion from '@/components/DayCompanion.vue'
import DaiCat from '@web/components/DaiCat.vue'
import { todayMood, agenda } from '@/utils/today'
import { useUnreadStore } from '@/stores/unread'
import StateBlock from '@/components/StateBlock.vue'
import type { FatigueSurveyToday, TodayOverview, UpcomingOverview, UserProfile } from '@web/types'
import { dateKeyInTimezone, formatTime, primaryTime, setDisplayTimezone } from '@web/utils/helpers'

const createPanel=ref<HTMLDialogElement>()
const creating=ref(false)
function create(){
  creating.value=true
  createPanel.value?.showModal()
}
function closeCreate(saved:boolean){
  createPanel.value?.close()
  creating.value=false
  if(saved)void load()
}
const route=useRoute(), router=useRouter()
const toast=useToast()
const companion=ref<InstanceType<typeof DayCompanion>>()
watch([companion,()=>route.query.focus],async ([panel,id])=>{
  if(!panel||typeof id!=='string'||!/^\d+$/.test(id))return
  const team=route.query.focusKind==='team_task'
  await router.replace({path:'/',query:{...route.query,focus:undefined,focusKind:undefined}})
  const task=await auth.authedRequest<{title:string;status:string;assignStatus?:string}>((team?'/team-tasks/':'/schedules/')+id).catch(()=>null)
  if(companion.value!==panel)return
  if(!task || (team ? !['active','unassigned'].includes(task.status)||task.assignStatus!=='accepted' : task.status!=='pending')){
    toast.error('未能开启专注，请检查网络或任务状态')
    return
  }
  if(!panel.focusOn(task.title,{kind:team?'team_task':'schedule',id:Number(id)}))
    toast.error('请先结束正在进行的专注或休息')
},{flush:'post'})
const catName = computed(()=>catProfile.value.name)
const auth = useAuthStore()
const loading = ref(true)
const error = ref('')
const overview = ref<TodayOverview | null>(null)
const upcoming = ref<UpcomingOverview | null>(null)
const profile = ref<UserProfile | null>(null)
const aiPlan = ref('')
const aiPlanLoading = ref(false)
const aiPlanError = ref('')

const cat = useCatStore()
const reaction = ref<CatReaction>()
let reactionTimer: number
function react(action?: CatReaction) {
  clearTimeout(reactionTimer)
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches && action !== 'pet') action = undefined
  reaction.value = action
  if (action) reactionTimer = window.setTimeout(() => { reaction.value = undefined }, action === 'pet' ? 1250 : 2100)
}

function recordPet() {
  if (overview.value?.date && profile.value) void petCat(auth.authedRequest,overview.value.date).catch(()=>{})
}
const unread = useUnreadStore()
const survey = ref<FatigueSurveyToday | null>(null)
const partialError = ref(false)
const now = ref(Date.now())
const mood = computed(() => todayMood(overview.value, survey.value))
const rows = computed(() => overview.value ? agenda(overview.value, now.value) : [])
const next = computed(() => rows.value.find(row => row.active) || rows.value.find(row => !row.done && !row.late))
const zone = computed(() => overview.value?.timezone || profile.value?.timezone)
const clock = computed(() => new Intl.DateTimeFormat('zh-CN', {timeZone:zone.value, hour:'2-digit', minute:'2-digit', hour12:false}))
const hour = computed(() => Number(clock.value.format(now.value).split(':')[0]))
const scene = computed(() => hour.value < 6 || hour.value >= 18 ? 'night' : hour.value < 12 ? 'morning' : 'afternoon')
const greeting = computed(() => hour.value < 6 ? '夜深了' : hour.value < 12 ? '早上好' : hour.value < 18 ? '下午好' : '晚上好')
const date = computed(() => new Intl.DateTimeFormat('zh-CN', {timeZone:zone.value, month:'long', day:'numeric', weekday:'long'}).format(now.value))
let version = 0
let timer: number
async function load() {
  react()
  const id = ++version
  overview.value = survey.value = profile.value = upcoming.value = null
  aiPlan.value = aiPlanError.value = error.value = ''
  partialError.value = aiPlanLoading.value = false
  loading.value = true
  const failed = () => { if (id === version) partialError.value = true }
  auth.authedRequest<UserProfile>('/user/profile').then(v => { if (id === version) profile.value = v }).catch(failed)
  auth.authedRequest<UpcomingOverview>('/home/upcoming').then(v => { if (id === version) upcoming.value = v }).catch(failed)
  try {
    const data = await auth.authedRequest<TodayOverview>('/home/today')
    if (id !== version) return
    if (data.timezone) setDisplayTimezone(data.timezone)
    data.date ||= dateKeyInTimezone(now.value, data.timezone)
    overview.value = data
    react(cat.consume(rows.value))
    if (mood.value.enabled) {
      auth.authedRequest<FatigueSurveyToday>('/fatigue/survey/today?date=' + data.date)
        .then(v => { if (id === version) survey.value = v }).catch(failed)
    }
  } catch (e: any) {
    if (id === version) error.value = e?.message || '加载失败'
  } finally {
    if (id === version) loading.value = false
  }
}
function tick() {
  if (document.hidden) return
  now.value = Date.now()
  if (overview.value && overview.value.date !== dateKeyInTimezone(now.value, zone.value)) load()
}
watch(() => auth.accessToken, token => {
  if (token) load()
  else { version++; overview.value = survey.value = profile.value = upcoming.value = null }
})
async function refreshFatigue(){
  tick()
  const day=overview.value
  if(document.hidden || !day || !auth.accessToken)return
  const data=await auth.authedRequest<NonNullable<TodayOverview['fatigue']>>('/fatigue/daily').catch(()=>null)
  if(data && day===overview.value && data.localDate===day.date)day.fatigue=data
}
onMounted(() => {
  load()
  timer = window.setInterval(tick, 15000)
  document.addEventListener('visibilitychange', refreshFatigue)
})
onUnmounted(() => {
  version++
  clearTimeout(reactionTimer)
  clearInterval(timer)
  document.removeEventListener('visibilitychange', refreshFatigue)
})

async function loadAiPlan() {
  if (aiPlanLoading.value) return
  const id = version
  aiPlanLoading.value = true
  aiPlanError.value = ''
  try {
    const result = await auth.authedRequest<{ suggestion?: string; rawText?: string }>('/ai/home/daily-plan', {
      method: 'POST',
      body: JSON.stringify({}),
    })
    if (id === version) aiPlan.value = result.suggestion || result.rawText || ''
  } catch (e: any) {
    if (id === version) aiPlanError.value = e?.message || 'AI 计划加载失败，请稍后重试'
  } finally {
    if (id === version) aiPlanLoading.value = false
  }
}

type UpcomingItem = UpcomingOverview['list'][number]
// 未来七天按本地日期分组；dateKey 与月历共用 dateKeyInTimezone 口径
const upcomingGroups = computed<Array<{ key: string; items: UpcomingItem[] }>>(() => {
  const groups = new Map<string, UpcomingItem[]>()
  for (const item of upcoming.value?.list ?? []) {
    const anyItem = item as any
    const value = anyItem.occurrenceDate || anyItem.startTime || anyItem.deadlineTime || anyItem.effectiveTime
    const key = anyItem.occurrenceDate || (value ? dateKeyInTimezone(value) : '')
    if (!key || key === overview.value?.date) continue
    if (!groups.has(key)) groups.set(key, [])
    groups.get(key)!.push(item)
  }
  return [...groups.entries()].sort(([a], [b]) => a.localeCompare(b)).map(([key, items]) => ({ key, items }))
})

function timeOf(item: any) {
  const value = item.startTime || primaryTime(item)
  return value ? formatTime(value) : '全天'
}
</script>

<template>
  <div class="page today">
    <PullRefresh :refresh="load" :disabled="loading || creating"/>
    <header class="page-header">
      <div class="hello">
        <h1>{{ greeting }}{{ profile?.nickname ? '，' + profile.nickname : '' }}</h1>
        <p class="page-subtitle">{{ date }}</p>
      </div>
      <router-link class="bell" to="/notifications" aria-label="通知">
        <svg viewBox="0 0 24 24" width="23" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M6 9a6 6 0 0 1 12 0c0 5 2 6 2 7H4c0-1 2-2 2-7M10 20q2 2 4 0M12 2v1"/></svg>
        <span v-if="unread.count" class="tab-badge">{{ unread.count > 99 ? '99+' : unread.count }}</span>
      </router-link>
    </header>
    <dialog ref="createPanel" class="bottom-dialog" aria-label="快速创建日程" @cancel.prevent="closeCreate(false)">
      <ScheduleEditPage v-if="creating" editor-id="new" :selected-date="overview?.date" @close="closeCreate"/>
      <AppToast/>
    </dialog>
    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />
    <template v-else-if="overview">
      <section class="mood" :class="[{warm:mood.pose >= 2},scene]">
        <button class="cat" type="button" :aria-label="'摸摸'+catName" @click="react('pet'); recordPet()">
          <DaiCat alive :festival="occasion(overview.date||'')" :pose="mood.pose" :reaction="reaction" />
        </button>
        <b>{{ !mood.enabled ? catName+'陪你' : mood.dynamic ? '动态疲劳' : mood.rated ? '今日自评' : '今日预计负载' }}</b>
        <h2>{{ mood.label }}</h2>
        <div v-if="mood.enabled" class="score">
          <strong>{{ mood.score ?? '—' }}</strong> / 100
          <span v-if="mood.score != null"><i :style="{width: mood.score + '%'}"/></span>
        </div>
        <small v-if="mood.dynamic" class="baseline">{{mood.rated?'自评 '+mood.rating:'未自评'}} · 预计 {{mood.prediction ?? '—'}}</small>
        <small v-else-if="mood.rated && mood.prediction != null">预计负载 {{ mood.prediction }} / 100</small>
        <p>{{ mood.tip }}</p>
        <CatHouse v-if="profile" compact :uid="profile.id" :request="auth.authedRequest" :zone="zone||'Asia/Shanghai'" :pose="mood.pose"/>
        <div class="actions">
          <router-link v-if="mood.canRecord" :to="mood.rated ? '/fatigue?from=today&edit=1' : '/fatigue?from=today'">{{ mood.rated ? '修改感受' : '记录感受' }}</router-link>
          <router-link v-if="mood.enabled" to="/fatigue?tab=report&from=today">查看详情 ›</router-link>
          <router-link v-if="!mood.enabled || mood.pose === 4" to="/schedule">查看日程 ›</router-link>
        </div>
      </section>
      <DynamicSummary v-if="mood.dynamic" :state="mood.dynamic" compact/>
      <PlanningAssistant :request="auth.authedRequest" :tired="(mood.score??0)>=70" @updated="load"/>
      <router-link v-if="next" class="next" :to="next.to">
        <b>{{ next.active ? '进行中' : '下一项' }}</b>
        <span>{{ (Number.isFinite(next.start) ? clock.format(next.start)+'　' : '') + next.title }}</span>›
      </router-link>
      <button v-else class="next" @click="create"><b>暂无安排</b><span>新建日程</span>›</button>
      <DayCompanion ref="companion" v-if="profile && overview.date" :key="profile.id + '/' + overview.date"
        :user="profile.id" :zone="zone || 'Asia/Shanghai'" :date="overview.date" :hour="hour"
        :rows="rows" :mood="mood" :profile="survey?.profile"/>
      <span v-if="!mood.dynamic && overview?.fatigue?.recoveryCount" class="recovery-badge">恢复 {{ overview.fatigue.recoveryCount }} 次 · 估算缓解 {{ overview.fatigue.reliefScore }} 分</span>
      <button v-if="partialError" class="ghost-button" @click="load">部分数据加载失败，点击重试</button>
      <div class="heading">
        <h2>今日安排</h2>
        <span v-if="rows.length">{{ rows.filter(row => row.done).length }} / {{ rows.length }}</span>
        <button class="new" @click="create">＋ 新建</button>
      </div>
      <div v-if="rows.length" class="timeline">
        <router-link v-for="row in rows" :key="row.to" :to="row.to" :class="{team:row.team,finished:row.done}">
          <time>{{ Number.isFinite(row.start) ? clock.format(row.start) : '全天' }}</time>
          <div><strong>{{ row.title }}</strong><small :class="{late:row.late}">{{ row.source }} · {{ row.status }}</small></div>›
        </router-link>
      </div>
      <p v-else class="empty">今天还没有安排，给自己留点自由时间吧。</p>
      <details class="card ai-plan-card"><summary>今日 AI 文字建议</summary>
        <div class="card-title-row">
          <h2>今日 AI 计划</h2>
          <button
            v-if="profile?.aiRecordEnabled"
            class="ghost-button small"
            type="button"
            :disabled="aiPlanLoading"
            @click="loadAiPlan"
          >{{ aiPlanLoading ? '生成中…' : aiPlan ? '重新生成' : '生成计划' }}</button>
        </div>
        <p v-if="!profile?.aiRecordEnabled" class="card-detail">
          AI 数据记录已关闭，AI 计划不可用；可在「我的」中开启。
        </p>
        <p v-else-if="aiPlanError" class="form-error">{{ aiPlanError }}</p>
        <p v-else-if="aiPlan" class="ai-plan-text">{{ aiPlan }}</p>
        <p v-else-if="!aiPlanLoading" class="card-detail">根据今天的日程与疲劳负载生成安排建议。</p>
      </details>

      <section v-if="upcomingGroups.length" class="card">
        <h2>未来七天</h2>
        <div v-for="group in upcomingGroups" :key="group.key" class="upcoming-day">
          <h3 class="upcoming-date">{{ group.key }}</h3>
          <ul class="item-list">
            <li v-for="item in group.items" :key="`${item.sourceType}-${item.id}-${(item as any).occurrenceDate || ''}`" class="item-row">
              <span class="item-time">{{ timeOf(item) }}</span>
              <span class="item-main">
                <span class="item-title">{{ item.title }}</span>
                <span class="item-meta">
                  {{ item.sourceType === 'schedule' ? (item as any).groupName || '个人日程' : `团队 · ${(item as any).teamName}` }}
                </span>
              </span>
            </li>
          </ul>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
button.next,.new {border:0;text-align:left;color:var(--text)}
.new {margin-left:auto;background:none;color:var(--brand-strong);font-weight:600;font-size:15px;min-height:44px}

.today {max-width:720px;margin:auto;gap:12px;min-height:100%;background:linear-gradient(var(--mist),transparent 340px)}
.today a {text-decoration:none;color:inherit}
.hello,.next span,.timeline div {min-width:0}
.hello h1,.next span {white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.bell {position:relative;background:var(--card);width:44px;height:44px;border-radius:50%;display:grid;place-items:center;flex:none}
.bell .tab-badge {top:0;right:-2px}
.mood,.next,.timeline {border-radius:22px;box-shadow:0 5px 18px #19453609}
.mood {position:relative;isolation:isolate;overflow:hidden;background:linear-gradient(110deg,#effcf3,#c2ebdf);color:#183f39;padding:18px 14px 10px 18px;font-size:14px;--accent:#167566}
.warm {background:linear-gradient(105deg,#fffaf1,#ffdec4);color:#493a32;--accent:#a05622}
.mood:before,.mood:after {content:"";position:absolute;inset:0;z-index:-2;background:radial-gradient(circle at 86% 20%,#ffcb79 0 15px,#fff4c643 16px 23px,transparent 24px)}
.mood:after {background:linear-gradient(155deg,transparent 52%,#73af9f66),#85bfa92f;clip-path:polygon(0 89%,25% 75%,43% 80%,66% 57%,72% 60%,89% 37%,94% 40%,100% 32%,100% 100%,0 100%)}
.mood.morning:before {background:radial-gradient(circle at 94% 39%,#ffc272 0 18px,#fff2c677 19px 28px,transparent 29px)}
.mood.afternoon:before {background:radial-gradient(circle at 91% 14%,#ffbd58 0 14px,#fff8ba77 15px 21px,transparent 22px)}
.today .mood.night {background:linear-gradient(115deg,#172d45,#32566d);color:#f2fbff;--accent:#a5f1e6}
.today .night:before {inset:14px 6% auto auto;width:25px;height:25px;border-radius:50%;background:none;box-shadow:-7px 4px #ffeeb8}
.night:after {background:#69999550}
.night .cat:before {content:"";position:absolute;top:9%;left:15%;width:3px;height:3px;border-radius:50%;background:#ffedb2;box-shadow:27px -10px #fff,58px -3px #fff5be,92px -13px #fff,115px 54px #fff,4px 94px #fff}
.night .cat svg {position:relative}
.night .actions a:not(:first-child) {color:white}
.cat {position:absolute;right:0;width:49%;top:47%;height:90%;transform:translateY(-50%);padding:0;border:0;background:none;cursor:pointer;touch-action:manipulation;border-radius:40%}
.cat svg {display:block;width:100%;height:100%;pointer-events:none}
.actions {position:relative;width:fit-content;max-width:100%}
.mood p {pointer-events:none}
.baseline{display:block;max-width:51%;font-size:12px;margin-top:4px}
.mood b,.score,.mood :deep(.house-link),.mood :deep(.house-link span) {color:var(--accent)}
.mood h2 {margin:5px 0 1px;font-size:27px;letter-spacing:1px}
.score {display:flex;align-items:baseline;gap:4px;font-size:12px}
.score strong {font-size:21px}
.score span {align-self:center;width:18%;height:6px;border-radius:10px;background:#76644320}
.score i {display:block;height:100%;border-radius:inherit;background:var(--accent)}
.mood p {width:51%;margin:7px 0;font-size:13px;line-height:1.55;min-height:40px;text-wrap:balance}
.actions,.next,.heading,.timeline a {display:flex;align-items:center;gap:10px}
.actions {gap:4px;flex-wrap:wrap}
.actions a,.heading a {display:inline-flex;align-items:center;justify-content:center;min-height:44px;padding:0 8px;font-size:13px;font-weight:600;color:#125f56}
.actions a:first-child {background:#ffffffbd;border-radius:16px;padding:0 14px}
.today .next {border-radius:17px;padding:16px;background:var(--card);font-size:14px}
.next b,.heading a {color:var(--brand-strong)}
.next span {flex:1}
.heading h2 {margin:0;font-size:18px}
.heading a {margin-left:auto;font-size:15px;padding-right:0}
.heading span,.timeline small,.empty {font-size:13px;color:var(--text-secondary)}
.timeline {padding:5px 14px;background:var(--card)}
.timeline a {position:relative;font-size:15px;gap:18px}
.timeline time {font-size:13px;font-weight:600;width:41px;flex:none;font-variant-numeric:tabular-nums}
.timeline div {flex:1;padding:14px 0 14px 18px;border-left:2px solid var(--border);overflow-wrap:anywhere}
.timeline div:before {content:"";position:absolute;top:calc(50% - 6px);left:54px;width:9px;height:9px;border-radius:50%;background:var(--brand);border:2px solid var(--card)}
.team div:before {background:#e6a447}
.finished strong {text-decoration:line-through;color:var(--text-secondary)}
.timeline small {display:block;margin-top:4px;font-size:12px}
.timeline .late {color:var(--danger)}
.empty {margin:0 0 12px}
[data-theme=dark] .mood {background:linear-gradient(110deg,#23473e,#245953);color:#f2fffa;--accent:#9ff1d4}
[data-theme=dark] .warm {background:linear-gradient(110deg,#533c36,#69513b);--accent:#ffcea4}
[data-theme=dark] .actions a:not(:first-child) {color:white}
@media(min-width:560px){.mood {padding:24px 30px}.mood p {min-height:24px}.cat {right:5%}}
</style>
