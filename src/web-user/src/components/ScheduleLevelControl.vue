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
    <div class="schedule-level-segments" :class="{ 'with-unset': allowUnset }">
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
      <button
        v-if="allowUnset"
        type="button"
        class="unset"
        :class="{ active: props.modelValue === null }"
        :aria-pressed="props.modelValue === null"
        title="不选等级，按预计投入时长估算"
        @click="clear"
      >
        <strong>—</strong>
        <span>按时长</span>
      </button>
    </div>
    <small v-if="weights && modelValue">当前选择系数 {{ weights[String(modelValue)] ?? [1, 2, 3, 5, 8][modelValue - 1] }} 点</small>
    <small v-else-if="!modelValue && !allowUnset">请选择一个等级后再确认</small>
  </fieldset>
</template>
