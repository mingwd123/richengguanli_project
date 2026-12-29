<script setup lang="ts">
import DynamicSummary from './DynamicSummary.vue'
import { computed, ref, watch } from 'vue'
import { Coffee, Plus, Trash2 } from 'lucide-vue-next'
import { dateKeyInTimezone } from '../utils/helpers'
import type { FatigueReport } from '../types'

type Entry = {id:number;localDate:string;type:string;minutes:number;source:'schedule'|'manual';occurredAt:number|null;feedback?:string}
type Dictionary = {types:{code:string;label:string;points:number}[];decay:number;limit:number}
const props = defineProps<{ report:FatigueReport; request:<T>(path:string,options?:RequestInit)=>Promise<T> }>()
const emit=defineEmits<{updated:[]}>()
const today=computed(()=>dateKeyInTimezone(Date.now(),props.report.timezone))
const yesterday=computed(()=>new Date(Date.parse(today.value+'T00:00:00Z')-86400000).toISOString().slice(0,10))
const range=computed(()=>props.report.trend.filter(t=>t.localDate<=today.value))
const count=computed(()=>range.value.reduce((sum,t)=>sum+(t.recoveryCount||0),0))
const minutes=computed(()=>range.value.reduce((sum,t)=>sum+(t.recoveryMinutes||0),0))
const relief=computed(()=>range.value.find(t=>t.localDate===today.value)?.reliefScore ?? 0)
const compare=computed(()=>{
  const rated=range.value.filter(t=>t.surveyScore!=null)
  if(rated.length<3) return '记录至少 3 天自评后，可对比计划与实际感受。'
  const delta=Math.round(rated.reduce((sum,t)=>sum+t.surveyScore!-t.predictedScore,0)/rated.length)
  return '有自评的 '+rated.length+' 天里，实际感受平均'+(delta===0?'与预计负荷持平。':'比预计负荷'+(delta>0?'高 ':'低 ')+Math.abs(delta)+' 分。')
})
const insights=computed(()=>{
  const bins = props.report.summary.completionHours || []
  const total = bins.reduce((a,b)=>a+b,0)
  const peak = Math.max(...bins)
  const busiest=bins.map((n,i)=>n===peak?['0–6 时','6–12 时','12–18 时','18–24 时'][i]:'').filter(Boolean)
  const rows = range.value.filter(t=>t.surveyScore!=null)
  const withBreak = rows.filter(t=>t.recoveryCount)
  const withoutBreak = rows.filter(t=>!t.recoveryCount)
  const avg=(items:typeof rows)=>Math.round(items.reduce((s,t)=>s+t.surveyScore!,0)/items.length)
  const notes:string[]=[]
  if (total>=5 && busiest.length===1) notes.push('你在 '+busiest[0]+' 完成了 '+peak+' / '+total+' 项日程，是本期完成最集中的时段。')
  if (withBreak.length>=3 && withoutBreak.length>=3) notes.push('有恢复记录的 '+withBreak.length+' 天平均自评 '+avg(withBreak)+' 分，其他 '+withoutBreak.length+' 天为 '+avg(withoutBreak)+' 分。两组工作量可能不同，仅供对照。')
  const recent=range.value.slice(-3)
  if (recent.length===3 && recent.every(t=>t.predictedScore>=70)) notes.push('最近 3 天预计负荷都偏高，建议为下一项任务留出休息时间。')
  return notes
})
const open=ref(false)
const dictionary=ref<Dictionary>()
const entries=ref<Entry[]>([])
const busy=ref(false)
const error=ref('')
const type=ref('')
const date=ref(today.value)
const duration=ref(20)
const confirmId=ref<number>()
const time=ref('')
let requestKey=''
watch([date,type,duration,time],()=>{requestKey=''})
const clock=computed(()=>new Intl.DateTimeFormat('zh-CN',{hour:'2-digit',minute:'2-digit',hourCycle:'h23',timeZone:props.report.timezone}))
async function feedback(entry:Entry,event:Event){
  if(busy.value)return
  const control=event.target as HTMLSelectElement
  busy.value=true
  error.value=''
  try{
    await props.request('/fatigue/recovery/'+entry.source+'/'+entry.id+'/feedback',{method:'PUT',body:JSON.stringify({feedback:control.value})})
    entry.feedback=control.value
    emit('updated')
  }catch(e:any){
    control.value=entry.feedback||''
    error.value=e.message||'反馈保存失败'
  }finally{busy.value=false}
}
async function load(){
  busy.value=true
  error.value=''
  try {
    const [options,logs]=await Promise.all([
      props.request<Dictionary>('/fatigue/recovery/types'),
      props.request<Entry[]>('/fatigue/recovery?dateFrom='+yesterday.value+'&dateTo='+today.value)
    ])
    dictionary.value=options
    type.value ||= options.types[0].code
    entries.value=logs.reverse()
  } catch { error.value='暂时无法加载恢复记录，请检查连接或服务端版本。' }
  finally {busy.value=false}
}
watch(open,value=>{if(value) void load()})
async function change(id?:number) {
  if(busy.value) return
  busy.value=true
  error.value=''
  try {
    if(id) await props.request('/fatigue/recovery/'+id,{method:'DELETE'})
    else {
      requestKey ||= Array.from(crypto.getRandomValues(new Uint32Array(4))).join('-')
      await props.request('/fatigue/recovery',{method:'POST',body:JSON.stringify({
        localDate:date.value,type:type.value,minutes:duration.value,time:time.value,requestKey
      })})
      requestKey=''
      time.value=''
    }
    confirmId.value=undefined
    await load()
    emit('updated')
  } catch(e:any){ error.value=e.message||'操作失败，请重试' }
  finally {busy.value=false}
}
</script>
<template>
  <section class="recovery-panel">
    <header>
      <div><Coffee :size="18"/>恢复记录</div>
      <button type="button" :aria-expanded="open" @click="open=!open">{{ open?'收起':'补记与详情' }}</button>
    </header>
    <div class="metrics">
      <div>本期恢复<strong>{{ count }} 次</strong></div>
      <div>已记录时长<strong>{{ minutes }} 分钟</strong></div>
      <div v-if="report.dynamic">今日估算恢复<strong>{{ report.dynamic.dailyRelief }} 分</strong></div>
      <div v-else>今日估算缓解<strong>{{ relief }} 分</strong></div>
    </div>
    <DynamicSummary v-if="report.dynamic" :state="report.dynamic"/>
    <p>{{ compare }}</p>
    <p v-for="note in insights" :key="note">{{ note }}</p>
    <details v-if="count">
      <summary>查看本期每日恢复</summary>
      <div v-for="d in range.filter(t=>t.recoveryCount)" :key="d.localDate" class="daily">
        <span>{{ d.localDate.slice(5) }}</span>
        <meter :value="d.recoveryLoad" :max="Math.max(...range.map(t=>t.recoveryLoad || 0))" :aria-label="d.localDate+' 恢复量'"/>
        <span>{{ d.recoveryCount }} 次 · {{ d.recoveryMinutes }} 分钟</span>
      </div>
    </details>
    <p>恢复只影响动态疲劳，全天预计负荷和自评记录保持不变。</p>
    <div v-if="open" class="log">
      <p v-if="error" role="alert">{{ error }} <button @click="load" :disabled="busy">刷新</button></p>
      <template v-if="dictionary">
        <form @submit.prevent="change()">
          <label>日期<select v-model="date"><option :value="today">今天</option><option :value="yesterday">昨天</option></select></label>
          <label>活动<select v-model="type"><option v-for="t in dictionary.types" :key="t.code" :value="t.code">{{ t.label }}</option></select></label>
          <label>时长（分钟）<input v-model.number="duration" required type="number" min="1" max="1440" /></label>
          <label>结束时间（可选）<input v-model="time" type="time" /></label>
          <button class="primary" :disabled="busy"><Plus :size="15"/>补记</button>
        </form>
        <p>按账号时区填写实际结束时间。留空仅用于统计，不抵扣动态疲劳。已完成的恢复日程会自动计入，无需重复补记。</p>
        <p>按类型和时长估算，每次按上次比例的 60% 计入，每日最多 25 分。小睡超过 60 分钟按睡眠计算，睡眠每天只计一次。未填时长的日程按 5 分钟估算。</p>
        <p>恢复感受可选。过去 30 天同类反馈满 3 次后，用于调整之后的恢复估算。</p>
        <p v-if="!entries.length">今天和昨天还没有恢复记录。</p>
        <div v-for="e in entries" :key="e.source+e.id" class="item">
          <span>{{ e.localDate.slice(5) }} {{e.occurredAt!=null?clock.format(e.occurredAt):'仅统计'}} · {{ dictionary.types.find(t=>t.code===e.type)?.label }} {{ e.minutes ? e.minutes+' 分钟':'' }}</span>
          <select aria-label="恢复感受" :disabled="busy" :value="e.feedback||''" @change="feedback(e,$event)">
            <option value="">未反馈</option><option value="better">精神好多了</option>
            <option value="some">有所缓解</option><option value="same">没变化</option><option value="worse">更累了</option>
          </select>
          <small v-if="e.source==='schedule'">来自日程</small>
          <template v-else-if="confirmId===e.id">
            <button @click="confirmId=undefined">取消</button><button :disabled="busy" @click="change(e.id)">确认删除</button>
          </template>
          <button v-else aria-label="删除补记" :disabled="busy" @click="confirmId=e.id"><Trash2 :size="15"/></button>
        </div>
      </template>
      <p v-else-if="busy">正在加载…</p>
    </div>
  </section>
