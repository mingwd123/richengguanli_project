<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import ActionSheet, { type ActionSheetItem } from '@/components/ActionSheet.vue'
import { useLongPress } from '@/utils/longPress'
import type { MyTask, PageResult } from '@web/types'
import { formatTime, primaryTime } from '@web/utils/helpers'

const router = useRouter()
const auth = useAuthStore()
const toast = useToast()
const loading = ref(true)
const error = ref('')
const items = ref<MyTask[]>([])
const filter = ref<'all' | 'pending' | 'active' | 'completed'>('all')

/* ---------- 长按操作面板（替代桌面右键菜单） ---------- */
const sheetOpen = ref(false)
const sheetTarget = ref<MyTask | null>(null)
const { onTouchStart, onTouchMove, onTouchEnd, onTouchCancel } = useLongPress(() => {
  if (longPressItem) {
    sheetTarget.value = longPressItem
    sheetOpen.value = true
  }
})
let longPressItem: MyTask | null = null

function bindLongPress(task: MyTask) {
  return {
    onTouchstart: (e: TouchEvent) => { longPressItem = task; onTouchStart(e) },
    onTouchmove: onTouchMove,
    onTouchend: onTouchEnd,
    onTouchcancel: onTouchCancel,
  }
}

const sheetItems = computed<ActionSheetItem[]>(() => {
  const task = sheetTarget.value
  if (!task) return []
  const list: ActionSheetItem[] = [
    { label: '查看详情', handler: () => router.push(`/tasks/${task.id}`) },
  ]
  if (task.assignStatus === 'pending') {
    list.push({ label: '接受', handler: () => quickRespond(task, 'accept') })
    list.push({ label: '拒绝', danger: true, handler: () => quickRespond(task, 'reject') })
  }
  return list
})

async function quickRespond(task: MyTask, action: 'accept' | 'reject') {
  // 与详情页 doAction 同一路径：POST /team-tasks/{id}/{action}
  try {
    await auth.authedRequest(`/team-tasks/${task.id}/${action}`, { method: 'POST' })
    toast.success(action === 'accept' ? '已接受任务' : '已拒绝任务')
    await load()
  } catch (e: any) {
    toast.error(e?.message || '操作失败')
  }
}

const filterTabs = [
  { key: 'all', label: '全部' },
  { key: 'pending', label: '待接受' },
  { key: 'active', label: '进行中' },
  { key: 'completed', label: '已完成' },
] as const

async function load() {
  loading.value = true
  error.value = ''
  try {
    const res = await auth.authedRequest<PageResult<MyTask>>('/team-tasks/my?page=1&size=50&sort=time_asc')
    items.value = res.list
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(load)

const filtered = computed(() => {
  if (filter.value === 'all') return items.value
  if (filter.value === 'completed') return items.value.filter(t => t.assignStatus === 'completed' || t.status === 'completed')
  if (filter.value === 'pending') return items.value.filter(t => t.assignStatus === 'pending')
  return items.value.filter(t => t.assignStatus !== 'completed' && t.assignStatus !== 'pending' && t.status !== 'completed')
})

function statusText(task: MyTask) {
  if (task.assignStatus === 'completed' || task.status === 'completed') return '已完成'
  if (task.assignStatus === 'pending') return '待接受'
  if (task.assignStatus === 'rejected') return '已拒绝'
  if (task.status === 'pending_approval') return '待审批'
  return '进行中'
}

function timeOf(task: MyTask) {
  const value = primaryTime(task)
  return value ? formatTime(value) : ''
}
</script>

<template>
  <div class="page">
    <header class="page-header">
      <div>
        <h1>任务</h1>
        <p class="page-subtitle">我的团队任务</p>
      </div>
      <router-link class="header-chip" to="/tasks/new">新建</router-link>
    </header>

    <div class="chip-row" role="tablist">
      <button
        v-for="tab in filterTabs"
        :key="tab.key"
        class="chip-button"
        :class="{ active: filter === tab.key }"
        type="button"
        role="tab"
        @click="filter = tab.key"
      >{{ tab.label }}</button>
    </div>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />
    <StateBlock v-else-if="!filtered.length" kind="empty" title="暂无匹配任务" />

    <ul v-else class="card item-list">
      <li v-for="task in filtered" :key="task.id" class="item-row" v-bind="bindLongPress(task)">
        <router-link class="item-main item-link" :to="`/tasks/${task.id}`">
          <span class="item-title" :class="{ done: task.assignStatus === 'completed' }">{{ task.title }}</span>
          <span class="item-meta">{{ task.teamName }}<template v-if="timeOf(task)"> · {{ timeOf(task) }}</template></span>
        </router-link>
        <span class="status-pill" :class="{ done: task.assignStatus === 'completed' || task.status === 'completed' }">{{ statusText(task) }}</span>
      </li>
    </ul>

    <ActionSheet
      :open="sheetOpen"
      :title="sheetTarget?.title"
      :items="sheetItems"
      @close="sheetOpen = false"
    />
  </div>
</template>
