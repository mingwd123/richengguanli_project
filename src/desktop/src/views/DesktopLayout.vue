<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Bell, CloudOff, Moon, Plus, RefreshCw, Sun } from 'lucide-vue-next'
import { emitTo } from '@tauri-apps/api/event'
import SideNav from '@web/components/SideNav.vue'
import { useAppStore } from '@web/stores/app'
import { useTeamsStore } from '@web/stores/teams'
import { useTicketsStore } from '@web/stores/tickets'
import type { Notification } from '@web/types'
import { countdown, getDisplayTimezone, isOverdue, primaryTime } from '@web/utils/helpers'
import {
  listenClipboardSchedule,
  listenForDesktopNavigation,
  listenTrayCompleteTodo,
  listenTrayFocusCommand,
  nativeNotificationGranted,
  readClipboardText,
  runningInTauri,
  sendNativeNotification,
  setPendingSurveyTray,
  updateBadge,
  updateTrayTodos,
  type TrayTodoPayload,
} from '../services/native'
import { execution } from '@web/utils/execution'
import { logRound } from '@web/utils/catDiary'
import CatHouse from '@web/components/CatHouse.vue'
import PlanningAssistant from '@web/components/PlanningAssistant.vue'
import { usePetBridge } from '../services/catPet'
import { useDesktopShell } from '../stores/desktopShell'
import { useFocus } from '../stores/focus'
import {
  hydrateSnapshotIfOffline,
  initializeOffline,
  offlineMode,
  pendingCount,
  scheduleSnapshotSave,
  setOfflineSyncedCallback,
  syncing as offlineSyncing,
} from '../services/offline'
import DesktopQuickTimeline from '../components/DesktopQuickTimeline.vue'
import DesktopSearchLauncher from '../components/DesktopSearchLauncher.vue'
import DesktopOfflineDrafts from '../components/DesktopOfflineDrafts.vue'
import type { DesktopNavigationIntent, StoredNotificationNavigation } from '../utils/desktopNavigation'

const route = useRoute()
const router = useRouter()
const store = useAppStore()
const teamsStore = useTeamsStore()
const ticketsStore = useTicketsStore()
const shell = useDesktopShell()
const focus = useFocus()
const petHouse=ref<InstanceType<typeof CatHouse>>()
const petPlanner=ref<InstanceType<typeof PlanningAssistant>>()
const petPose=usePetBridge(()=>petHouse.value?.open(),()=>{void petPlanner.value?.open()})
watch(()=>route.fullPath,()=>{
  if(route.path==='/community' && route.query.diary==='1' && shell.quickTimeline.value)void shell.setQuickTimeline(false)
})
watch(() => store.profile?.id, id => focus.setOwner(id,id?(kind,end,minutes,task,start)=>{
  logRound(id,store.request,kind,end,minutes)
  if(kind==='focus' && task && start)execution(id,task,store.request).enqueue([{startedAt:start,minutes}])
}:undefined), { immediate: true })
onUnmounted(() => focus.setOwner(undefined))
const SHOWN_NATIVE_IDS_KEY = 'dayliane_desktop_notice_ids'
let notificationTimer: ReturnType<typeof setInterval> | undefined
let trayTodosTimer: ReturnType<typeof setInterval> | undefined
let stopDesktopNavigation: (() => void | Promise<void>) | undefined
let stopTrayComplete: (() => void | Promise<void>) | undefined
let stopTrayFocus: (() => void | Promise<void>) | undefined
let stopClipboardSchedule: (() => void | Promise<void>) | undefined
let stopStoreSubscribe: (() => void) | undefined
let refreshPromise: Promise<void> | null = null

const draftsOpen = ref(false)
const offlineChipVisible = computed(() => offlineMode.value || pendingCount.value > 0)
const offlineChipText = computed(() => {
  if (offlineSyncing.value) return '同步中…'
  if (offlineMode.value) return pendingCount.value ? `离线 · ${pendingCount.value} 条待同步` : '离线模式'
  return `${pendingCount.value} 条待同步`
})

