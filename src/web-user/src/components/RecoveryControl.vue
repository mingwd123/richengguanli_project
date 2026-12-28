<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { Coffee, ClipboardList } from 'lucide-vue-next'
import type { ScheduleForm } from '../types'
const props = defineProps<{ form: ScheduleForm; request: <T>(path:string, options?:RequestInit)=>Promise<T>; locked?:boolean }>()
const types = ref<{code:string;label:string}[]>([])
const failed = ref(false)
async function load() {
  try {
    types.value = (await props.request<{types:typeof types.value}>('/fatigue/recovery/types')).types
    failed.value=false
  } catch { failed.value=true }
}
onMounted(load)
</script>

<template>
  <div v-if="!locked || form.recoveryType" class="recovery-picker">
    <div class="mode" role="group" aria-label="日程用途">
      <button type="button" :disabled="locked" :aria-pressed="!form.recoveryType" @click="form.recoveryType=null"><ClipboardList :size="16"/>普通日程</button>
      <button type="button" :disabled="locked || !types.length || !!form.rrule || form.progressTrackingEnabled" :aria-pressed="!!form.recoveryType"
        @click="form.recoveryType ||= types[0].code"><Coffee :size="16"/>恢复精力</button>
    </div>
    <small v-if="failed">恢复类型暂不可用 <button type="button" @click="load">重试</button></small>
    <small v-else-if="form.rrule || form.progressTrackingEnabled">重复日程与每日进度任务暂不支持恢复模式。</small>
    <template v-if="form.recoveryType">
      <label>恢复活动
        <select v-model="form.recoveryType" :disabled="locked || !types.length">
          <option v-for="t in types" :key="t.code" :value="t.code">{{ t.label }}</option>
        </select>
      </label>
      <small>完成后记入恢复记录，不增加工作负荷。高强度运动建议作为普通日程。</small>
    </template>
  </div>
</template>
<style scoped>
.recovery-picker {display:grid;gap:9px;min-width:0}
.mode {display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:4px;padding:4px;border-radius:12px;background:var(--ui-soft)}
.mode button {display:flex;align-items:center;justify-content:center;gap:6px;border:0;background:transparent;color:var(--ui-muted);padding:5px;min-height:36px;font-size:13px;font-weight:600;border-radius:9px}
.mode button[aria-pressed=true] {background:var(--ui-paper);color:var(--ui-accent);box-shadow:0 1px 5px #1232}
.recovery-picker label {display:grid;gap:5px;font-size:13px}
.recovery-picker select {width:100%;padding:0 12px;background:var(--ui-paper);color:inherit;border:1px solid var(--ui-line);font:inherit}
.recovery-picker small {font-size:12px;color:var(--ui-muted);line-height:1.6}
</style>
