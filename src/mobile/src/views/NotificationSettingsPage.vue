<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { Capacitor } from '@capacitor/core'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import type { NotificationPreference } from '@web/types'
import { pushPermissionState, type PushPermissionState } from '@/platform/push'

const auth = useAuthStore()
const toast = useToast()
const loading = ref(true)
const error = ref('')
const saving = ref(false)
const permission = ref<PushPermissionState>('unavailable')
const prefs = ref<NotificationPreference>({
  browserEnabled: false,
  taskAssignedEnabled: true,
  taskStatusEnabled: true,
  reminderEnabled: true,
  fatigueAlertEnabled: true,
  fatigueSurveyEnabled: true,
  quietStartTime: '',
  quietEndTime: '',
  reminderPresetMinutes: [15, 30, 60, 1440],
})

const PRESET_CHOICES = [5, 15, 30, 60, 120, 1440]
const isNative = Capacitor.isNativePlatform()

function presetLabel(minutes: number) {
  if (minutes < 60) return `${minutes} 分钟`
  if (minutes < 1440) return `${minutes / 60} 小时`
  return `${minutes / 1440} 天`
}

function togglePreset(minutes: number) {
  const list = prefs.value.reminderPresetMinutes
  const index = list.indexOf(minutes)
  if (index >= 0) list.splice(index, 1)
  else list.push(minutes)
  list.sort((a, b) => a - b)
}

async function save() {
  if (saving.value) return
  saving.value = true
  try {
    prefs.value = await auth.authedRequest<NotificationPreference>('/notifications/preferences', {
      method: 'PUT',
      body: JSON.stringify(prefs.value),
    })
    toast.success('通知偏好已保存')
  } catch (e: any) {
    toast.error(e?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  loading.value = true
  error.value = ''
  try {
    const [data, perm] = await Promise.all([
      auth.authedRequest<NotificationPreference>('/notifications/preferences'),
      pushPermissionState(),
    ])
    prefs.value = data
    permission.value = perm
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>通知偏好</h1>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="$router.go(0)" />

    <template v-else>
      <section v-if="isNative && permission !== 'granted'" class="card scope-banner">
        <p class="card-detail">
          系统通知权限{{ permission === 'denied' ? '已被拒绝' : '尚未开启' }}，推送将无法送达。
          请前往系统「设置 → 应用 → dayline → 通知」中开启。
        </p>
      </section>

      <section class="card form-card">
        <h2>通知类型</h2>
        <label class="switch-row">
          <span>任务分配通知</span>
          <input v-model="prefs.taskAssignedEnabled" type="checkbox" role="switch" @change="save" />
        </label>
        <label class="switch-row">
          <span>任务状态通知</span>
          <input v-model="prefs.taskStatusEnabled" type="checkbox" role="switch" @change="save" />
        </label>
        <label class="switch-row">
          <span>日程提醒</span>
          <input v-model="prefs.reminderEnabled" type="checkbox" role="switch" @change="save" />
        </label>
        <label class="switch-row">
          <span>疲劳预警</span>
          <input v-model="prefs.fatigueAlertEnabled" type="checkbox" role="switch" @change="save" />
        </label>
        <label class="switch-row">
          <span>疲劳调查提醒</span>
          <input v-model="prefs.fatigueSurveyEnabled" type="checkbox" role="switch" @change="save" />
        </label>
      </section>

      <section class="card form-card">
        <h2>免打扰时段</h2>
        <label class="field">
          <span>开始时间（留空表示不启用）</span>
          <input v-model="prefs.quietStartTime" type="time" @change="save" />
        </label>
        <label class="field">
          <span>结束时间</span>
          <input v-model="prefs.quietEndTime" type="time" @change="save" />
        </label>
      </section>

      <section class="card form-card">
        <h2>提醒提前量</h2>
        <p class="card-detail">创建日程/任务时可选择的提醒时间</p>
        <div class="chip-row">
          <button
            v-for="m in PRESET_CHOICES"
            :key="m"
            class="chip-button"
            :class="{ active: prefs.reminderPresetMinutes.includes(m) }"
            type="button"
            @click="togglePreset(m); save()"
          >{{ presetLabel(m) }}</button>
        </div>
      </section>

      <p v-if="saving" class="card-detail schedule-nav">保存中…</p>
    </template>
  </div>
</template>