const routeMeta = computed(() => {
  const map: Record<string, { title: string; description: string }> = {
    '/': { title: '今日概览', description: '把注意力留给真正重要的事' },
    '/calendar': { title: '日历', description: '按时间查看个人与团队安排' },
    '/schedules': { title: '个人日程', description: '整理待办、事件与时间段任务' },
    '/teams': { title: '团队', description: '查看成员、权限和协作空间' },
    '/tasks': { title: '团队任务', description: '跟进指派、截止时间与执行状态' },
    '/notifications': { title: '通知', description: '集中处理提醒和团队动态' },
    '/fatigue/survey': { title: '疲劳调查', description: '记录今天的实际疲劳感受' },
    '/fatigue/report': { title: '回顾', description: '查看疲劳趋势与历史记录' },
    '/community': { title: '社区', description: '交流经验，把合适的计划加入自己的日程' },
    '/tickets': { title: '问题反馈', description: '查看和跟进反馈工单' },
    '/reminders': { title: '提醒记录', description: '查看待发送与历史提醒' },
    '/profile': { title: '个人中心', description: '管理偏好、模块和账号信息' },
    '/profile/settings': { title: '个人设置', description: '更新资料、安全与时区' },
    '/profile/settings/calendar-subscription': { title: '日历订阅', description: '将日程同步到日历应用' },
    '/profile/notifications': { title: '通知设置', description: '选择需要接收的消息' },
    '/profile/fatigue': { title: '疲劳评估设置', description: '管理负荷模型、调查与历史' },
  }
  if (map[route.path]) return map[route.path]
  if (route.path.startsWith('/schedules/')) return { title: '日程详情', description: '查看和调整日程信息' }
  if (route.path.startsWith('/teams/')) return { title: '团队详情', description: '管理成员和团队任务' }
  if (route.path.startsWith('/tasks/')) return { title: '任务详情', description: '跟进任务进展与执行记录' }
  if (route.path.startsWith('/tickets/')) return { title: '工单详情', description: '查看反馈内容与处理进展' }
  return map['/']
})

const dateLabel = computed(() => new Intl.DateTimeFormat('zh-CN', {
  timeZone: store.profile?.timezone || getDisplayTimezone(),
  month: 'long',
  day: 'numeric',
  weekday: 'long',
}).format(new Date()))

function openCreateSchedule() {
  store.openScheduleModal()
  if (route.path !== '/schedules') router.push('/schedules')
}

async function deliverNativeNotifications(items: Notification[]) {
  if (!shell.nativeNotificationsEnabled.value || !(await nativeNotificationGranted())) return
  // 专注（工作段）期间抑制提醒类原生通知，避免被打断；专注自身的阶段提示走独立通道
  if (focus.running.value && focus.phase.value === 'work' && focus.suppressNotifications.value) return
  let shownIds: Set<number>
  try {
    shownIds = new Set(JSON.parse(localStorage.getItem(SHOWN_NATIVE_IDS_KEY) || '[]') as number[])
  } catch {
    shownIds = new Set()
  }
  for (const item of items.filter(item => item.type !== 'community' && !item.isRead && !shownIds.has(item.id))) {
    try {
      if (await sendNativeNotification(item)) shownIds.add(item.id)
    } catch {
      // Native delivery is supplementary; the in-app notification remains available.
    }
  }
  localStorage.setItem(SHOWN_NATIVE_IDS_KEY, JSON.stringify([...shownIds].slice(-200)))
}

async function pollNotifications() {
  await store.pollNotifications()
  await deliverNativeNotifications(store.notifications)
}

async function refreshDesktopState() {
  if (refreshPromise) return refreshPromise
  refreshPromise = (async () => {
    await Promise.allSettled([store.loadAll(), pollNotifications(), store.loadFatigueSurveyToday()])
    await setPendingSurveyTray(Boolean(store.fatigueSurveyToday?.pending))
    syncTrayTodos()
    syncBadge()
    shell.requestQuickRefresh()
  })().finally(() => {
    refreshPromise = null
    // 后端不可达且本地无数据时，回退到当天快照渲染
    hydrateSnapshotIfOffline()
  })
  return refreshPromise
}

