import { dateKeyInTimezone } from '@web/utils/helpers'

export interface OfflineQueueRule {
  method: string
  pattern: RegExp
  label: string
}

/** 离线可排队的小范围白名单：仅个人日程的创建 / 编辑 / 状态操作。 */
const OFFLINE_QUEUE_RULES: OfflineQueueRule[] = [
  { method: 'POST', pattern: /^\/schedules$/, label: '创建日程' },
  { method: 'PUT', pattern: /^\/schedules\/\d+$/, label: '编辑日程' },
  { method: 'PUT', pattern: /^\/schedules\/\d+\/[a-z]+$/, label: '日程操作' },
]

const SCHEDULE_ACTION_LABELS: Record<string, string> = {
  complete: '完成日程',
  cancel: '取消日程',
  reopen: '重新打开日程',
}

export function matchOfflineQueueRule(method: string, path: string): OfflineQueueRule | null {
  const upper = method.toUpperCase()
  return OFFLINE_QUEUE_RULES.find(rule => rule.method === upper && rule.pattern.test(path)) || null
}

export function offlineDraftLabel(rule: OfflineQueueRule, path: string): string {
  if (rule.label !== '日程操作') return rule.label
  const action = path.split('/').pop() || ''
  return SCHEDULE_ACTION_LABELS[action] || '日程操作'
}

/** 从请求体中提取标题作为草稿摘要；没有标题则留空。 */
export function offlineDraftDetail(body?: string): string {
  if (!body) return ''
  try {
    const parsed = JSON.parse(body)
    return typeof parsed?.title === 'string' ? parsed.title.trim() : ''
  } catch {
    return ''
  }
}

export interface OfflineSnapshot {
  userId: number
  savedAt: string
  profile: unknown
  today: unknown
  schedules: unknown[]
  sectionSummaries: unknown[]
  scheduleStatusCounts: Record<string, number>
}

export type OfflineSnapshotMap = Record<string, OfflineSnapshot>

/** Used only to partition local caches. Server requests still validate the token. */
export function offlineUserId(token: string): number | null {
  try {
    const encoded = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')
    const payload = JSON.parse(atob(encoded.padEnd(Math.ceil(encoded.length / 4) * 4, '=')))
    const userId = Number(payload.sub)
    return Number.isSafeInteger(userId) && userId > 0 ? userId : null
  } catch {
    return null
  }
}

/**
 * 选取可水合的快照：仅用户时区"当天"快照可用，多份时取最新。
 * 重复日程物化实例只做短期缓存——隔天快照直接弃用，恢复在线后强制走网络刷新。
 */
export function pickHydrationSnapshot(
  map: OfflineSnapshotMap,
  timezone: string,
  now = Date.now(),
  userId?: number | null,
): OfflineSnapshot | null {
  if (!userId) return null
  const todayKey = dateKeyInTimezone(now, timezone)
  const candidates = Object.values(map || {})
    .filter(snap => snap && snap.userId === userId && typeof snap.savedAt === 'string'
      && !Number.isNaN(Date.parse(snap.savedAt))
      && dateKeyInTimezone(Date.parse(snap.savedAt), timezone) === todayKey)
    .sort((a, b) => Date.parse(b.savedAt) - Date.parse(a.savedAt))
  return candidates[0] || null
}
