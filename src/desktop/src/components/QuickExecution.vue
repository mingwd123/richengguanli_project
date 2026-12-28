<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { useFocus, type FocusTarget } from '../stores/focus'
const props=defineProps<{owner:number; task:FocusTarget; pending:boolean}>()
const focus=useFocus()
const {running,paused,phase,remainingSec}=focus
const same=(t?:FocusTarget|null)=>t?.kind===props.task.kind && t.id===props.task.id
const records=computed(()=>focus.records.value.filter(r=>same(r.target)))
const key=['dayliane.execution',props.owner,props.task.kind,props.task.id].join('.')
const draft=ref('')
const error=ref(false)
const data=ref<{notes:string;steps:{label:string;done:boolean}[]}>({notes:'',steps:[]})
try {
  const raw=localStorage.getItem(key)
  if(raw) data.value=JSON.parse(raw)
} catch {error.value=true}
watch(data,()=>{
  try {localStorage.setItem(key,JSON.stringify(data.value));error.value=false}
  catch {error.value=true}
},{deep:true,flush:'sync'})
function add(){
  if (!draft.value.trim()) return
  data.value.steps.push({label:draft.value.trim(),done:false})
  draft.value=''
}
</script>
<template>
  <section class="execution">
    <header><strong>执行清单 · {{ data.steps.filter(s=>s.done).length }}/{{ data.steps.length }}</strong>
      <small>{{ error?'本机存储失败，请保留副本':'仅保存在本机当前账号' }}</small></header>
    <label v-for="(step,i) in data.steps" :key="i">
      <input v-model="step.done" type="checkbox"/><span :class="{done:step.done}">{{ step.label }}</span>
      <button :aria-label="'移除 '+step.label" @click="data.steps.splice(i,1)">×</button>
    </label>
    <form @submit.prevent="add"><input v-model="draft" placeholder="下一步做什么？" maxlength="200"/><button :disabled="!draft.trim()">添加</button></form>
    <textarea v-model="data.notes" aria-label="工作笔记" maxlength="8000" rows="2" placeholder="工作笔记、暂停原因或下次继续的地方"/>
    <div v-if="pending && !running"><button class="primary" @click="focus.start(task)">开始专注 · {{ focus.workMinutes.value }} 分钟</button></div>
    <div v-else-if="running && same(focus.target.value)">
      {{ phase==='work'?'专注':'休息' }} {{ Math.floor(remainingSec/60) }}:{{ String(remainingSec%60).padStart(2,'0') }}
      <button @click="focus.toggle">{{ paused?'继续':'暂停' }}</button><button @click="focus.stop">结束</button>
    </div>
    <details v-if="records.length"><summary>{{ records.length }} 次专注 · 累计 {{ records.reduce((a,r)=>a+r.actualMinutes,0) }} 分钟</summary>
      <p v-for="r in records" :key="r.startedAt">{{ new Date(r.startedAt).toLocaleString() }} · {{ r.actualMinutes }} 分钟</p>
    </details>
  </section>
</template>
<style scoped>
.execution {display:grid;gap:9px;padding:14px;border:1px solid var(--border-soft);background:var(--surface-soft);border-radius:12px;font-size:13px}
header,form,label,.execution>div {display:flex;align-items:center;flex-wrap:wrap;gap:6px}
header {justify-content:space-between}
small {color:var(--muted)}
label input {width:16px;min-height:16px;accent-color:var(--primary)}
form input,label span {min-width:0;flex:1;overflow-wrap:anywhere}
.execution button {min-height:30px;padding:4px 10px;font-size:12px}
textarea,input {font-size:13px}
.done {text-decoration:line-through;color:var(--muted)}
summary {cursor:pointer}
</style>