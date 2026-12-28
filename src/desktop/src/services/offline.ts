import { computed, ref } from 'vue'
import { setOfflineMutationHandler, setReachabilityListener, type OfflineMutationRequest } from '@web/api/http'
import { useAppStore } from '@web/stores/app'
import { getDisplayTimezone } from '@web/utils/helpers'
import { offlineCacheRead, offlineCacheWrite, runningInTauri } from './native'
import {
  matchOfflineQueueRule,
  offlineDraftDetail,
  offlineDraftLabel,
  offlineUserId,
  pickHydrationSnapshot,
  type OfflineSnapshotMap,
} from '../utils/offlineQueue'

export interface OfflineDraft {
  userId?: number
  id: string
  label: string
  detail: string
  method: string
  path: string
  body?: string
  createdAt: string
  conflict: boolean
  lastError: string
}

const MAX_DRAFTS = 50

/** 浏览器在线状态（navigator.onLine + online/offline 事件）。 */
export const online = ref(typeof navigator === 'undefined' ? true : navigator.onLine)
/** 后端可达性（由最近一次请求结果驱动，后端宕机时也会显示离线）。 */
export const reachable = ref(true)
const allDrafts = ref<OfflineDraft[]>([])
export const drafts = computed(() => {
  const userId = offlineUserId(useAppStore().token)
  return allDrafts.value.filter(draft => userId !== null && draft.userId === userId)
})
export const syncing = ref(false)
/** 离线模式 = 浏览器离线或后端不可达。 */
export const offlineMode = computed(() => !online.value || !reachable.value)
export const pendingCount = computed(() => drafts.value.length)

let snapshotMap: OfflineSnapshotMap = {}
let initialization: Promise<void> | null = null
let replayInFlight = false
let onSyncedCallback: (() => void) | null = null
let snapshotSaveTimer: ReturnType<typeof setTimeout> | undefined

