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
const communityEnabled = ref(false)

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
onMounted(async () => {
  try { communityEnabled.value = (await auth.authedRequest<{ enabled: boolean }>('/community/settings')).enabled }
  catch { communityEnabled.value = false }
})
</script>

<template>
  <div class="page planner mine">
    <header class="page-header">
      <div>
        <h1>我的</h1>
      </div>
      <router-link to="/notifications">通知中心 ›</router-link>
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

      <nav>
        <router-link to="/fatigue?tab=report"><svg viewBox="0 0 24 24"><path d="M4 20V10m7 10V4m7 16V8"/></svg>疲劳报告</router-link>
        <router-link to="/fatigue"><svg viewBox="0 0 24 24"><path d="M4 4h12v16H4zM9 15l1-4 9-9 3 3-9 9z"/></svg>记录感受</router-link>
        <router-link to="/teams"><svg viewBox="0 0 24 24"><circle cx="9" cy="8" r="4"/><path d="M2 20q1-12 14 0M16 5q8 3 0 7m1 3q5 1 5 5"/></svg>我的团队</router-link>
      </nav>
      <h2>常用服务</h2>
      <section class="card menu-card">
        <router-link v-if="communityEnabled" class="menu-row" to="/community">
          <span>社区</span><span class="menu-arrow">›</span>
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

      <h2>使用偏好</h2>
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

      <h2>账号与安全</h2>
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

<style scoped>
.mine {gap:12px}
header a {display:flex;align-items:center;min-height:44px;font-size:14px;color:var(--brand-strong);text-decoration:none}
.profile-card {border:0;background:radial-gradient(circle at 96% 110%,#ffffff18 0 56px,transparent 57px 74px,#ffffff14 75px 94px,transparent 95px),linear-gradient(115deg,#155e56,#268776);border-radius:22px;padding:22px 18px;color:white;overflow-wrap:anywhere}
.profile-avatar {background:#dcf6e9;color:#166356;width:58px;height:58px;font-size:25px;flex:none}
.profile-name {font-size:20px}
.profile-meta {color:#e1fff3;font-size:13px}
nav {display:flex;border-radius:18px;background:var(--card);border:1px solid var(--border)}
nav a {flex:1;display:grid;justify-items:center;gap:7px;padding:14px 0;text-decoration:none;font-size:14px;color:inherit}
svg {width:25px;height:25px;fill:none;stroke:var(--brand-strong);stroke-width:2;stroke-linecap:round;stroke-linejoin:round}
.mine h2 {font-size:15px;margin:5px 2px 0}
.menu-card {border-radius:18px;padding:4px 16px}
.menu-row {min-height:52px;font-size:15px}
.theme-row {flex-wrap:wrap;gap:6px;padding:6px 0}
.theme-row button {min-height:44px;padding:0 10px}
.switch-row {border-top:1px solid var(--border);gap:12px}
.switch-row input {flex:none}
</style>
