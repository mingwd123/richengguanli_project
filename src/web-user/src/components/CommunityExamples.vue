<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { ArrowUpRight, BookOpen, BriefcaseBusiness, Coffee, House, Clock, Sparkles } from 'lucide-vue-next'
import { useCommunityClient } from '../stores/communityClient'
import type { PlanItem } from '../stores/community'
import CommunityPlan from './CommunityPlan.vue'

interface Example {id:number;title:string;content:string;category:string;items:PlanItem[]}
const props=defineProps<{keyword:string;category:string}>()
const app=useCommunityClient()
const examples=ref<Example[]>([])
const expanded=ref(false)
const selected=ref<number>()
const error=ref('')
const icons:Record<string,typeof BookOpen>={'学习备考':BookOpen,'工作效率':BriefcaseBusiness,'生活日常':House,'疲劳与休息':Coffee,'时间管理':Clock}
const matches=computed(()=>examples.value.filter(item=>
  (!props.category||props.category===item.category) &&
  [item.title,item.content,item.category,...item.items.map(row=>row.title)].some(text=>text.toLowerCase().includes(props.keyword.toLowerCase()))))
watch([()=>props.keyword,()=>props.category],()=>{selected.value=undefined; expanded.value=false})
const shown=computed(()=>{
  if(expanded.value) return matches.value
  const first=new Map<string,Example>()
  for(const item of matches.value) if(!first.has(item.category))first.set(item.category,item)
  return [...new Set([...first.values(),...matches.value])].slice(0,4)
})
const current=computed(()=>shown.value.find(t=>t.id===selected.value))
async function load(){
  error.value=''
  try {examples.value=await app.request<Example[]>('/community/examples')}
  catch(e){error.value=e instanceof Error?e.message:'示例计划读取失败'}
}
onMounted(load)
</script>
<template>
  <section v-if="error||examples.length" class="community-card examples">
    <div class="row">
      <h2>示例计划</h2>
      <small class="hint">{{matches.length}} 份</small>
      <button v-if="matches.length>4 && !current" class="publish plain-button" @click="expanded=!expanded">{{expanded?'收起':'查看全部'}}</button>
      <button v-if="current" class="publish plain-button" @click="selected=undefined">返回示例库</button>
    </div>
    <div v-if="error" role="alert">{{error}} <button @click="load">重试</button></div>
    <template v-else-if="current">
      <h2>{{current.title}}</h2>
      <p class="hint">{{current.content}}</p>
      <CommunityPlan :key="current.id" :post="current"/>
    </template>
    <div v-else-if="shown.length" class="catalog">
      <button type="button" v-for="item in shown" :key="item.id" @click="selected=item.id">
        <span><component :is="icons[item.category]||Sparkles" :size="17"/>{{item.category}}<ArrowUpRight class="publish" :size="17"/></span>
        <strong>{{item.title}}</strong>
        <small>{{Math.max(...item.items.map(row=>row.day))}} 天 · {{item.items.length}} 项 · 共 {{item.items.reduce((n,row)=>n+row.minutes,0)}} 分钟</small>
      </button>
    </div>
    <p v-else class="hint">没有符合条件的示例，试试更换分类或关键词。</p>
    <small v-if="!current && shown.length" class="hint">选择计划可修改时间和强度，确认后才会写入日程。</small>
  </section>
</template>
<style scoped>
.catalog {display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}
.community .examples .catalog button {display:grid;text-align:left;align-content:space-between;justify-content:stretch;gap:12px;padding:16px;border-radius:14px;background:var(--surface-muted);white-space:normal}
.community .examples .catalog button:hover {border-color:var(--primary);background:var(--primary-soft)}
.catalog span {display:flex;align-items:center;gap:6px;color:var(--primary);font-size:13px}
.catalog small {color:var(--muted-strong);font-weight:400}
.catalog strong {font-size:16px;line-height:1.5}
@container (max-width:520px){
  .catalog{gap:8px}
  .community .examples .catalog button {padding:10px;gap:8px}
  .catalog strong {font-size:14px}
  .catalog small {font-size:11px}
}
</style>
