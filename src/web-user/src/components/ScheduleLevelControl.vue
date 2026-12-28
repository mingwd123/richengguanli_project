<script setup lang="ts">
const props = withDefaults(defineProps<{
  modelValue: number | null
  label: string
  labels: string[]
  weights?: Record<string, number>
  /** 允许"不设置"：未选等级时由预计投入时长推断（阶段 3 / F5）。 */
  allowUnset?: boolean
}>(), { allowUnset: false, weights: undefined })

const emit = defineEmits<{ 'update:modelValue': [value: number | null] }>()

function select(level: number) {
  emit('update:modelValue', level)
}

function clear() {
  emit('update:modelValue', null)
}
</script>

<template>
  <fieldset class="schedule-level-control">
    <legend>{{ label }}</legend>
    <button
      v-if="allowUnset"
      class="auto-estimate"
      type="button"
      :aria-pressed="modelValue === null"
      title="按预计投入时长估算疲劳度"
      @click="clear"
    >
      <span aria-hidden="true">{{ modelValue === null ? '✓' : '↺' }}</span> 按时长估算
    </button>
    <div class="schedule-level-segments">
      <button
        v-for="level in 5"
        :key="level"
        type="button"
        :class="{ active: Number(props.modelValue) === level }"
        :aria-pressed="Number(props.modelValue) === level"
        :title="`${level} · ${labels[level - 1]}`"
        @click="select(level)"
      >
        <strong>{{ level }}</strong>
        <span>{{ labels[level - 1] }}</span>
      </button>
    </div>
    <small v-if="weights && modelValue">当前选择系数 {{ weights[String(modelValue)] ?? [1, 2, 3, 5, 8][modelValue - 1] }} 点</small>
    <small v-else-if="!modelValue && !allowUnset">请选择一个等级后再确认</small>
  </fieldset>
</template>

<style scoped>
.schedule-level-control {position:relative;align-self:start;align-content:start}
.schedule-level-control legend {float:left;line-height:28px;font-size:13px;color:var(--muted-strong)}
.auto-estimate {position:absolute;top:0;right:0;min-height:28px;padding:0 9px;border:1px solid var(--border);border-radius:9px;font-size:12px;background:var(--surface);color:var(--muted-strong);font-weight:600}
.auto-estimate[aria-pressed=true],.auto-estimate:hover {background:var(--primary-soft);color:var(--primary);border-color:transparent}
.schedule-level-segments {gap:6px}
.schedule-level-segments button {min-height:58px;gap:4px;border-radius:10px;align-content:center;justify-items:center}
.schedule-level-segments strong {font-size:15px;line-height:1.2}
.schedule-level-segments span {display:block;font-size:11px;line-height:1.35;font-weight:500;white-space:normal}
.schedule-level-control > small {font-size:12px}
@media(max-width:410px) {
  .schedule-level-segments {gap:3px}
  .schedule-level-segments span {font-size:10px}
}
</style>