async function handleDesktopNavigation(intent: DesktopNavigationIntent) {
  const storedIntent = intent as StoredNotificationNavigation
  if (storedIntent.userId && storedIntent.userId !== store.profile?.id) return
  if ('notificationId' in intent && intent.notificationId) void store.readNotification(intent.notificationId)

  if (intent.kind === 'refresh') {
    await refreshDesktopState()
    return
  }
  if (intent.kind === 'quick-timeline') {
    shell.requestQuickTarget({ kind: 'timeline' })
    await shell.setQuickTimeline(true)
    return
  }
  if (intent.kind === 'search-launcher') {
    const switched = await shell.setQuickTimeline(false)
    if (switched === false) return
    shell.openSearchLauncher()
    return
  }
  if (intent.kind === 'fatigue-survey') {
    shell.requestQuickTarget({ kind: 'fatigue-survey', localDate: intent.localDate })
    await shell.setQuickTimeline(true)
    return
  }

  const switched = await shell.setQuickTimeline(false)
  if (switched === false) return
  if (intent.kind === 'route') await router.push(intent.targetRoute)
  else if (intent.targetRoute) await router.push(intent.targetRoute)
}

function refreshNavigationSettings(force = false) {
  void teamsStore.loadSettings(force)
  void ticketsStore.loadSettings(force)
}

function handleVisibilityChange() {
  if (document.visibilityState !== 'visible') return
  refreshNavigationSettings()
  refreshDesktopState()
}

function handleOnline() {
  refreshNavigationSettings(true)
  refreshDesktopState()
}

function handleNotificationButton() {
  router.push('/notifications')
}

/** 最近待办（后端已物化重复实例），按主时间升序，供托盘倒计时与快速完成/专注。 */
function buildTrayTodos(): TrayTodoPayload[] {
  const schedules = (store.today?.personalSchedules || [])
    .filter(item => item.status === 'pending')
    .map(item => ({
      id: item.id,
      kind: 'schedule' as const,
      title: item.title,
      time: primaryTime(item),
      timeType: item.timeType,
      overdue: isOverdue(item),
    }))
  const tasks = (store.today?.teamTasks || [])
    .filter(task => task.assignStatus !== 'completed' && task.status !== 'completed' && task.status !== 'cancelled')
    .map(task => ({
      id: task.id,
      kind: 'team_task' as const,
      title: task.title,
      time: primaryTime(task),
      timeType: undefined,
      overdue: false,
    }))
  return [...schedules, ...tasks]
    .sort((a, b) => a.time.localeCompare(b.time))
    .slice(0, 3)
    .map(item => ({
      id: item.id,
      kind: item.kind,
      title: item.title,
      countdown: countdown(item.time, item.timeType),
    }))
}

function syncTrayTodos() {
  void updateTrayTodos(buildTrayTodos())
}

/** 角标：未读通知数 + 今日逾期日程数（托盘 tooltip，支持的平台叠加任务栏角标）。 */
function syncBadge() {
  const unread = store.today?.unreadNotificationCount || 0
  const overdue = (store.today?.personalSchedules || [])
    .filter(item => item.status === 'pending' && isOverdue(item)).length
  void updateBadge(unread, overdue)
}

watch(() => store.today, () => {
  syncTrayTodos()
  syncBadge()
  if (runningInTauri) void emitTo('mini-todos', 'desktop:today-updated').catch(() => {})
}, { deep: true })

/** 托盘“从剪贴板记日程”：读取剪贴板文本并预填到快速录入。 */
async function handleClipboardSchedule() {
  const text = (await readClipboardText()).trim()
  if (!text) return
  shell.requestClipboardSchedule(text)
  await shell.setQuickTimeline(true)
}

async function handleTrayCompleteTodo(payload: { kind: 'schedule' | 'team_task'; id: number }) {
  if (payload.kind === 'schedule') {
    await store.setScheduleStatus({ id: payload.id }, 'complete')
  } else {
    const task = (store.today?.teamTasks || []).find(item => item.id === payload.id)
    if (task) await store.completeTeamTask(task)
  }
  syncTrayTodos()
  syncBadge()
}

function handleTrayFocusCommand(payload: { action: 'start' | 'toggle' | 'stop'; kind?: 'schedule' | 'team_task'; id?: number }) {
  if (payload.action === 'toggle') return focus.toggle()
  if (payload.action === 'stop') return focus.stop()
  const todo = buildTrayTodos().find(item => item.kind === payload.kind && item.id === payload.id)
  if (todo) focus.start({ kind: todo.kind, id: todo.id, title: todo.title })
}

