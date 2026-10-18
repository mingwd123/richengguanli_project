<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Search } from 'lucide-vue-next'
import { useAppStore } from '@web/stores/app'
import { formatTime, primaryTime, statusLabel } from '@web/utils/helpers'
import { ticketStatusLabel, type TicketListItem } from '@web/utils/ticketLabels'
import type { MyTask, Notification, Schedule, Team } from '@web/types'
import { notificationNavigationIntent } from '../utils/desktopNavigation'

interface LauncherResult {
  key: string
  category: string
  title: string
  sub: string
  route: string
  notificationId?: number
}

const MAX_RESULTS = 8

const router = useRouter()
const store = useAppStore()
const emit = defineEmits<{ close: [] }>()

const query = ref('')
const activeIndex = ref(0)
const tickets = ref<TicketListItem[]>([])
const inputRef = ref<HTMLInputElement | null>(null)

/** 简单模糊匹配：查询串每个字符按顺序出现在目标中（忽略大小写） */
function fuzzyMatch(text: string, rawQuery: string) {
  const source = text.toLowerCase()
  const needle = rawQuery.toLowerCase().trim()
  if (!needle) return true
  if (source.includes(needle)) return true
  let cursor = 0
  for (const char of needle) {
    cursor = source.indexOf(char, cursor)
    if (cursor === -1) return false
    cursor += 1
  }
  return true
}

const results = computed<LauncherResult[]>(() => {
  const q = query.value.trim()
  if (!q) return []
  const list: LauncherResult[] = []

  for (const item of store.schedules as Schedule[]) {
    if (!fuzzyMatch(`${item.title} ${item.description || ''}`, q)) continue
    const time = primaryTime(item)
    list.push({
      key: `schedule-${item.id}-${item.occurrenceDate || ''}`,
      category: '日程',
      title: item.title,
      sub: `${time ? formatTime(time) : '全天'} · ${statusLabel(item.status)}`,
      route: `/schedules/${item.id}`,
    })
  }

  const taskMap = new Map<number, MyTask>()
  for (const task of [...store.myTasks, ...store.teamTasks]) taskMap.set(task.id, task)
  for (const task of taskMap.values()) {
    if (!fuzzyMatch(`${task.title} ${task.teamName}`, q)) continue
    list.push({
      key: `task-${task.id}`,
      category: '团队任务',
      title: task.title,
      sub: `${task.teamName}${task.deadlineTime ? ` · 截止 ${formatTime(task.deadlineTime)}` : ''}`,
      route: `/tasks/${task.id}`,
    })
  }

  for (const team of store.teams as Team[]) {
    if (!fuzzyMatch(team.name, q)) continue
    list.push({
      key: `team-${team.id}`,
      category: '团队',
      title: team.name,
      sub: `${team.memberCount} 名成员`,
      route: `/teams/${team.id}`,
    })
  }

  for (const item of store.notifications as Notification[]) {
    if (!fuzzyMatch(`${item.title} ${item.content}`, q)) continue
    const intent = notificationNavigationIntent(item)
    if (intent.kind !== 'route') continue
    list.push({
      key: `notification-${item.id}`,
      category: '通知',
      title: item.title,
      sub: item.content.slice(0, 30),
      route: intent.targetRoute,
      notificationId: item.id,
    })
  }

  for (const ticket of tickets.value) {
    if (!fuzzyMatch(ticket.title, q)) continue
    list.push({
      key: `ticket-${ticket.id}`,
      category: '工单',
      title: ticket.title,
      sub: ticketStatusLabel(ticket.status),
      route: `/tickets/${ticket.id}`,
    })
  }

  return list.slice(0, MAX_RESULTS)
})

async function loadTickets() {
  try {
    const data = await store.request<{ items?: TicketListItem[]; list?: TicketListItem[] }>('/tickets?view=mine&size=20')
    tickets.value = data.items || data.list || []
  } catch {
    // 工单模块关闭或不可用时静默跳过该类别
    tickets.value = []
  }
}

