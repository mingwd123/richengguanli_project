<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import StateBlock from '@/components/StateBlock.vue'
import type { TodayOverview, UpcomingOverview, UserProfile } from '@web/types'
import { dateKeyInTimezone, formatTime, isOverdue, primaryTime, setDisplayTimezone } from '@web/utils/helpers'

const auth = useAuthStore()
const loading = ref(true)
const error = ref('')
const overview = ref<TodayOverview | null>(null)
const upcoming = ref<UpcomingOverview | null>(null)
const profile = ref<UserProfile | null>(null)
const aiPlan = ref('')
const aiPlanLoading = ref(false)
const aiPlanError = ref('')

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [data, me, next7] = await Promise.all([
      auth.authedRequest<TodayOverview>('/home/today'),
      auth.authedRequest<UserProfile>('/user/profile'),
      auth.authedRequest<UpcomingOverview>('/home/upcoming'),
    ])
    if (data.timezone) setDisplayTimezone(data.timezone)
    overview.value = data
    profile.value = me
    upcoming.value = next7
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

async function loadAiPlan() {
  if (aiPlanLoading.value) return
  aiPlanLoading.value = true
  aiPlanError.value = ''
  try {
    const result = await auth.authedRequest<{ suggestion?: string; rawText?: string }>('/ai/home/daily-plan', {
      method: 'POST',
      body: JSON.stringify({}),
    })
    aiPlan.value = result.suggestion || result.rawText || ''
  } catch (e: any) {
    aiPlanError.value = e?.message || 'AI 计划加载失败，请稍后重试'
  } finally {
    aiPlanLoading.value = false
  }
}

onMounted(load)

const fatigue = computed(() => overview.value?.fatigue)
const loadPercent = computed(() => {
  const f = fatigue.value
  if (!f || !f.plannedLoad) return 0
  return Math.min(100, Math.round(((f.totalCompletedLoad ?? f.completedLoad) / f.plannedLoad) * 100))
})
const schedules = computed(() => overview.value?.personalSchedules ?? [])
const teamTasks = computed(() => overview.value?.teamTasks ?? [])
const hasAnyItem = computed(() => schedules.value.length > 0 || teamTasks.value.length > 0)

type UpcomingItem = UpcomingOverview['list'][number]
// 未来七天按本地日期分组；dateKey 与月历共用 dateKeyInTimezone 口径
const upcomingGroups = computed<Array<{ key: string; items: UpcomingItem[] }>>(() => {
  const groups = new Map<string, UpcomingItem[]>()
  for (const item of upcoming.value?.list ?? []) {
    const anyItem = item as any
    const value = anyItem.occurrenceDate || anyItem.startTime || anyItem.deadlineTime || anyItem.effectiveTime
    const key = anyItem.occurrenceDate || (value ? dateKeyInTimezone(value) : '')
    if (!key || key === overview.value?.date) continue
    if (!groups.has(key)) groups.set(key, [])
    groups.get(key)!.push(item)
  }
  return [...groups.entries()].sort(([a], [b]) => a.localeCompare(b)).map(([key, items]) => ({ key, items }))
})

function timeOf(item: any) {
  const value = primaryTime(item)
  return value ? formatTime(value) : '全天'
}
</script>

