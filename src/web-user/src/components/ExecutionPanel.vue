<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { combineRounds, execution, fits, legacyExecution, merged, type Kind, type Request, type Sheet } from '../utils/execution'
import DaiCat from './DaiCat.vue'
import { catProfile, connectCat } from '../utils/companion'

const props=defineProps<{owner:number; kind:Kind; targetId:number; request:Request}>()
const target={kind:props.kind,id:props.targetId}
const entry=execution(props.owner,target,props.request)
const {data,status}=entry
const draft=ref('')
const done=computed(()=>data.sheet.steps.filter(s=>s.done).length)
const total=computed(()=>data.sheet.steps.length)
const rounds=computed(()=>combineRounds(data.queue,data.rounds))
const reaction=ref<'write'|'celebrate'|'wave'>()
const message=ref('')
const legacy=legacyExecution(props.owner,target)
const missing=computed(()=>legacy?.rounds.filter(r=>!rounds.value.some(v=>v.startedAt===r.startedAt))||[])
const importSheet=computed(()=>legacy && merged(legacy.sheet,data.sheet))
const showImport=computed(()=>!data.imported && legacy && (legacy.sheet.notes||legacy.sheet.steps.length||missing.value.length))
const canMerge=computed(()=>data.remote && fits(merged(data.sheet,data.remote,data.base)))
let feedback:number, poll:number
function cheer(text:string,action:typeof reaction.value){
  clearTimeout(feedback)
  reaction.value=action
  message.value=text
  feedback=window.setTimeout(()=>{reaction.value=undefined;message.value=''},3200)
}
function add(){
  const label=draft.value.trim()
  if(!label||total.value>=100)return
  entry.edit({...data.sheet,steps:[...data.sheet.steps,{label,done:false}]})
  draft.value=''
  cheer('记下啦，一步一步来。','write')
}
function toggle(i:number){
  entry.edit({...data.sheet,steps:data.sheet.steps.map((s,n)=>n===i?{...s,done:!s.done}:s)})
  if(data.sheet.steps[i].done)cheer(done.value===total.value?'清单全部打勾啦！':'又完成了一步！',done.value===total.value?'celebrate':'wave')
}
function preview(s:Sheet){
  return [...s.steps.map(v=>(v.done?'✓ ':'○ ')+v.label),s.notes].filter(Boolean).join('\n')||'空白'
}
function migrate(){
  const sheet=importSheet.value
  if(!sheet || !fits(sheet) || data.remote)return
  data.imported=true
  entry.edit(sheet)
  if(missing.value.length)entry.enqueue(missing.value)
}
function refresh(){if(!document.hidden && !status.busy)void entry.sync()}
watch(()=>rounds.value.length,(n,old)=>{
  if(n>old && rounds.value[0]?.startedAt+rounds.value[0]?.minutes*60000>Date.now()-30000)
    cheer('这一轮完成啦，歇一会儿吧。','celebrate')
})
onMounted(()=>{
  void connectCat(props.owner,props.request).catch(()=>{})
  refresh()
  poll=window.setInterval(refresh,20000)
  document.addEventListener('visibilitychange',refresh)
})
onUnmounted(()=>{
  clearTimeout(feedback)
  clearInterval(poll)
  document.removeEventListener('visibilitychange',refresh)
})
</script>
<template>
  <section class="exec-panel">
    <div v-if="status.removed">任务已删除或不可访问</div>
    <template v-else>
      <div class="exec-head">
        <DaiCat class="mini" :pose="0" :reaction="reaction" :studying="!!draft"/>
        <div class="grow">
          <strong>执行清单 · {{done}}/{{total}}</strong>
          <small aria-live="polite">{{message || (catProfile.name+'陪你完成下一步')}}</small>
        </div>
        <button type="button" class="sync" :disabled="status.busy" @click="entry.sync">
          {{status.busy?'同步中':status.error?status.error+' · 重试':data.remote?'待处理':data.dirty||data.queue.length?'待同步':'已同步'}}
        </button>
      </div>
      <progress v-if="total" :value="done" :max="total" aria-label="清单进度"/>
      <small v-if="status.storageError" class="warn">本机存储失败，请保留副本并确认同步成功。</small>
      <div v-if="data.remote" class="conflict">
        <strong>另一台设备也修改了内容</strong>
        <details open><summary>本机版本</summary><pre>{{preview(data.sheet)}}</pre></details>
        <details open><summary>服务器版本</summary><pre>{{preview(data.remote)}}</pre></details>
        <small>合并会保留两边的修改。选用单份时，另一份暂存于本机。</small>
        <div class="row">
          <button type="button" @click="entry.resolve('local')">用本机</button>
          <button type="button" @click="entry.resolve('remote')">用服务器</button>
          <button type="button" :disabled="!canMerge" @click="entry.resolve('merge')">合并两份</button>
        </div>
        <small v-if="!canMerge">合并后超过 100 步或 8000 字，请先复制需要保留的内容。</small>
      </div>
      <details v-if="data.backup"><summary>上次冲突的本机备份</summary><pre>{{preview(data.backup)}}</pre></details>
      <details v-if="showImport && legacy && importSheet" class="conflict">
        <summary>预览旧版桌面记录 · 确认后导入</summary>
        <small>账号 #{{owner}} · {{kind==='schedule'?'个人日程':'团队任务'}} #{{targetId}} · 原始记录保留在本机</small>
        <pre>{{preview(legacy.sheet)}}</pre>
        <p v-for="r in missing" :key="r.startedAt">{{new Date(r.startedAt).toLocaleString()}} · {{r.minutes}} 分钟</p>
        <small v-if="!fits(importSheet)">合并超出上限，请手动复制笔记。</small>
        <button type="button" :disabled="!status.ready || !!data.remote || !fits(importSheet)" @click="migrate">确认归属并合并到当前任务</button>
      </details>
      <div v-for="(s,i) in data.sheet.steps" :key="i" class="row step">
        <label class="grow"><input type="checkbox" :checked="s.done" @change="toggle(i)"/>
          <span :class="{done:s.done}">{{s.label}}</span>
        </label>
        <button type="button" :aria-label="'移除 '+s.label" @click="entry.edit({...data.sheet,steps:data.sheet.steps.filter((_,n)=>n!==i)})">×</button>
      </div>
      <div v-if="total<100" class="row">
        <input v-model="draft" class="grow" placeholder="下一步做什么？" maxlength="200" @keydown.enter.prevent="!$event.isComposing && add()"/>
        <button type="button" :disabled="!draft.trim()" @click="add">添加</button>
      </div>
      <div class="row"><strong class="grow">工作笔记</strong><small>仅自己可见 · {{data.sheet.notes.length}}/8000</small></div>
      <textarea :value="data.sheet.notes" rows="3" maxlength="8000" aria-label="工作笔记" placeholder="记下进展，或下次从哪里继续…" @input="entry.edit({...data.sheet,notes:($event.target as HTMLTextAreaElement).value})"/>
      <slot/>
      <details v-if="rounds.length">
        <summary>专注 {{rounds.length}} 次 · 累计 {{rounds.reduce((n,r)=>n+r.minutes,0)}} 分钟</summary>
        <p v-for="r in rounds" :key="r.startedAt">{{new Date(r.startedAt).toLocaleString()}} · {{r.minutes}} 分钟</p>
      </details>
      <small v-else>完成一轮任务专注后，这里会显示记录。</small>
    </template>
  </section>
