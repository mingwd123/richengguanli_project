<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useAppStore } from '@web/stores/app'
import { formatTime, isOverdue, primaryTime } from '@web/utils/helpers'
import type { MyTask, Schedule } from '@web/types'
import { miniTodosNavigate, startWindowDrag } from '../services/native'
import { useDesktopShell } from '../stores/desktopShell'
import { listen } from '@tauri-apps/api/event'

const store = useAppStore()
const shell = useDesktopShell()
const loading = ref(false)
let timer: ReturnType<typeof setInterval> | null = null
let stopRefresh: (() => void) | undefined
let disposed = false

const MAX_ITEMS = 6

// 与首页今日待办同源：直接读取 store.today（/home/today，重复实例已由后端物化）
const pendingSchedules = computed<Schedule[]>(() =>
  (store.today?.personalSchedules || []).filter(item => item.status === 'pending'),
)
const pendingTasks = computed<MyTask[]>(() =>
  (store.today?.teamTasks || []).filter(task =>
    task.assignStatus !== 'completed' && task.status !== 'completed' && task.status !== 'cancelled'),
)
const totalCount = computed(() => pendingSchedules.value.length + pendingTasks.value.length)

const displayItems = computed(() => {
  const schedules = pendingSchedules.value.map(item => ({
    key: `s-${item.id}-${item.occurrenceDate || ''}`,
    title: item.title,
    time: primaryTime(item),
    overdue: isOverdue(item),
    route: `/schedules/${item.id}`,
  }))
  const tasks = pendingTasks.value.map(task => ({
    key: `t-${task.id}`,
    title: task.title,
    time: primaryTime(task),
    overdue: false,
    route: `/tasks/${task.id}`,
  }))
  return [...schedules, ...tasks]
    .sort((a, b) => a.time.localeCompare(b.time))
    .slice(0, MAX_ITEMS)
})

async function refresh() {
  if (!store.loggedIn || loading.value) return
  loading.value = true
  try {
    await store.loadAll()
  } finally {
    loading.value = false
  }
}

function openItem(route: string) {
  void miniTodosNavigate(route)
}

function openQuickTimeline() {
  void miniTodosNavigate('quick-timeline')
}

async function closeMini() {
  await shell.setMiniTodos(false)
}

// 主题与主窗口一致：直接读取共享 localStorage 的主题值
function applyTheme() {
  const theme = localStorage.getItem('dayliane_theme') || 'light'
  document.documentElement.dataset.theme = theme
  document.documentElement.style.setProperty('--desktop-opacity-ratio',
    String(Math.min(100, Math.max(78, Number(localStorage.getItem('dayliane_desktop_opacity')) || 96)) / 100))
}

function handleStorage(event: StorageEvent) {
  applyTheme()
  if (event.key === 'dayliane_token') {
    // Each WebView owns its Pinia store while localStorage is shared.
    store.token = event.newValue || ''
    store.refreshToken = localStorage.getItem('dayliane_refresh_token') || ''
    store.today = {
      personalSchedules: [],
      teamTasks: [],
      unreadNotificationCount: 0,
      groups: [],
      fatigue: null,
      hiddenAssignedTaskCount: 0,
      hiddenCreatedTaskCount: 0,
    }
    void refresh()
  }
}

onMounted(async () => {
  applyTheme()
  void refresh()
  timer = setInterval(refresh, 60_000)
  document.addEventListener('visibilitychange', onVisible)
  window.addEventListener('storage', handleStorage)
  const unlisten = await listen('desktop:today-updated', () => void refresh())
  if (disposed) unlisten()
  else stopRefresh = unlisten
})

function onVisible() {
  if (!document.hidden) {
    applyTheme()
    void refresh()
  }
}

onBeforeUnmount(() => {
  disposed = true
  if (timer) clearInterval(timer)
  document.removeEventListener('visibilitychange', onVisible)
  window.removeEventListener('storage', handleStorage)
  stopRefresh?.()
})
</script>

<template>
  <div class="mini-todos">
    <header class="mini-header" data-tauri-drag-region @mousedown.self="startWindowDrag">
      <span class="mini-title" data-tauri-drag-region>今日待办 · {{ totalCount }}</span>
      <span class="mini-actions">
        <button class="mini-icon-button" type="button" title="刷新" :disabled="loading" @click="refresh">⟳</button>
        <button class="mini-icon-button" type="button" title="新建" @click="openQuickTimeline">＋</button>
        <button class="mini-icon-button" type="button" title="关闭" @click="closeMini">×</button>
      </span>
    </header>

    <p v-if="!store.loggedIn" class="mini-empty">请先登录主窗口</p>
    <p v-else-if="!loading && !displayItems.length" class="mini-empty">今日暂无待办</p>
    <ul v-else class="mini-list">
      <li v-for="item in displayItems" :key="item.key">
        <button class="mini-item" type="button" @click="openItem(item.route)">
          <span class="mini-item-time" :class="{ overdue: item.overdue }">
            {{ item.time ? formatTime(item.time) : '全天' }}
          </span>
          <span class="mini-item-title">{{ item.title }}</span>
        </button>
      </li>
      <li v-if="totalCount > displayItems.length" class="mini-more">
        还有 {{ totalCount - displayItems.length }} 条，点击条目在主窗口查看
      </li>
    </ul>
  </div>
</template>

<style scoped>
.mini-todos {
  display: flex;
  flex-direction: column;
  height: 100vh;
  background: var(--surface, #ffffff);
  color: var(--text, #1f2a2e);
  opacity: var(--desktop-opacity-ratio, .96);
  font-size: 13px;
  user-select: none;
  overflow: hidden;
}
.mini-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 8px 10px;
  border-bottom: 1px solid var(--border-color, #e2e8ea);
  cursor: move;
}
.mini-title { font-weight: 600; }
.mini-actions { display: flex; gap: 4px; }
.mini-icon-button {
  width: 26px;
  height: 26px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: inherit;
  font-size: 14px;
  cursor: pointer;
}
.mini-icon-button:hover { background: var(--hover-bg, rgba(0, 0, 0, 0.06)); }
.mini-list { list-style: none; margin: 0; padding: 6px; overflow-y: auto; flex: 1; }
.mini-item {
  display: flex;
  gap: 8px;
  width: 100%;
  padding: 8px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: inherit;
  text-align: left;
  cursor: pointer;
  align-items: baseline;
}
.mini-item:hover { background: var(--hover-bg, rgba(0, 0, 0, 0.06)); }
.mini-item-time { flex-shrink: 0; font-variant-numeric: tabular-nums; color: var(--muted-color, #6b7a80); }
.mini-item-time.overdue { color: #e0655f; font-weight: 600; }
.mini-item-title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.mini-empty { margin: 24px 12px; text-align: center; color: var(--muted-color, #6b7a80); }
.mini-more { padding: 6px 10px; color: var(--muted-color, #6b7a80); }
</style>
