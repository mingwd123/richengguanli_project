import { describe, expect, it } from 'vitest'
import {
  matchOfflineQueueRule,
  offlineDraftDetail,
  offlineDraftLabel,
  offlineUserId,
  pickHydrationSnapshot,
  type OfflineSnapshotMap,
} from './offlineQueue'

describe('offline draft queue rules', () => {
  it('queues schedule create / update / status mutations', () => {
    expect(matchOfflineQueueRule('POST', '/schedules')?.label).toBe('创建日程')
    expect(matchOfflineQueueRule('PUT', '/schedules/42')?.label).toBe('编辑日程')
    expect(matchOfflineQueueRule('PUT', '/schedules/42/complete')?.label).toBe('日程操作')
  })

  it('rejects reads and non-whitelisted mutations', () => {
    expect(matchOfflineQueueRule('GET', '/schedules')).toBeNull()
    expect(matchOfflineQueueRule('POST', '/auth/login')).toBeNull()
    expect(matchOfflineQueueRule('POST', '/team-tasks')).toBeNull()
    expect(matchOfflineQueueRule('DELETE', '/schedules/1')).toBeNull()
    expect(matchOfflineQueueRule('POST', '/schedules/1/progress')).toBeNull()
  })

  it('builds readable labels and details', () => {
    const cancelRule = matchOfflineQueueRule('PUT', '/schedules/7/cancel')
    expect(cancelRule && offlineDraftLabel(cancelRule, '/schedules/7/cancel')).toBe('取消日程')
    const completeRule = matchOfflineQueueRule('PUT', '/schedules/7/complete')
    expect(completeRule && offlineDraftLabel(completeRule, '/schedules/7/complete')).toBe('完成日程')
    expect(offlineDraftDetail('{"title":"写周报"}')).toBe('写周报')
    expect(offlineDraftDetail('not-json')).toBe('')
    expect(offlineDraftDetail()).toBe('')
  })
})

describe('hydration snapshot pick', () => {
  const timezone = 'Asia/Shanghai'
  const base = { profile: null, today: null, schedules: [], sectionSummaries: [], scheduleStatusCounts: {} }
  const now = Date.parse('2026-10-16T08:00:00+08:00')

  it('only picks the current user snapshot', () => {
    const map: OfflineSnapshotMap = {
      '1': { ...base, userId: 1, savedAt: '2026-10-15T23:30:00+08:00' },
      '2': { ...base, userId: 2, savedAt: '2026-10-16T07:00:00+08:00' },
      '3': { ...base, userId: 3, savedAt: '2026-10-16T06:00:00+08:00' },
    }
    expect(pickHydrationSnapshot(map, timezone, now, 3)?.userId).toBe(3)
    expect(pickHydrationSnapshot(map, timezone, now, 1)).toBeNull()
    expect(pickHydrationSnapshot(map, timezone, now)).toBeNull()
  })

  it('rejects snapshots from another day to avoid stale materialized instances', () => {
    const map: OfflineSnapshotMap = {
      '1': { ...base, userId: 1, savedAt: '2026-10-15T23:59:00+08:00' },
    }
    expect(pickHydrationSnapshot(map, timezone, now, 1)).toBeNull()
  })

  it('treats UTC-midnight boundary by user timezone', () => {
    // UTC 16:30 = 北京时间次日 00:30，应算"当天"
    const map: OfflineSnapshotMap = {
      '1': { ...base, userId: 1, savedAt: '2026-10-15T16:30:00.000Z' },
    }
    expect(pickHydrationSnapshot(map, timezone, now, 1)?.userId).toBe(1)
  })

  it('handles empty or broken maps', () => {
    expect(pickHydrationSnapshot({}, timezone, now, 1)).toBeNull()
    expect(pickHydrationSnapshot(null as unknown as OfflineSnapshotMap, timezone, now, 1)).toBeNull()
  })
})

describe('offline cache account identity', () => {
  const token = (sub: unknown) => `header.${btoa(JSON.stringify({ sub }))}.signature`

  it('reads the account identifier from an existing session', () => {
    expect(offlineUserId(token('42'))).toBe(42)
    expect(offlineUserId(token('9223372036854775807'))).toBeNull()
  })

  it('rejects missing, malformed and invalid account identifiers', () => {
    for (const value of ['', 'invalid', token(null), token(-1), token(1.5), token('abc')]) {
      expect(offlineUserId(value)).toBeNull()
    }
  })
})
