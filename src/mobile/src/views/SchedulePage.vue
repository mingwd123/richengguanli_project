<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import ActionSheet, { type ActionSheetItem } from '@/components/ActionSheet.vue'
import { useLongPress } from '@/utils/longPress'
import type { CalendarDay, MyTask, PageResult, Schedule, ScheduleListResult, UserProfile } from '@web/types'
import {
  countdown,
  dateKeyInTimezone,
  describeRrule,
  formatTime,
  isOverdue,
  occursOnDate,
  primaryTime,
  setDisplayTimezone,
  timeTypeLabel,
  urgency,
} from '@web/utils/helpers'

const router = useRouter()
const auth = useAuthStore()
const toast = useToast()
const actingId = ref<number | null>(null)

/* ---------- 长按操作面板（替代桌面右键菜单） ---------- */
const sheetOpen = ref(false)
const sheetTarget = ref<Schedule | null>(null)
const { onTouchStart, onTouchMove, onTouchEnd, onTouchCancel } = useLongPress(() => {
  if (longPressItem) openSheet(longPressItem)
})
let longPressItem: Schedule | null = null

function bindLongPress(item: Schedule) {
  return {
    onTouchstart: (e: TouchEvent) => { longPressItem = item; onTouchStart(e) },
    onTouchmove: onTouchMove,
    onTouchend: onTouchEnd,
    onTouchcancel: onTouchCancel,
  }
}

function openSheet(item: Schedule) {
  sheetTarget.value = item
  sheetOpen.value = true
}

const sheetItems = computed<ActionSheetItem[]>(() => {
  const item = sheetTarget.value
  if (!item) return []
  const list: ActionSheetItem[] = [
    { label: '编辑', handler: () => router.push({ name: 'ScheduleEdit', params: { id: item.id } }) },
  ]
  if (item.status === 'pending') {
    list.unshift({ label: '完成', handler: () => runAction(item, 'complete') })
    list.push({ label: '取消日程', danger: true, handler: () => runAction(item, 'cancel', '确认取消此日程？') })
  }
  if (item.status === 'cancelled') {
    list.unshift({ label: '恢复', handler: () => runAction(item, 'restore') })
  }
  return list
})

async function runAction(item: Schedule, action: 'complete' | 'cancel' | 'restore', confirmText = '') {
  if (actingId.value !== null) return
  if (confirmText && !window.confirm(confirmText)) return
  actingId.value = item.id
  try {
    await auth.authedRequest(`/schedules/${item.id}/${action}`, { method: 'PUT' })
    toast.success(action === 'complete' ? '日程已完成' : action === 'cancel' ? '日程已取消' : '日程已恢复')
    await load()
  } catch (e: any) {
    toast.error(e?.message || '操作失败')
  } finally {
    actingId.value = null
  }
}
const date = ref(dateKeyInTimezone())
const loading = ref(true)
const error = ref('')
const items = ref<Schedule[]>([])

const viewMode = ref<'day' | 'month'>('day')
const monthCursor = ref(new Date())
const monthItems = ref<Array<((Schedule | MyTask) & { sourceType: 'schedule' | 'team_task' })>>([])
const monthLoading = ref(false)
const monthError = ref('')
let cachedTimezone = ''

const monthLabel = computed(() => {
  const y = monthCursor.value.getFullYear()
  const m = String(monthCursor.value.getMonth() + 1).padStart(2, '0')
  return `${y}-${m}`
})
// web 的 buildMonthDays 只支持当月；这里按月份游标构建，日期归属沿用同一个 occursOnDate 口径
const monthDays = computed<CalendarDay[]>(() => {
  const year = monthCursor.value.getFullYear()
  const month = monthCursor.value.getMonth() + 1
  const tz = cachedTimezone || undefined
  const pad = (n: number) => String(n).padStart(2, '0')
  const firstDay = new Date(year, month - 1, 1).getDay()
  const days: CalendarDay[] = []
  for (let i = 0; i < (firstDay + 6) % 7; i++) days.push({ day: '', today: false, items: [] })
  const count = new Date(year, month, 0).getDate()
  const todayKey = dateKeyInTimezone(new Date(), tz)
  for (let d = 1; d <= count; d++) {
    const key = `${year}-${pad(month)}-${pad(d)}`
    days.push({ day: d, today: key === todayKey, items: monthItems.value.filter(item => occursOnDate(item, key, tz)) })
  }
  return days
})

