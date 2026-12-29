<script setup lang="ts">
import PullRefresh from '@/components/PullRefresh.vue'
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import ActionSheet, { type ActionSheetItem } from '@/components/ActionSheet.vue'
import { useLongPress } from '@/utils/longPress'
import type { MyTask, PageResult } from '@web/types'
import { collectPages, taskState } from '@/utils/planner'
import { formatTime } from '@web/utils/helpers'

const router = useRouter()
const auth = useAuthStore()
const toast = useToast()
const responding = ref<number | null>(null)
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
  if (taskState(task) === '待接受') {
    list.push({ label: '接受', handler: () => quickRespond(task, 'accept') })
    list.push({ label: '拒绝', danger: true, handler: () => quickRespond(task, 'reject') })
  }
  return list
})

async function quickRespond(task: MyTask, action: 'accept' | 'reject') {
  if (responding.value != null || taskState(task) !== '待接受') return
  if (action === 'reject' && !window.confirm('确认拒绝这项任务？')) return
  responding.value = task.id
  try {
    await auth.authedRequest(`/team-tasks/${task.id}/${action}`, { method: 'POST' })
    toast.success(action === 'accept' ? '已接受任务' : '已拒绝任务')
    await load()
  } catch (e: any) {
    toast.error(e?.message || '操作失败')
  } finally {
    responding.value = null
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
    items.value = await collectPages(page => auth.authedRequest<PageResult<MyTask>>(
      `/team-tasks/my?page=${page}&size=50&sort=time_asc`,
    ))
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(load)

const pending = computed(() => items.value.filter(t => taskState(t) === '待接受').length)
const active = computed(() => items.value.filter(t => taskState(t) === '进行中').length)
const filtered = computed(() => {
  const label = filterTabs.find(t => t.key === filter.value)?.label
  const rank = (task: MyTask) => {
    const state = taskState(task)
    return state === '待接受' ? 0 : state === '进行中' ? 1 : 2
  }
  return items.value.filter(t => filter.value === 'all' || taskState(t) === label)
    .sort((a,b) => rank(a) - rank(b) || (Date.parse(a.deadlineTime) || Infinity) - (Date.parse(b.deadlineTime) || Infinity))
})
function overdue(task: MyTask) {
  return ['待接受','进行中'].includes(taskState(task)) && Date.parse(task.deadlineTime) < Date.now()
}
function more(task: MyTask) {
  sheetTarget.value = task
  sheetOpen.value = true
}
</script>

<template>
  <div class="page planner">
    <PullRefresh :refresh="load" :disabled="loading || sheetOpen"/>
    <header class="page-header">
      <div><h1>任务</h1><p class="page-subtitle">我的团队任务</p></div>
      <router-link class="add" to="/tasks/new">＋ 新建</router-link>
    </header>
    <section v-if="!loading && !error" class="overview">
      <button :aria-pressed="filter==='pending'" @click="filter='pending'">待接受 <strong>{{ pending }}</strong></button>
      <button :aria-pressed="filter==='active'" @click="filter='active'">进行中 <strong>{{ active }}</strong></button>
      <svg width="88" viewBox="0 0 88 80" aria-hidden="true">
        <circle cx="49" cy="39" r="35" fill="#ffffff20"/>
        <g transform="rotate(10 40 40)">
          <rect x="17" y="12" width="48" height="61" rx="8" fill="#ddf9ed"/>
          <rect x="30" y="7" width="22" height="11" rx="4" fill="#ffcf80"/>
          <path d="M28 30h25M28 40h16M28 50h10" fill="none" stroke="#69a598" stroke-width="4" stroke-linecap="round"/>
        </g>
        <circle cx="63" cy="59" r="16" fill="#ffcf80"/>
        <path d="M56 59l5 5 9-11" stroke="#225c50" stroke-width="4" stroke-linecap="round" fill="none"/>
      </svg>
    </section>
    <nav aria-label="筛选任务">
      <button v-for="tab in filterTabs" :key="tab.key" :aria-pressed="filter===tab.key" @click="filter=tab.key">{{ tab.label }}</button>
    </nav>
    <StateBlock v-if="loading" kind="loading"/>
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load"/>
    <StateBlock v-else-if="!filtered.length" kind="empty" title="暂无匹配任务"/>
    <article v-for="task in filtered" v-else :key="task.id" class="card" v-bind="bindLongPress(task)" @click.capture="sheetOpen && $event.stopPropagation()" @contextmenu.prevent="more(task)">
      <header>
        <small>{{ task.teamName }}</small>
        <span :class="{waiting:taskState(task)==='待接受'}">{{ taskState(task) }}</span>
        <button aria-label="更多操作" @click="more(task)">•••</button>
      </header>
      <router-link :to="'/tasks/'+task.id">
        <strong :class="{done:taskState(task)==='已完成'}">{{ task.title }}</strong>
        <small :class="{late:overdue(task)}">
          {{ task.deadlineTime ? (overdue(task) ? '已逾期 · ' : '截止 ') + formatTime(task.deadlineTime) : task.startTime ? '开始 ' + formatTime(task.startTime) : '未设置截止时间' }}
        </small>
      </router-link>
      <footer v-if="taskState(task)==='待接受'">
        <button class="ghost-button" :disabled="responding != null" @click="quickRespond(task,'reject')">拒绝</button>
        <button class="primary-button" :disabled="responding != null" @click="quickRespond(task,'accept')">接受任务</button>
      </footer>
    </article>
    <ActionSheet :open="sheetOpen" :title="sheetTarget?.title" :items="sheetItems" @close="sheetOpen = false"/>
  </div>
</template>

<style scoped>
.overview,nav,article header,footer {display:flex;align-items:center}
.overview {border-radius:22px;background:linear-gradient(120deg,#135c54,#298c77);color:white;padding:13px 16px}
.overview button,nav button,article header button {border:none;background:none;color:inherit;font-size:14px;min-height:44px;cursor:pointer}
.overview button {flex:1;text-align:left;padding-left:10px}
.overview strong {display:block;font-size:29px;margin-top:3px}
.overview button+button {border-left:1px solid #ffffff40;padding-left:20px}
nav {background:var(--card);border-radius:16px;padding:4px;border:1px solid var(--border)}
nav button {flex:1;border-radius:12px;color:var(--text-secondary)}
nav [aria-pressed=true] {background:var(--mist);color:var(--brand-strong);font-weight:600}
article {border-radius:20px;padding:6px 16px 16px;box-shadow:0 4px 16px #123e3007}
article header small {overflow:hidden;text-overflow:ellipsis;white-space:nowrap;margin-right:auto}
article header span {flex:none;background:var(--mist);color:var(--brand-strong);font-size:12px;border-radius:10px;padding:4px 9px}
article header .waiting {background:#fff0d6;color:#894d08}
article header button {width:44px;flex:none;margin-right:-10px}
article a {display:grid;text-decoration:none;color:inherit;gap:8px;overflow-wrap:anywhere;padding:4px 0}
article small,.done {color:var(--text-secondary);font-size:13px}
.done {text-decoration:line-through;font-size:16px}
.late {color:var(--danger)}
footer {gap:10px;margin-top:12px}
footer button {flex:1}
footer .primary-button {flex:2}
</style>
