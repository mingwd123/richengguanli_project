<script setup lang="ts">
import DynamicSummary from '@web/components/DynamicSummary.vue'
import { computed, ref, watch } from 'vue'
import { Coffee, ChevronDown, Play, Plus, Pause, Square } from 'lucide-vue-next'
import { useAppStore } from '@web/stores/app'
import type { FatigueReport, Schedule } from '@web/types'
import EnergyLog from './EnergyLog.vue'
import DaiCat from '@web/components/DaiCat.vue'
import CatHouse from '@web/components/CatHouse.vue'
import { occasion } from '@web/utils/companion'
import { useFocus } from '../stores/focus'
import { useTodayPlan } from '../services/todayPlan'
import { draftTime } from '../utils/quickDay'
import { isoToZonedDatetimeLocal } from '../utils/timezone'

const props = defineProps<{ now:number; date:string; zone:string; busy:boolean; tracking:boolean }>()
const emit = defineEmits<{ survey:[]; open:[item:Schedule]; add:[title:string,start:string] }>()
const store = useAppStore()
const focus = useFocus()
const { phase, remainingSec, paused, target, running } = focus
const {daily,score,tired,pose:idlePose,skipped,ready,day,next}=useTodayPlan(computed(()=>props.date),computed(()=>props.now))
const pose=computed(()=>phase.value==='break'?4:phase.value==='work'?1:idlePose.value)
const text = defineModel<string>({required:true})
const start = computed(()=>isoToZonedDatetimeLocal(new Date(props.now+30*60000).toISOString(),props.zone))
const draft = computed(()=>draftTime(text.value,start.value,props.zone,props.date))
const expanded = ref(false)
const trend = ref<FatigueReport['trend']>([])
const message = ref('')
watch([expanded,()=>props.date,score],async ([show],_,cleanup)=>{
  if (!show || !props.tracking) return
  let active=true
  cleanup(()=>{ active=false })
  message.value='正在读取历史…'
  try {
    const data=await store.request<FatigueReport>('/fatigue/report?period=week')
    if (!active) return
    trend.value=data.trend.filter(t=>t.localDate<=props.date).slice(-7)
    message.value=trend.value.length?'':'暂无记录'
  } catch { if(active) message.value='暂时无法读取历史' }
})
const mean = computed(()=>{
  const rows=trend.value.filter(t=>t.surveyScore!=null && t.localDate<props.date)
  return rows.length>=3 ? Math.round(rows.reduce((n,i)=>n+Number(i.surveyScore),0)/rows.length) : null
})
const clock=computed(()=>[Math.floor(remainingSec.value/60),remainingSec.value%60].map(v=>String(v).padStart(2,'0')).join(':'))
function add(){
  if (!props.busy && !draft.value.error && draft.value.title) emit('add',draft.value.title,draft.value.start)
}
</script>

