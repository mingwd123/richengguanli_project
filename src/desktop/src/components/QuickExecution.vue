<script setup lang="ts">
import ExecutionPanel from '@web/components/ExecutionPanel.vue'
import { useAppStore } from '@web/stores/app'
const store=useAppStore()
import { useFocus, type FocusTarget } from '../stores/focus'
const props=defineProps<{owner:number; task:FocusTarget; pending:boolean}>()
const focus=useFocus()
const {running,paused,phase,remainingSec}=focus
const same=(t?:FocusTarget|null)=>t?.kind===props.task.kind && t.id===props.task.id
const partial=()=>focus.records.value.filter(r=>same(r.target)&&!r.finished)
</script>
<template>
  <ExecutionPanel :key="owner+'-'+task.kind+'-'+task.id" :owner="owner" :kind="task.kind" :target-id="task.id" :request="store.request">
    <div v-if="pending && !running"><button class="primary" @click="focus.start(task)">开始专注 · {{ focus.workMinutes.value }} 分钟</button></div>
    <div v-else-if="running && same(focus.target.value)">
      {{ phase==='work'?'专注':'休息' }} {{ Math.floor(remainingSec/60) }}:{{ String(remainingSec%60).padStart(2,'0') }}
      <button @click="focus.toggle">{{ paused?'继续':'暂停' }}</button><button @click="focus.stop">结束</button>
    </div>
    <details v-if="partial().length">
      <summary>本机中途结束 · {{partial().length}} 次</summary>
      <p v-for="r in partial()" :key="r.startedAt">{{new Date(r.startedAt).toLocaleString()}} · {{r.actualMinutes}} 分钟</p>
    </details>
  </ExecutionPanel>
</template>
<style scoped>
button{min-height:36px;padding:6px 12px;font-size:13px}
summary{cursor:pointer}
</style>