function move(delta: number) {
  const count = results.value.length
  if (!count) return
  activeIndex.value = (activeIndex.value + delta + count) % count
}

async function openResult(result: LauncherResult) {
  if (result.notificationId) void store.readNotification(result.notificationId)
  emit('close')
  await router.push(result.route)
}

function handleKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') return emit('close')
  if (event.key === 'ArrowDown') { event.preventDefault(); move(1) }
  else if (event.key === 'ArrowUp') { event.preventDefault(); move(-1) }
  else if (event.key === 'Enter' && results.value[activeIndex.value]) {
    event.preventDefault()
    void openResult(results.value[activeIndex.value])
  }
}

onMounted(async () => {
  activeIndex.value = 0
  if (!store.today) void store.loadAll()
  void loadTickets()
  document.addEventListener('keydown', handleKeydown)
  await nextTick()
  inputRef.value?.focus()
})

onBeforeUnmount(() => document.removeEventListener('keydown', handleKeydown))
</script>

<template>
  <div class="launcher-backdrop" @click.self="emit('close')">
    <div class="launcher-panel" role="dialog" aria-label="全局搜索">
      <div class="launcher-input-row">
        <Search :size="16" />
        <input
          ref="inputRef"
          v-model="query"
          type="text"
          placeholder="搜索日程、团队任务、团队、通知、工单…"
          @input="activeIndex = 0"
        />
        <kbd>Esc</kbd>
      </div>
      <p v-if="query.trim() && !results.length" class="launcher-empty">没有匹配的结果</p>
      <ul v-else class="launcher-results">
        <li v-for="(result, index) in results" :key="result.key">
          <button
            type="button"
            :class="['launcher-item', { active: index === activeIndex }]"
            @mouseenter="activeIndex = index"
            @click="openResult(result)"
          >
            <span class="launcher-category">{{ result.category }}</span>
            <span class="launcher-title">{{ result.title }}</span>
            <span class="launcher-sub">{{ result.sub }}</span>
          </button>
        </li>
      </ul>
    </div>
  </div>
</template>

<style scoped>
.launcher-backdrop {
  position: fixed;
  inset: 0;
  z-index: 90;
  background: rgba(15, 23, 42, 0.35);
  display: flex;
  justify-content: center;
  padding-top: 12vh;
}
.launcher-panel {
  width: min(520px, calc(100vw - 48px));
  height: fit-content;
  max-height: 60vh;
  display: flex;
  flex-direction: column;
  background: var(--card-bg, #ffffff);
  color: var(--text-color, #1f2a2e);
  border-radius: 14px;
  box-shadow: 0 24px 64px rgba(15, 23, 42, 0.28);
  overflow: hidden;
}
.launcher-input-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 14px 16px;
  border-bottom: 1px solid var(--border-color, #e2e8ea);
}
.launcher-input-row input {
  flex: 1;
  border: 0;
  outline: 0;
  background: transparent;
  color: inherit;
  font-size: 15px;
}
.launcher-input-row kbd {
  font-size: 11px;
  padding: 2px 6px;
  border: 1px solid var(--border-color, #e2e8ea);
  border-radius: 5px;
  color: var(--muted-color, #6b7a80);
}
.launcher-results { list-style: none; margin: 0; padding: 8px; overflow-y: auto; }
.launcher-item {
  display: flex;
  align-items: baseline;
  gap: 10px;
  width: 100%;
  padding: 10px 12px;
  border: 0;
  border-radius: 10px;
  background: transparent;
  color: inherit;
  text-align: left;
  cursor: pointer;
}
.launcher-item.active { background: var(--hover-bg, rgba(14, 165, 164, 0.1)); }
.launcher-category {
  flex-shrink: 0;
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--brand-soft, rgba(14, 165, 164, 0.14));
  color: var(--brand, #0ea5a4);
}
.launcher-title { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.launcher-sub {
  margin-left: auto;
  flex-shrink: 0;
  font-size: 12px;
  color: var(--muted-color, #6b7a80);
}
.launcher-empty { margin: 24px; text-align: center; color: var(--muted-color, #6b7a80); }
</style>