<template>
  <section class="day" aria-label="今日概览">
    <div class="summary">
      <div>
        <strong>{{ running ? phase==='break'?'放松一下':'专注时间' : !ready?'今日概览':tired?'给自己留点空档': day.pending?'今天的节奏':'享受一点空闲' }}</strong>
        <button v-if="tracking" class="score" @click="emit('survey')">今日自评 {{ score ?? '去填写' }}　·　预计负荷 {{ daily?.predictedScore ?? '—' }} ›</button>
        <DynamicSummary v-if="tracking && daily?.dynamic" :state="daily.dynamic"/>
        <small v-else-if="tracking && daily?.recoveryCount">今日恢复 {{ daily.recoveryCount }} 次 · 估算缓解 {{ daily.reliefScore }} 分</small>
        <small v-if="ready">已完成 {{ daily?.completedCount ?? '—' }} 项 · 待办 {{ day.pending }} 项<span v-if="day.minutes"> · 约 {{ day.minutes }} 分钟</span></small>
        <button v-if="tracking" class="history" :aria-expanded="expanded" @click="expanded=!expanded">负荷与趋势 <ChevronDown :size="13"/></button>
      </div>
      <div class="cat">
        <DaiCat alive :pose="pose" :festival="occasion(date)" :studying="phase==='work'"/>
        <CatHouse v-if="store.profile" compact :uid="store.profile.id" :request="store.request" :zone="zone" :pose="pose"/>
      </div>
    </div>
    <div v-if="expanded && tracking" class="trend">
      <small>计划负荷 {{ daily?.plannedLoad ?? '—' }} / 个人参考值 {{ daily?.capacity75 ?? '—' }} 点</small>
      <small>自评来自你的感受，预计负荷根据日程估算。两者均以 100 分为满分。</small>
      <small v-if="message">{{ message }}</small>
      <template v-else>
        <div class="bars">
          <div v-for="t in trend" :key="t.localDate" :title="'自评 '+(t.surveyScore ?? '未填')+' · 预计 '+t.predictedScore">
            <b>{{ t.surveyScore ?? '—' }}</b>
            <div><i :style="{height:(t.surveyScore ?? 0)+'%'}"/><i :style="{height:t.predictedScore+'%'}"/></div>
            {{ t.localDate.slice(5).replace('-','/') }}
          </div>
        </div>
        <small>绿色为自评，橙色为预计负荷。— 表示未填写。</small>
        <small>{{ mean==null?'积累至少 3 天自评后可比较近期均值。':'此前记录的平均自评为 '+mean+' 分。' }}</small>
      </template>
      <EnergyLog v-if="store.profile" :owner="store.profile.id" :zone="zone" :date="date" :initial="score"/>
    </div>
    <div class="action">
      <template v-if="running">
        <strong>{{ paused?'已暂停':phase==='break'?'休息':target?.title || '自由专注' }} · {{ clock }}</strong>
        <div class="row">
          <button class="primary" @click="focus.toggle"><Play v-if="paused" :size="13"/><Pause v-else :size="13"/>{{ paused?'继续':'暂停' }}</button>
          <button @click="focus.stop"><Square :size="13"/>结束</button>
        </div>
      </template>
      <small v-else-if="!ready">今日数据尚未就绪，请刷新后查看。</small>
      <template v-else>
        <button v-if="day.recovery" class="task" @click="emit('open',day.recovery)">
          <span>恢复安排 · {{ day.recovery.fatigueLabel }} ›</span><strong>{{ day.recovery.title }}</strong>
        </button>
        <small v-if="day.conflict" class="warn">今天有时间重叠的任务，请核对开始和结束时间。</small>
        <small v-if="day.unknown && day.minutes">估时不含 {{ day.unknown }} 项未明确剩余时长的安排</small>
        <button v-if="next" class="task" @click="emit('open',next)">
          <span>{{ day.reason }} · {{ isoToZonedDatetimeLocal(next.deadlineTime || next.startTime,zone).slice(11) }}</span>
          <strong>{{ next.title }} ›</strong>
        </button>
        <small v-else-if="skipped.length">已暂时跳过，日程时间保持不变。</small>
        <small v-else-if="!day.recovery">{{ tired?'先休息一会儿，再安排下一件事。':'今天没有待办，可以记下一件想做的事。' }}</small>
        <div class="row">
          <button :class="{primary:tired}" @click="focus.rest"><Coffee :size="14"/>休息 {{ focus.breakMinutes.value }} 分钟</button>
          <button v-if="next && !next.recoveryType" :class="{primary:!tired}" @click="focus.start({kind:'schedule',id:next.id,title:next.title})"><Play :size="13"/>开始专注</button>
          <button v-if="next" @click="skipped=[...skipped,next.id]">换一项</button>
          <button v-else-if="skipped.length" @click="skipped=[]">重新推荐</button>
        </div>
      </template>
    </div>
    <form @submit.prevent="add">
      <input v-model="text" aria-label="快速记日程" :disabled="busy" maxlength="200" placeholder="记一件事，如 明天 15:00 开会"/>
      <button class="primary" :disabled="busy || !draft.title || !!draft.error"><Plus :size="15"/>添加</button>
      <small v-if="text.trim()">{{ draft.error || (draft.start.replace('T',' ')+' · '+(store.taskGroups[0]?.name || '请先创建分组')+' · '+draft.title) }}</small>
    </form>
  </section>
</template>

<style scoped>
.day {margin:10px 0 14px;border:1px solid var(--border-soft);border-radius:15px;overflow:hidden;background:var(--surface);font-size:13px}
.summary {background:linear-gradient(110deg,var(--primary-soft),color-mix(in srgb,#fac27a 18%,var(--surface)));display:flex;align-items:center;justify-content:space-between;padding:12px 16px}
.summary>div,.trend,.action {display:grid;gap:6px;min-width:0}
.summary strong {font-size:17px;color:var(--text-strong)}
.summary .cat {width:clamp(94px,26%,130px);flex:none;justify-items:center;gap:0}
.cat>svg{width:100%}
.day small,.trend {font-size:11px;color:var(--muted-strong);line-height:1.55;overflow-wrap:anywhere}
.day button {min-height:30px;font-size:12px;padding:4px 10px;gap:4px}
.day .score,.day .history,.day .task {min-height:0;background:none;border:0;padding:0;justify-content:start;text-align:left;color:var(--primary-strong)}
.day .history {font-size:11px}
.day .history[aria-expanded=true] svg {transform:rotate(180deg)}
.action,.trend {padding:11px 16px}
.action strong {overflow-wrap:anywhere;font-size:15px;color:var(--text-strong)}
.day .task {display:grid;gap:3px;white-space:normal;grid-template-columns:minmax(0,1fr)}
.day .warn {color:var(--danger)}
.row,form {display:flex;flex-wrap:wrap;align-items:center;gap:7px}
.row .primary {order:-1}
form {padding:10px 14px;border-top:1px solid var(--border-soft)}
form input {flex:1;min-width:110px;min-height:32px;font-size:12px}
form small {width:100%}
.bars {display:flex;justify-content:space-around;text-align:center;font-size:10px}
.bars>div>div {height:44px;display:flex;align-items:end;justify-content:center;gap:3px}
.bars i {width:7px;background:var(--primary);border-radius:3px;max-height:100%}
.bars i+i {background:#d59252}
</style>
