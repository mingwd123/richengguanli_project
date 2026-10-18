<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import StateBlock from '@/components/StateBlock.vue'
import type { PageResult, Reminder } from '@web/types'
import { formatTime } from '@web/utils/helpers'

const router = useRouter()
const auth = useAuthStore()
const loading = ref(true)
const error = ref('')
const page = ref<PageResult<Reminder>>({ list: [], total: 0, page: 1, size: 20 })
const status = ref('')
const targetType = ref('')

const statusText: Record<string, string> = {
  pending: '待发送', paused: '已暂停', sent: '已发送', cancelled: '已取消', failed: '发送失败',
}
const totalPages = computed(() => Math.max(1, Math.ceil(page.value.total / page.value.size)))

async function load(pageNumber = 1) {
  loading.value = true
  error.value = ''
  try {
    const params = new URLSearchParams({ page: String(pageNumber), size: String(page.value.size) })
    if (status.value) params.set('status', status.value)
    if (targetType.value) params.set('targetType', targetType.value)
    page.value = await auth.authedRequest<PageResult<Reminder>>(`/reminders/my?${params.toString()}`)
  } catch (e: any) {
    error.value = e?.message || '加载提醒记录失败'
  } finally {
    loading.value = false
  }
}

function setStatus(value: string) {
  status.value = value
  load(1)
}

function setTargetType(value: string) {
  targetType.value = value
  load(1)
}

function openTarget(item: Reminder) {
  if (item.targetType === 'schedule') router.push(`/schedules/${item.targetId}/edit`)
  else router.push(`/tasks/${item.targetId}`)
}

onMounted(() => load())
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>提醒记录</h1>
    </header>

    <div class="chip-row schedule-nav">
      <button class="chip-button" :class="{ active: status === '' }" type="button" @click="setStatus('')">全部</button>
      <button v-for="(label, value) in statusText" :key="value" class="chip-button" :class="{ active: status === value }" type="button" @click="setStatus(value)">{{ label }}</button>
    </div>
    <div class="chip-row schedule-nav">
      <button class="chip-button" :class="{ active: targetType === '' }" type="button" @click="setTargetType('')">全部来源</button>
      <button class="chip-button" :class="{ active: targetType === 'schedule' }" type="button" @click="setTargetType('schedule')">个人日程</button>
      <button class="chip-button" :class="{ active: targetType === 'team_task' }" type="button" @click="setTargetType('team_task')">团队任务</button>
    </div>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load(page.page)" />
    <StateBlock v-else-if="!page.list.length" kind="empty" title="暂无提醒记录" />

    <template v-else>
      <ul class="card item-list">
        <li v-for="item in page.list" :key="item.id" class="item-row" @click="openTarget(item)">
          <span class="item-main">
            <span class="item-title">{{ item.targetTitle }}</span>
            <span class="item-meta">
              {{ item.targetType === 'schedule' ? '个人日程' : '团队任务' }}
              · 提醒于 {{ formatTime(item.remindAt) }}
              <template v-if="item.status === 'sent' && item.sentAt"> · 发送于 {{ formatTime(item.sentAt) }}</template>
            </span>
            <span v-if="item.status === 'failed' && item.errorMessage" class="item-meta danger-text">{{ item.errorMessage }}</span>
          </span>
          <span class="status-pill" :class="{ overdue: item.status === 'failed', done: item.status === 'sent' }">
            {{ statusText[item.status] || item.status }}
          </span>
        </li>
      </ul>

      <div v-if="totalPages > 1" class="header-actions schedule-nav">
        <button class="ghost-button small" type="button" :disabled="page.page <= 1" @click="load(page.page - 1)">上一页</button>
        <span class="month-label">{{ page.page }} / {{ totalPages }}</span>
        <button class="ghost-button small" type="button" :disabled="page.page >= totalPages" @click="load(page.page + 1)">下一页</button>
      </div>
    </template>
  </div>
</template>