<template>
  <div class="page">
    <header class="page-header">
      <div>
        <h1>今天</h1>
        <p class="page-subtitle">{{ overview?.date || '' }}</p>
      </div>
      <router-link v-if="overview && overview.unreadNotificationCount > 0" class="header-chip" to="/notifications">
        {{ overview.unreadNotificationCount }} 条未读
      </router-link>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />

    <template v-else-if="overview">
      <section class="card ai-plan-card">
        <div class="card-title-row">
          <h2>今日 AI 计划</h2>
          <button
            v-if="profile?.aiRecordEnabled"
            class="ghost-button small"
            type="button"
            :disabled="aiPlanLoading"
            @click="loadAiPlan"
          >{{ aiPlanLoading ? '生成中…' : aiPlan ? '重新生成' : '生成计划' }}</button>
        </div>
        <p v-if="!profile?.aiRecordEnabled" class="card-detail">
          AI 数据记录已关闭，AI 计划不可用；可在网页端「我的 → 个人资料」中开启。
        </p>
        <p v-else-if="aiPlanError" class="form-error">{{ aiPlanError }}</p>
        <p v-else-if="aiPlan" class="ai-plan-text">{{ aiPlan }}</p>
        <p v-else-if="!aiPlanLoading" class="card-detail">根据今天的日程与疲劳负载生成安排建议。</p>
      </section>

      <section v-if="fatigue && fatigue.featureEnabled !== false" class="card fatigue-card">
        <div class="card-title-row">
          <h2>疲劳负载</h2>
          <span class="chip">{{ fatigue.level }}</span>
        </div>
        <div class="progress-track" role="progressbar" :aria-valuenow="loadPercent" aria-valuemin="0" aria-valuemax="100">
          <div class="progress-fill" :style="{ width: `${loadPercent}%` }" />
        </div>
        <p class="card-detail">
          已完成负载 {{ fatigue.totalCompletedLoad ?? fatigue.completedLoad }} / 计划 {{ fatigue.plannedLoad }}
          <template v-if="fatigue.limitScore"> · 预测 {{ fatigue.predictedScore }} / {{ fatigue.limitScore }}</template>
        </p>
        <p class="card-detail">待完成 {{ fatigue.pendingCount }} 项 · 已完成 {{ fatigue.completedCount }} 项</p>
      </section>

      <StateBlock v-if="!hasAnyItem" kind="empty" title="今天暂无安排" detail="去日程页新建第一条日程吧" />

      <section v-if="schedules.length" class="card">
        <h2>个人日程</h2>
        <ul class="item-list">
          <li v-for="item in schedules" :key="`s-${item.id}-${item.occurrenceDate || ''}`" class="item-row">
            <span class="item-time">{{ timeOf(item) }}</span>
            <span class="item-main">
              <span class="item-title" :class="{ done: item.status === 'completed' }">{{ item.title }}</span>
              <span class="item-meta">{{ item.groupName }}<template v-if="item.rrule"> · 重复</template></span>
            </span>
            <span class="status-pill" :class="{ overdue: isOverdue(item), done: item.status === 'completed' }">
              {{ item.status === 'completed' ? '已完成' : isOverdue(item) ? '已逾期' : '待办' }}
            </span>
          </li>
        </ul>
      </section>

      <section v-if="teamTasks.length" class="card">
        <h2>团队任务</h2>
        <ul class="item-list">
          <li v-for="item in teamTasks" :key="`t-${item.id}`" class="item-row">
            <span class="item-time">{{ timeOf(item) }}</span>
            <span class="item-main">
              <span class="item-title" :class="{ done: item.assignStatus === 'completed' }">{{ item.title }}</span>
              <span class="item-meta">{{ item.teamName }}</span>
            </span>
            <span class="status-pill" :class="{ done: item.assignStatus === 'completed' }">
              {{ item.assignStatus === 'completed' ? '已完成' : item.assignStatus === 'pending' ? '待接受' : '进行中' }}
            </span>
          </li>
        </ul>
      </section>

      <section v-if="upcomingGroups.length" class="card">
        <h2>未来七天</h2>
        <div v-for="group in upcomingGroups" :key="group.key" class="upcoming-day">
          <h3 class="upcoming-date">{{ group.key }}</h3>
          <ul class="item-list">
            <li v-for="item in group.items" :key="`${item.sourceType}-${item.id}-${(item as any).occurrenceDate || ''}`" class="item-row">
              <span class="item-time">{{ timeOf(item) }}</span>
              <span class="item-main">
                <span class="item-title">{{ item.title }}</span>
                <span class="item-meta">
                  {{ item.sourceType === 'schedule' ? (item as any).groupName || '个人日程' : `团队 · ${(item as any).teamName}` }}
                </span>
              </span>
            </li>
          </ul>
        </div>
      </section>
    </template>
  </div>
</template>