onMounted(async () => {
  refreshNavigationSettings(true)
  document.addEventListener('visibilitychange', handleVisibilityChange)
  window.addEventListener('online', handleOnline)
  // 离线支持：先初始化（幂等），离线冷启动时用当天快照水合，再进入常规刷新
  await initializeOffline()
  hydrateSnapshotIfOffline()
  setOfflineSyncedCallback(() => refreshDesktopState())
  stopStoreSubscribe = store.$subscribe(() => scheduleSnapshotSave())
  stopDesktopNavigation = await listenForDesktopNavigation(handleDesktopNavigation)
  stopTrayComplete = await listenTrayCompleteTodo(payload => void handleTrayCompleteTodo(payload))
  stopTrayFocus = await listenTrayFocusCommand(handleTrayFocusCommand)
  stopClipboardSchedule = await listenClipboardSchedule(() => void handleClipboardSchedule())
  refreshDesktopState()
  notificationTimer = setInterval(refreshDesktopState, 45_000)
  syncTrayTodos()
  syncBadge()
  // 倒计时文案随时间变化，每 60s 用当前数据重算（不发网络请求）
  trayTodosTimer = setInterval(syncTrayTodos, 60_000)
})

onUnmounted(() => {
  if (notificationTimer) clearInterval(notificationTimer)
  if (trayTodosTimer) clearInterval(trayTodosTimer)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  window.removeEventListener('online', handleOnline)
  void stopDesktopNavigation?.()
  void stopTrayComplete?.()
  void stopTrayFocus?.()
  void stopClipboardSchedule?.()
  stopStoreSubscribe?.()
  setOfflineSyncedCallback(null)
  void setPendingSurveyTray(false)
  void updateTrayTodos([])
  void updateBadge(0, 0)
})
</script>

<template>
  <main :class="['app-frame', 'desktop-app-frame', { 'desktop-quick-layout': shell.quickTimeline.value }]">
    <template v-if="store.profile && runningInTauri">
      <CatHouse ref="petHouse" bare :uid="store.profile.id" :request="store.request" :zone="store.profile.timezone||getDisplayTimezone()" :pose="petPose"/>
      <PlanningAssistant ref="petPlanner" bare :request="store.request" @updated="refreshDesktopState"/>
    </template>
    <DesktopSearchLauncher v-if="shell.searchLauncherOpen.value" @close="shell.closeSearchLauncher" />
    <DesktopOfflineDrafts v-if="draftsOpen" @close="draftsOpen = false" />
    <DesktopQuickTimeline v-if="shell.quickTimeline.value" />
    <template v-else>
      <SideNav />
      <section class="main-area desktop-main-area">
      <header class="page-topbar">
        <div class="page-heading">
          <p class="topbar-date">{{ dateLabel }}</p>
          <div class="title-line">
            <h1>{{ routeMeta.title }}</h1>
            <span class="title-description">{{ routeMeta.description }}</span>
          </div>
        </div>
        <div class="top-actions">
          <button
            v-if="offlineChipVisible"
            :class="['icon-button', 'desktop-offline-chip', { 'is-offline': offlineMode }]"
            :title="offlineMode ? '离线模式：查看草稿队列' : '查看待同步草稿'"
            @click="draftsOpen = true"
          >
            <CloudOff :size="18" />
            <span class="desktop-offline-chip-text">{{ offlineChipText }}</span>
          </button>
          <button class="icon-button" :title="store.theme === 'dark' ? '切换到日间模式' : '切换到夜间模式'" @click="shell.toggleThemeManual">
            <Sun v-if="store.theme === 'dark'" :size="18" />
            <Moon v-else :size="18" />
          </button>
          <button class="icon-button notification-button" title="通知" @click="handleNotificationButton">
            <Bell :size="18" />
            <span v-if="store.today.unreadNotificationCount" class="action-badge">{{ Math.min(store.today.unreadNotificationCount, 99) }}</span>
          </button>
          <button class="icon-button" title="刷新数据" :disabled="store.loading" @click="store.loadAll">
            <RefreshCw :class="{ spinning: store.loading }" :size="18" />
          </button>
          <button class="primary create-button" aria-label="新建日程" title="新建日程" @click="openCreateSchedule">
            <Plus :size="17" /><span>新建日程</span>
          </button>
        </div>
      </header>
      <router-view v-slot="{ Component }">
        <transition name="page-fade" mode="out-in">
          <component :is="Component" :key="route.path" />
        </transition>
      </router-view>
      </section>
    </template>
    <div v-if="store.toast" class="toast">{{ store.toast }}</div>
  </main>
</template>