function shiftDate(delta: number) {
  const d = new Date(`${date.value}T00:00:00`)
  d.setDate(d.getDate() + delta)
  const y = d.getFullYear()
  const m = String(d.getMonth() + 1).padStart(2, '0')
  const day = String(d.getDate()).padStart(2, '0')
  date.value = `${y}-${m}-${day}`
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const res = await auth.authedRequest<ScheduleListResult>(
      `/schedules?dateFrom=${date.value}&dateTo=${date.value}&sort=time_asc&page=1&size=100`,
    )
    items.value = res.list
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

async function loadMonth() {
  monthLoading.value = true
  monthError.value = ''
  const year = monthCursor.value.getFullYear()
  const month = monthCursor.value.getMonth() + 1
  const dateFrom = `${monthLabel.value}-01`
  const dateTo = `${monthLabel.value}-${String(new Date(year, month, 0).getDate()).padStart(2, '0')}`
  try {
    if (!cachedTimezone) {
      const profile = await auth.authedRequest<UserProfile>('/user/profile')
      cachedTimezone = profile.timezone
      setDisplayTimezone(profile.timezone)
    }
    const query = `dateFrom=${dateFrom}&dateTo=${dateTo}&sort=time_asc&page=1&size=200`
    const [personal, assigned] = await Promise.all([
      auth.authedRequest<PageResult<Schedule>>(`/schedules?${query}`),
      auth.authedRequest<PageResult<MyTask>>(`/team-tasks/my?${query}`),
    ])
    monthItems.value = [
      ...personal.list.map(item => ({ ...item, sourceType: 'schedule' as const })),
      // 与 web 端口径一致：待审批与审批驳回的任务不上月历
      ...assigned.list
        .filter(item => !['pending_approval', 'approval_rejected'].includes(item.status))
        .map(item => ({ ...item, sourceType: 'team_task' as const })),
    ]
  } catch (e: any) {
    monthError.value = e?.message || '月历加载失败'
  } finally {
    monthLoading.value = false
  }
}

function enterMonth() {
  viewMode.value = 'month'
  const [y, m] = date.value.split('-').map(Number)
  monthCursor.value = new Date(y, m - 1, 1)
  loadMonth()
}

function shiftMonth(delta: number) {
  monthCursor.value = new Date(monthCursor.value.getFullYear(), monthCursor.value.getMonth() + delta, 1)
  loadMonth()
}

function pickDay(day: number | '') {
  if (day === '') return
  date.value = `${monthLabel.value}-${String(day).padStart(2, '0')}`
  viewMode.value = 'day'
  load()
}

onMounted(load)

const isToday = computed(() => date.value === dateKeyInTimezone())
const dateLabel = computed(() => (isToday.value ? '今天' : date.value))

function goToday() {
  if (!isToday.value) {
    date.value = dateKeyInTimezone()
    load()
  }
}

function timeOf(item: Schedule) {
  const value = primaryTime(item)
  return value ? formatTime(value) : '全天'
}

function countdownOf(item: Schedule) {
  if (item.status !== 'pending') return ''
  return countdown(primaryTime(item), item.timeType)
}

function urgencyClass(item: Schedule) {
  if (item.status !== 'pending') return ''
  const level = urgency(primaryTime(item), item.timeType)
  return level ? `countdown-${level}` : ''
}

// 逾期置顶：待办逾期优先，其余按时间，已完成/已取消沉底
const sortedItems = computed(() => {
  const rank = (item: Schedule) =>
    item.status !== 'pending' ? 2 : isOverdue(item) ? 0 : 1
  return [...items.value].sort((a, b) => {
    const diff = rank(a) - rank(b)
    if (diff !== 0) return diff
    return primaryTime(a).localeCompare(primaryTime(b))
  })
})
</script>

<template>
  <div class="page">
    <header class="page-header">
      <div>
        <h1>日程</h1>
        <p class="page-subtitle">{{ dateLabel }}</p>
      </div>
      <router-link class="header-chip" to="/schedules/new">新建</router-link>
    </header>

    <div class="chip-row schedule-nav" role="tablist">
      <button class="chip-button" :class="{ active: viewMode === 'day' }" type="button" role="tab" @click="viewMode = 'day'">日</button>
      <button class="chip-button" :class="{ active: viewMode === 'month' }" type="button" role="tab" @click="enterMonth">月</button>
    </div>

    <template v-if="viewMode === 'day'">
      <div class="header-actions schedule-nav">
        <button class="ghost-button small" type="button" @click="shiftDate(-1); load()">前一天</button>
        <button v-if="!isToday" class="ghost-button small" type="button" @click="goToday">回今天</button>
        <button class="ghost-button small" type="button" @click="shiftDate(1); load()">后一天</button>
      </div>
    </template>

    <template v-else>
      <div class="header-actions schedule-nav">
        <button class="ghost-button small" type="button" @click="shiftMonth(-1)">上一月</button>
        <span class="month-label">{{ monthLabel }}</span>
        <button class="ghost-button small" type="button" @click="shiftMonth(1)">下一月</button>
      </div>

      <StateBlock v-if="monthLoading" kind="loading" />
      <StateBlock v-else-if="monthError" kind="error" :detail="monthError" @retry="loadMonth" />
      <section v-else class="card month-card">
        <div class="month-grid month-weekdays" aria-hidden="true">
          <span v-for="w in ['一', '二', '三', '四', '五', '六', '日']" :key="w">{{ w }}</span>
        </div>
        <div class="month-grid">
          <button
            v-for="(cell, index) in monthDays"
            :key="index"
            class="month-cell"
            :class="{ today: cell.today, empty: cell.day === '', selected: cell.day !== '' && date === `${monthLabel}-${String(cell.day).padStart(2, '0')}` }"
            type="button"
            :disabled="cell.day === ''"
            @click="pickDay(cell.day)"
          >
            <span class="month-day">{{ cell.day }}</span>
            <span v-if="cell.items.length" class="month-count">{{ cell.items.length }}</span>
          </button>
        </div>
      </section>
    </template>

    <template v-if="viewMode === 'day'">

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />
    <StateBlock v-else-if="!items.length" kind="empty" title="当天暂无日程" />

    <ul v-else class="card item-list">
      <li v-for="item in sortedItems" :key="`${item.id}-${item.occurrenceDate || ''}`" class="item-row" v-bind="bindLongPress(item)">
        <span class="item-time">{{ timeOf(item) }}</span>
        <router-link
          class="item-main item-link"
          :to="{ name: 'ScheduleEdit', params: { id: item.id } }"
        >
          <span class="item-title" :class="{ done: item.status === 'completed' }">{{ item.title }}</span>
          <span class="item-meta">
            {{ timeTypeLabel(item.timeType) }} · {{ item.groupName }}
            <template v-if="item.rrule"> · {{ describeRrule(item.rrule) }}</template>
          </span>
          <span v-if="countdownOf(item)" class="item-meta countdown-text" :class="urgencyClass(item)">
            {{ countdownOf(item) }}
          </span>
        </router-link>
        <span class="row-actions">
          <button
            v-if="item.status === 'pending'"
            class="ghost-button small"
            type="button"
            :disabled="actingId === item.id"
            @click.prevent.stop="runAction(item, 'complete')"
          >完成</button>
          <button
            v-if="item.status === 'pending'"
            class="ghost-button small"
            type="button"
            :disabled="actingId === item.id"
            @click.prevent.stop="runAction(item, 'cancel', '确认取消此日程？')"
          >取消</button>
          <button
            v-if="item.status === 'cancelled'"
            class="ghost-button small"
            type="button"
            :disabled="actingId === item.id"
            @click.prevent.stop="runAction(item, 'restore')"
          >恢复</button>
          <span class="status-pill" :class="{ overdue: isOverdue(item), done: item.status === 'completed' }">
            {{ item.status === 'completed' ? '已完成' : item.status === 'cancelled' ? '已取消' : isOverdue(item) ? '已逾期' : '待办' }}
          </span>
        </span>
      </li>
    </ul>
    </template>

    <ActionSheet
      :open="sheetOpen"
      :title="sheetTarget?.title"
      :items="sheetItems"
      @close="sheetOpen = false"
    />
  </div>
</template>
