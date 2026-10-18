<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useThemeStore } from '@/stores/theme'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import type { UserProfile } from '@web/types'

const auth = useAuthStore()
const router = useRouter()
const theme = useThemeStore()
const toast = useToast()
const loading = ref(true)
const error = ref('')
const profile = ref<UserProfile | null>(null)
const aiRecordSaving = ref(false)

async function load() {
  loading.value = true
  error.value = ''
  try {
    profile.value = await auth.authedRequest<UserProfile>('/user/profile')
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

/** AI 数据记录开关：与 web toggleAiRecord 一致，失败回滚。 */
async function toggleAiRecord() {
  if (!profile.value || aiRecordSaving.value) return
  const previous = profile.value.aiRecordEnabled
  const next = !previous
  profile.value.aiRecordEnabled = next
  aiRecordSaving.value = true
  try {
    const updated = await auth.authedRequest<UserProfile>('/user/profile', {
      method: 'PUT',
      body: JSON.stringify({ aiRecordEnabled: next }),
    })
    profile.value = updated
    toast.success(updated.aiRecordEnabled ? '已开启 AI 数据记录' : '已关闭 AI 数据记录')
  } catch (e: any) {
    profile.value.aiRecordEnabled = previous
    toast.error(e?.message || '保存失败')
  } finally {
    aiRecordSaving.value = false
  }
}

async function logout() {
  await auth.logout()
  await router.replace('/login')
}

onMounted(load)
</script>

<template>
  <div class="page">
    <header class="page-header">
      <div>
        <h1>我的</h1>
      </div>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />

    <template v-else-if="profile">
      <section class="card profile-card">
        <div class="profile-avatar" aria-hidden="true">{{ (profile.nickname || '?').slice(0, 1) }}</div>
        <div class="profile-info">
          <p class="profile-name">{{ profile.nickname }}</p>
          <p class="profile-meta">{{ profile.email || profile.phone || '未绑定联系方式' }}</p>
          <p class="profile-meta">时区 {{ profile.timezone }}</p>
        </div>
      </section>

      <section class="card menu-card">
        <router-link class="menu-row" to="/teams">
          <span>团队</span>
          <span class="menu-arrow" aria-hidden="true">›</span>
        </router-link>
        <router-link class="menu-row" to="/fatigue">
          <span>疲劳度</span>
          <span class="menu-arrow" aria-hidden="true">›</span>
        </router-link>
        <router-link class="menu-row" to="/tickets">
          <span>问题反馈</span>
          <span class="menu-arrow" aria-hidden="true">›</span>
        </router-link>
        <router-link class="menu-row" to="/reminders">
          <span>提醒记录</span>
          <span class="menu-arrow" aria-hidden="true">›</span>
        </router-link>
        <router-link class="menu-row" to="/mine/notification-settings">
          <span>通知偏好</span>
          <span class="menu-arrow" aria-hidden="true">›</span>
        </router-link>
        <router-link class="menu-row" to="/mine/groups">
          <span>模块分组</span>
          <span class="menu-arrow" aria-hidden="true">›</span>
        </router-link>
        <router-link class="menu-row" to="/mine/calendar-subscription">
          <span>日历订阅</span>
          <span class="menu-arrow" aria-hidden="true">›</span>
        </router-link>
      </section>

      <section class="card menu-card">
        <div class="menu-row theme-row">
          <span>主题</span>
          <span class="chip-row">
            <button class="chip-button" :class="{ active: theme.mode === 'system' }" type="button" @click="theme.setMode('system')">跟随系统</button>
            <button class="chip-button" :class="{ active: theme.mode === 'light' }" type="button" @click="theme.setMode('light')">日间</button>
            <button class="chip-button" :class="{ active: theme.mode === 'dark' }" type="button" @click="theme.setMode('dark')">夜间</button>
          </span>
        </div>
        <label class="switch-row">
          <span>AI 数据记录（用于生成 AI 计划/解析）</span>
          <input
            type="checkbox"
            role="switch"
            :checked="profile.aiRecordEnabled"
            :disabled="aiRecordSaving"
            @change="toggleAiRecord"
          />
        </label>
      </section>

      <section class="card menu-card">
        <router-link class="menu-row" to="/change-password">
          <span>修改密码</span>
          <span class="menu-arrow" aria-hidden="true">›</span>
        </router-link>
        <button class="menu-row danger" type="button" @click="logout">
          <span>退出登录</span>
        </button>
      </section>
    </template>
  </div>
</template>
