<script setup lang="ts">
import type { TimeType } from '../types'

defineProps<{ allowLegacy?: boolean }>()
const timeType = defineModel<TimeType | ''>('timeType', { required: true })
const startTime = defineModel<string>('startTime', { required: true })
const deadlineTime = defineModel<string>('deadlineTime', { required: true })
</script>

<template>
  <label><span>类型</span>
    <select v-model="timeType">
      <option v-if="allowLegacy" value="">原时间设置</option>
      <option value="point_event">安排事项</option>
      <option value="deadline_task">待办任务</option>
      <option value="duration_task">时间段任务</option>
    </select>
  </label>
  <label v-if="timeType !== 'deadline_task'"><span>{{ timeType === 'point_event' ? '发生时间' : '开始时间' }}</span>
    <input v-model="startTime" type="datetime-local" :required="Boolean(timeType)" />
  </label>
  <label v-if="timeType !== 'point_event'"><span>{{ timeType === 'duration_task' ? '结束时间' : '截止时间' }}</span>
    <input v-model="deadlineTime" type="datetime-local" :required="Boolean(timeType)" />
  </label>
</template>