</template>
<style scoped>
.exec-panel{display:grid;grid-template-columns:minmax(0,1fr);gap:12px;min-width:0;padding:16px;background:var(--card,var(--surface,#fff));border:1px solid var(--border-soft,var(--border,#dae8e5));border-radius:16px;font-size:14px;line-height:1.5;text-align:left;overflow-wrap:anywhere}
.exec-head,.row,.exec-panel label{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.exec-panel .grow{flex:1;min-width:0}
.exec-panel .mini{width:50px;height:48px}
.exec-panel small{color:var(--muted,var(--text-secondary,#657c78));display:block;font-size:12px;font-weight:400}
.exec-panel progress{width:100%;height:6px;accent-color:var(--primary,#058b80)}
.exec-panel button{width:auto;min-height:36px;padding:6px 12px;background:var(--surface-soft,var(--mist,#e5f5f1));color:var(--primary,var(--brand-strong,#08796f));border:0;border-radius:10px;font-size:13px;cursor:pointer}
.exec-panel button:disabled{opacity:.55;cursor:default}
.exec-panel .sync,.step button{background:transparent;padding:4px;font-size:12px}
.step button{font-size:20px;min-width:32px;color:var(--muted)}
.exec-panel label{flex-wrap:nowrap;min-height:36px;cursor:pointer;font-weight:400}
.exec-panel textarea,.exec-panel input:not([type=checkbox]){background:var(--surface-soft,var(--surface,#f6faf9));color:inherit;min-width:0;width:100%;padding:10px 12px;font:inherit;border:1px solid var(--border-soft,var(--border,#dae8e5));border-radius:10px;resize:vertical;box-sizing:border-box}
.exec-panel input[type=checkbox]{width:19px;height:19px;min-height:19px;flex:none;accent-color:var(--primary,#058b80)}
.done{text-decoration:line-through;color:var(--muted)}
.exec-panel summary{cursor:pointer;color:var(--primary,var(--brand-strong,#08796f));font-weight:600}
.exec-panel pre{white-space:pre-wrap;font:inherit;max-height:150px;overflow:auto}
.conflict{padding:12px;border-radius:12px;border:1px solid #dba569}
.conflict>*+*{margin-top:8px}
.exec-panel .warn{color:#bd6136}
</style>
