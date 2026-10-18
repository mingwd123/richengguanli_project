<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useAuthStore } from '@/stores/auth'
import StateBlock from '@/components/StateBlock.vue'
import {
  ticketCategoryLabel,
  ticketStatusLabel,
  type TicketListResult,
  type TicketSettings,
} from '@web/utils/ticketLabels'
import { formatTime } from '@web/utils/helpers'

const auth = useAuthStore()
const settingsLoaded = ref(false)
const enabled = ref(false)
const loading = ref(false)
const error = ref('')
const items = ref<TicketListResult['items']>([])

const view = ref<'all' | 'mine' | 'following'>('all')
const status = ref('')
const viewTabs = [
  { key: 'all', label: '全部' },
  { key: 'mine', label: '我的提交' },
  { key: 'following', label: '我的关注' },
] as const
const statusTabs = [
  { key: '', label: '全部状态' },
  { key: 'open', label: '待处理' },
  { key: 'in_progress', label: '处理中' },
  { key: 'waiting_reporter', label: '待补充' },
  { key: 'resolved', label: '已解决' },
  { key: 'closed', label: '已关闭' },
]

async function load() {
  loading.value = true
  error.value = ''
  try {
    const query = `view=${view.value}&status=${status.value}&sort=activity&page=1&size=50`
    const res = await auth.authedRequest<TicketListResult>(`/tickets?${query}`)
    items.value = res.items
  } catch (e: any) {
    if (e?.code === 503) {
      enabled.value = false
      error.value = ''
    } else {
      error.value = e?.message || '工单列表加载失败'
    }
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  try {
    const settings = await auth.authedRequest<TicketSettings>('/tickets/settings')
    enabled.value = settings.enabled
  } catch {
    enabled.value = false // 配置加载失败按关闭处理（与 web 端口径一致）
  } finally {
    settingsLoaded.value = true
  }
  if (enabled.value) await load()
})

watch([view, status], () => { if (enabled.value) load() })
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>问题反馈</h1>
      <router-link v-if="enabled" class="header-chip" to="/tickets/new">新建工单</router-link>
    </header>

    <StateBlock v-if="!settingsLoaded" kind="loading" />
    <StateBlock v-else-if="!enabled" kind="empty" title="问题反馈模块当前已关闭" />

    <template v-else>
      <div class="chip-row" role="tablist">
        <button
          v-for="t in viewTabs"
          :key="t.key"
          class="chip-button"
          :class="{ active: view === t.key }"
          type="button"
          role="tab"
          @click="view = t.key"
        >{{ t.label }}</button>
      </div>
      <div class="chip-row">
        <button
          v-for="t in statusTabs"
          :key="t.key"
          class="chip-button"
          :class="{ active: status === t.key }"
          type="button"
          @click="status = t.key"
        >{{ t.label }}</button>
      </div>

      <StateBlock v-if="loading" kind="loading" />
      <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />
      <StateBlock v-else-if="!items.length" kind="empty" title="暂无工单" />

      <ul v-else class="card menu-card list-card">
        <li v-for="ticket in items" :key="ticket.id">
          <router-link class="menu-row ticket-row" :to="`/tickets/${ticket.id}`">
            <span class="item-main">
              <span class="item-title">
                <span v-if="ticket.pinned" class="chip">置顶</span>
                {{ ticket.title }}
              </span>
              <span class="item-meta">
                {{ ticket.ticketNo }} · {{ ticketCategoryLabel(ticket.category) }} · {{ ticket.authorName }} · {{ formatTime(ticket.lastActivityAt) }}
              </span>
              <span class="item-meta">回复 {{ ticket.replyCount }} · 我也遇到 {{ ticket.reactionCount }}</span>
            </span>
            <span class="status-pill" :class="{ done: ticket.status === 'resolved' || ticket.status === 'closed' }">
              {{ ticketStatusLabel(ticket.status) }}
            </span>
          </router-link>
        </li>
      </ul>
    </template>
  </div>
</template>
