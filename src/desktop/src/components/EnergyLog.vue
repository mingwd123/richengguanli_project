<script setup lang="ts">
import { computed,ref } from 'vue'
import { isoToZonedDatetimeLocal } from '../utils/timezone'
const props=defineProps<{owner:number;date:string;zone:string;initial:number|null}>()
type Moment={at:string;kind:string;score:number}
const key='dayliane.energy.'+props.owner
const list=ref<Moment[]>([])
const failed=ref(false)
try { list.value=JSON.parse(localStorage.getItem(key)||'[]') } catch { failed.value=true }
const kinds=['脑力','体力','社交','情绪','午休后','散步后','睡眠后','放松后']
const kind=ref(kinds[0])
const value=ref(props.initial ?? 50)
const today=computed(()=>list.value.filter(m=>m.at.startsWith(props.date)))
const points=computed(()=>today.value.map(m=>{
  const minutes=Number(m.at.slice(11,13))*60+Number(m.at.slice(14,16))
  return {x:minutes/6,y:100-m.score,...m}
}))
const recovery=computed(()=>{
  if (!kinds.slice(4).includes(kind.value)) return ''
  const deltas:number[]=[]
  list.value.forEach((m,i)=>{
    const prev=list.value[i-1]
    if (prev && m.kind===kind.value && m.at.slice(0,10)===prev.at.slice(0,10)) deltas.push(prev.score-m.score)
  })
  if (deltas.length<3) return '同日休息前后记录满 3 组后，可查看平均变化。'
  const avg=Math.round(deltas.reduce((a,b)=>a+b,0)/deltas.length)
  return '最近 '+deltas.length+' 组'+kind.value+'自评相比上一条平均'+(avg>0?'下降':avg<0?'上升':'持平')+(avg?Math.abs(avg)+' 分':'')+'，仅供参考。'
})
function save(){
  const at=isoToZonedDatetimeLocal(new Date().toISOString(),props.zone)
  const next=[...list.value.filter(m=>m.at!==at),{at,score:value.value,kind:kind.value}].slice(-300)
  try {localStorage.setItem(key,JSON.stringify(next));list.value=next;failed.value=false}
  catch {failed.value=true}
}
</script>
<template>
  <details>
    <summary>日内疲劳记录 · {{ today.length }} 次</summary>
    <small>仅保存在本机，独立于每日自评。同一分钟可修正记录。</small>
    <svg v-if="points.length" viewBox="-5 -6 250 120" role="img" aria-label="今日疲劳变化，纵向从零到一百分">
      <path d="M0 0H240M0 50H240M0 100H240" stroke="var(--border)"/>
      <polyline :points="points.map(p=>p.x+','+p.y).join(' ')" fill="none" stroke="var(--primary)" stroke-width="2"/>
      <circle v-for="p in points" :key="p.at" :cx="p.x" :cy="p.y" r="3" fill="var(--primary)"><title>{{ p.at }} {{ p.kind }} {{ p.score }}</title></circle>
      <text v-for="h in [0,6,12,18,24]" :key="h" :x="h*10" y="111" text-anchor="middle" font-size="8" fill="currentColor">{{ h }}</text>
    </svg>
    <small v-if="today.length">{{ today.slice(-3).map(m=>m.at.slice(11)+' '+m.kind+' '+m.score+'分').join(' · ') }}</small>
    <div>
      <select v-model="kind" aria-label="疲劳来源或恢复活动"><option v-for="k in kinds" :key="k">{{ k }}</option></select>
      <input v-model.number="value" type="range" min="0" max="100" aria-label="此刻疲劳分数"/>
      <b>{{ value }} 分</b><button @click="save">记录</button>
    </div>
    <small v-if="failed">本机存储不可用</small><small v-else>{{ recovery }}</small>
  </details>
</template>
<style scoped>
details {border-top:1px solid var(--border-soft);padding-top:8px}
summary {cursor:pointer;font-weight:700;color:var(--primary-strong)}
svg {display:block;width:100%;max-height:130px}
div {display:flex;align-items:center;gap:6px;flex-wrap:wrap}
small {display:block;margin:5px 0}
input {flex:1;min-width:60px;accent-color:var(--primary)}
select,button {width:auto;font-size:12px;padding:4px 8px;min-height:28px}
</style>