</template>
<style scoped>
.recovery-panel {display:grid;gap:9px;min-width:0;margin:12px 0;padding:var(--ui-gutter);background:linear-gradient(120deg,var(--ui-soft),var(--ui-paper));border:1px solid var(--ui-line);border-radius:var(--ui-corner);color:var(--ui-muted);font-size:12px}
header,header>div,.item,button {display:flex;align-items:center;gap:6px}
header, .item {justify-content:space-between;flex-wrap:wrap}
header>div {font-size:15px;font-weight:700;color:var(--ui-accent)}
.metrics,form {display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px}
summary {cursor:pointer;color:var(--ui-accent)}
.daily {display:flex;align-items:center;gap:10px;padding-top:6px}
.daily meter {flex:1;min-width:0;accent-color:var(--ui-accent)}
.metrics>div {display:grid;gap:5px;font-size:11px}
.metrics strong {color:var(--ui-accent);font-size:clamp(14px,3vw,20px)}
p {font-size:12px;margin:0;line-height:1.55}
.log {display:grid;gap:10px;padding-top:12px;border-top:1px solid var(--ui-line)}
form {grid-template-columns:repeat(auto-fit,minmax(112px,1fr));align-items:end}
label {display:grid;gap:4px;min-width:0}
select,input,button {border:1px solid var(--ui-line);background:var(--ui-paper);color:inherit;padding:6px 9px;border-radius:9px;min-width:0;font-size:13px}
button {color:var(--ui-accent);justify-content:center;min-height:34px;cursor:pointer}
button.primary {background:var(--ui-accent);color:var(--ui-paper);min-height:var(--ui-control)}
[role=alert] {color:var(--danger)}
</style>