function newDraftId() {
  return `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
}

async function persistDrafts() {
  const saved = await offlineCacheWrite('drafts', JSON.stringify(allDrafts.value))
  if (!saved) useAppStore().notify('离线草稿写入磁盘失败，请保留当前窗口并重试同步')
}

async function persistSnapshots() {
  await offlineCacheWrite('snapshots', JSON.stringify(snapshotMap))
}

function updateDraft(id: string, patch: Partial<OfflineDraft>) {
  allDrafts.value = allDrafts.value.map(item => (item.id === id ? { ...item, ...patch } : item))
}

/** http.ts 在网络失败时回调；返回 true 表示已入队（调用方按"离线已保存"提示）。 */
function handleOfflineMutation(mutation: OfflineMutationRequest): boolean {
  if (replayInFlight) return false
  const userId = offlineUserId(useAppStore().token)
  if (!userId) return false
  const rule = matchOfflineQueueRule(mutation.method, mutation.path)
  if (!rule) return false
  if (drafts.value.length >= MAX_DRAFTS) {
    useAppStore().notify('离线草稿已满，请先同步或清理草稿后再保存')
    return false
  }
  allDrafts.value = [...allDrafts.value, {
    userId,
    id: newDraftId(),
    label: offlineDraftLabel(rule, mutation.path),
    detail: offlineDraftDetail(mutation.body),
    method: mutation.method,
    path: mutation.path,
    body: mutation.body,
    createdAt: new Date().toISOString(),
    conflict: false,
    lastError: '',
  }]
  void persistDrafts()
  return true
}

function handleReachability(ok: boolean) {
  const was = reachable.value
  reachable.value = ok
  if (ok && !was) void replayDrafts()
}

/** 回放单条草稿。冲突时服务器为准，草稿保留为本地冲突副本等待手动处理。 */
async function replayDraft(draft: OfflineDraft): Promise<'done' | 'offline'> {
  const store = useAppStore()
  if (draft.userId !== offlineUserId(store.token)) return 'offline'
  replayInFlight = true
  try {
    await store.request(draft.path, { method: draft.method, body: draft.body })
    allDrafts.value = allDrafts.value.filter(item => item.id !== draft.id)
    await persistDrafts()
    return 'done'
  } catch (error: any) {
    if (error?.code === 'NETWORK_UNAVAILABLE' || error?.code === 'OFFLINE_QUEUED') {
      updateDraft(draft.id, { lastError: error?.message || '仍然离线' })
      return 'offline'
    }
    updateDraft(draft.id, { conflict: true, lastError: error?.message || '同步失败' })
    await persistDrafts()
    return 'done'
  } finally {
    replayInFlight = false
  }
}

/** 自动回放：跳过冲突草稿，遇到仍然离线即停止，至少成功一条后通知调用方刷新。 */
export async function replayDrafts() {
  if (syncing.value || !drafts.value.length || !runningInTauri) return
  syncing.value = true
  let syncedAny = false
  try {
    for (const draft of [...drafts.value]) {
      if (offlineUserId(useAppStore().token) !== draft.userId) return
      if (draft.conflict) continue
      const result = await replayDraft(draft)
      if (result === 'offline') break
      syncedAny = true
    }
  } finally {
    syncing.value = false
  }
  if (syncedAny) onSyncedCallback?.()
}

/** 手动重试（含冲突草稿）。 */
export async function retryDraft(id: string) {
  const draft = drafts.value.find(item => item.id === id)
  if (!draft || syncing.value) return
  syncing.value = true
  try {
    updateDraft(id, { conflict: false, lastError: '' })
    const result = await replayDraft({ ...draft, conflict: false, lastError: '' })
    if (result === 'done') onSyncedCallback?.()
  } finally {
    syncing.value = false
  }
}

export async function removeDraft(id: string) {
  if (syncing.value || !drafts.value.some(item => item.id === id)) return
  allDrafts.value = allDrafts.value.filter(item => item.id !== id)
  await persistDrafts()
}

/** 数据变化后防抖保存快照（today + 日程列表 + profile，按用户分桶）。 */
export function scheduleSnapshotSave() {
  if (!runningInTauri) return
  if (snapshotSaveTimer) clearTimeout(snapshotSaveTimer)
  snapshotSaveTimer = setTimeout(() => { void saveSnapshot() }, 4000)
}

async function saveSnapshot() {
  const store = useAppStore()
  const userId = store.profile?.id
  if (!userId || !store.today) return
  snapshotMap[String(userId)] = {
    userId,
    savedAt: new Date().toISOString(),
    profile: store.profile,
    today: store.today,
    schedules: store.schedules,
    sectionSummaries: store.sectionSummaries,
    scheduleStatusCounts: store.scheduleStatusCounts,
  }
  await persistSnapshots()
}

/**
 * 离线（或后端不可达）时用当天快照水合首页与日程，保证断网可读。
 * 已有会话数据时不覆盖；在线可达时不动作（网络数据优先）。
 */
export function hydrateSnapshotIfOffline(): boolean {
  if (!runningInTauri) return false
  if (online.value && reachable.value) return false
  const store = useAppStore()
  const hasSessionData = Boolean(store.today?.personalSchedules?.length || store.today?.teamTasks?.length)
  if (hasSessionData) return false
  const timezone = store.profile?.timezone || getDisplayTimezone()
  const snap = pickHydrationSnapshot(snapshotMap, timezone, Date.now(), offlineUserId(store.token))
  if (!snap) return false
  if (!store.profile && snap.profile) store.profile = snap.profile as any
  if (snap.today) store.today = snap.today as any
  store.schedules = (snap.schedules || []) as any
  store.sectionSummaries = (snap.sectionSummaries || []) as any
  store.scheduleStatusCounts = (snap.scheduleStatusCounts || {}) as any
  return true
}

export function setOfflineSyncedCallback(callback: (() => void) | null) {
  onSyncedCallback = callback
}

/** 幂等初始化：注册 http 钩子与在线事件，加载本地草稿与快照；在线且有积压时后台回放。 */
export function initializeOffline(): Promise<void> {
  if (!runningInTauri) return Promise.resolve()
  initialization ??= loadOfflineState()
  return initialization
}

async function loadOfflineState() {
  setOfflineMutationHandler(handleOfflineMutation)
  setReachabilityListener(handleReachability)
  window.addEventListener('online', () => {
    online.value = true
    void replayDrafts()
  })
  window.addEventListener('offline', () => { online.value = false })
  try {
    const raw = await offlineCacheRead('drafts')
    const loaded: OfflineDraft[] = raw ? JSON.parse(raw) : []
    // 保留加载期间新入队的草稿（极端时序下不丢数据）
    allDrafts.value = [...(Array.isArray(loaded) ? loaded : []), ...allDrafts.value]
  } catch {
    // 损坏的草稿文件不影响启动
  }
  try {
    const raw = await offlineCacheRead('snapshots')
    if (raw) snapshotMap = JSON.parse(raw) as OfflineSnapshotMap
  } catch {
    snapshotMap = {}
  }
  if (online.value && reachable.value && drafts.value.length) void replayDrafts()
}
