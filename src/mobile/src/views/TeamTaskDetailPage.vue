<script setup lang="ts">
import ExecutionPanel from '@web/components/ExecutionPanel.vue'
import { cachedExecution } from '@web/utils/execution'

import { useCatStore } from '@/stores/cat'
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import ScheduleEditPage from './ScheduleEditPage.vue'
import AppToast from '@/components/AppToast.vue'
import StateBlock from '@/components/StateBlock.vue'
import TeamTaskTimeFields from '@web/components/TeamTaskTimeFields.vue'
import { teamTaskTimes, validateTeamTaskTime } from '@/utils/teamTaskTime'
import type { TimeType } from '@web/types'
import type { FatigueProfile, ScheduleLevel, TaskGroup, TeamTask, UserProfile } from '@web/types'
import {
  canCorrectTeamTaskAssignee,
  canDeleteTeamTask,
  formatTime,
  setDisplayTimezone,
  timeTypeLabel,
  toDatetimeLocalInTimezone,
  zonedDateTimeToIso,
} from '@web/utils/helpers'

const offline=ref(false)
const route = useRoute()
const router = useRouter()
const cat = useCatStore()
const auth = useAuthStore()
const toast = useToast()

const loading = ref(true)
const error = ref('')
const task = ref<TeamTask | null>(null)
const acting = ref(false)
const completeOpen = ref(false)
const completingFatigueLevel = ref<ScheduleLevel | null>(null)
const fatigueTrackingOn = ref(false)
const userTimezone = ref('')

/* ---------- 编辑 ---------- */
const editOpen = ref(false)
const editSaving = ref(false)
const taskGroups = ref<TaskGroup[]>([])
const editForm = ref({ title: '', description: '', groupId: '', timeType: '' as TimeType | '', startTime: '', deadlineTime: '', remindAt: '' })
const initialRemindAt = ref('')

async function startEdit() {
  if (!task.value) return
  try {
    const res = await auth.authedRequest<{ list: TaskGroup[] }>(`/teams/${task.value.teamId}/task-groups`)
    taskGroups.value = res.list
  } catch (e: any) {
    toast.error(e?.message || '分组加载失败')
    return
  }
  const tz = userTimezone.value
  editForm.value = {
    title: task.value.title,
    description: task.value.description || '',
    groupId: String(task.value.groupId || ''),
    timeType: task.value.timeType || '',
    startTime: task.value.startTime ? toDatetimeLocalInTimezone(task.value.startTime, tz) : '',
    deadlineTime: task.value.deadlineTime ? toDatetimeLocalInTimezone(task.value.deadlineTime, tz) : '',
    remindAt: task.value.pendingReminders?.[0]?.remindAt
      ? toDatetimeLocalInTimezone(task.value.pendingReminders[0].remindAt, tz)
      : '',
  }
  initialRemindAt.value = editForm.value.remindAt
  editOpen.value = true
}

async function saveEdit() {
  if (!task.value || editSaving.value) return
  if (!editForm.value.title.trim() || !editForm.value.groupId) {
    toast.error('请填写标题并选择分组')
    return
  }
  const timeError = validateTeamTaskTime(editForm.value)
  if (timeError) { toast.error(timeError); return }
  editSaving.value = true
  try {
    const tz = userTimezone.value
    const times = teamTaskTimes(editForm.value)
    const payload: Record<string, any> = {
      title: editForm.value.title.trim(),
      description: editForm.value.description,
      groupId: Number(editForm.value.groupId),
      ...times,
      startTime: zonedDateTimeToIso(times.startTime, tz),
      deadlineTime: zonedDateTimeToIso(times.deadlineTime, tz),
    }
    // 提醒时间仅在有变化时提交，与 web 端口径一致
    if (editForm.value.remindAt !== initialRemindAt.value) {
      payload.remindAt = zonedDateTimeToIso(editForm.value.remindAt, tz)
    }
    await auth.authedRequest(`/team-tasks/${task.value.id}`, { method: 'PUT', body: JSON.stringify(payload) })
    editOpen.value = false
    toast.success('任务已更新')
    await load()
  } catch (e: any) {
    toast.error(e?.message || '更新失败')
  } finally {
    editSaving.value = false
  }
}

function goReassign(assigneeId: number) {
  router.push(`/tasks/${route.params.id}/reassign/${assigneeId}`)
}

const statusLabels: Record<string, string> = {
  pending_approval: '待审批', active: '进行中', unassigned: '待分配',
  completed: '已完成', cancelled: '已取消', all_rejected: '全部被拒', approval_rejected: '审批驳回',
}
const assignLabels: Record<string, string> = {
  pending: '待接受', accepted: '进行中', rejected: '已拒绝', completed: '已完成',
}
const eventTypeLabels: Record<string, string> = {
  created: '创建', assigned: '分配', accepted: '接受', rejected: '拒绝',
  completed: '完成', cancelled: '取消', restored: '恢复', reassigned: '重新分配',
  assignment_proposed: '提议分配', approval_requested: '提交审批', approved: '审批通过',
  approval_rejected: '审批拒绝', approval_resubmitted: '重新提交审批',
  assignee_removed: '成员移除', time_updated: '修改时间', status_corrected: '修正状态',
}
const fatigueNames = ['几乎不累', '轻微消耗', '一般', '比较劳累', '非常劳累']

const isActionable = computed(() => Boolean(task.value && ['active', 'unassigned'].includes(task.value.status)))
const myAssignStatus = computed(() => task.value?.assignStatus || '')
const canCancel = computed(() => Boolean(
  task.value?.canManage && ['pending_approval', 'active', 'unassigned', 'all_rejected'].includes(task.value.status),
))
const canReviewNow = computed(() => Boolean(task.value?.canReview && task.value.status === 'pending_approval'))
const canDelete = computed(() => Boolean(task.value && canDeleteTeamTask(task.value)))
const canCorrectAssignee = computed(() => Boolean(task.value?.canManage && canCorrectTeamTaskAssignee(task.value)))

/** 权限提示：解释当前为什么看不到操作按钮。 */
const permissionHint = computed(() => {
  const t = task.value
  if (!t) return ''
  if (t.status === 'completed') return '任务已完成，仅可查看'
  if (t.status === 'cancelled') return t.canManage ? '任务已取消，可恢复或删除' : '任务已取消，仅可查看'
  if (t.status === 'pending_approval') {
    return canReviewNow.value ? '该任务等待你的审批' : '任务正在等待管理员审批，审批通过后可执行'
  }
  if (t.status === 'approval_rejected') {
    return t.canManage ? '审批被驳回，可修改后重新提交' : '审批被驳回，等待创建人处理'
  }
  if (t.status === 'unassigned' || t.status === 'all_rejected') {
    return t.canManage ? '任务暂无执行人，请改派或补位' : '任务暂无执行人，等待管理员处理'
  }
  if (!myAssignStatus.value && !t.canManage) return '你不是该任务的执行人，仅可查看'
  return ''
})

async function load() {
  loading.value = true
  offline.value=false
  error.value = ''
  try {
    const [data, fatigue, profile] = await Promise.all([
      auth.authedRequest<TeamTask>(`/team-tasks/${route.params.id}`),
      auth.authedRequest<FatigueProfile>('/fatigue/profile').catch(() => null),
      auth.authedRequest<UserProfile>('/user/profile').catch(() => null),
    ])
    task.value = data
    fatigueTrackingOn.value = Boolean(fatigue?.fatigueTrackingEnabled && fatigue?.featureEnabled)
    if (profile?.timezone) {
      userTimezone.value = profile.timezone
      setDisplayTimezone(profile.timezone)
    }
  } catch (e: any) {
    offline.value=e?.code==='NETWORK_UNAVAILABLE'
    error.value = e?.message || '加载任务详情失败'
  } finally {
    loading.value = false
  }
}

async function doAction(action: string, label: string, confirmText = '') {
  if (!task.value || acting.value) return
  if (confirmText && !window.confirm(confirmText)) return
  acting.value = true
  try {
    await auth.authedRequest(`/team-tasks/${task.value.id}/${action}`, { method: 'POST' })
    toast.success(label)
    await load()
  } catch (e: any) {
    toast.error(e?.message || '操作失败')
  } finally {
    acting.value = false
  }
}

function handleComplete() {
  if (fatigueTrackingOn.value) {
    completingFatigueLevel.value = null
    completeOpen.value = true
    return
  }
  submitComplete(null)
}

async function submitComplete(level: ScheduleLevel | null) {
  if (!task.value || acting.value) return
  if (fatigueTrackingOn.value && level === null) {
    toast.error('请选择完成疲劳程度')
    return
  }
  acting.value = true
  try {
    // 疲劳等级必须是合法整数；未开启疲劳追踪时不带 body，与 web 端一致
    await auth.authedRequest(`/team-tasks/${task.value.id}/complete`, {
      method: 'POST',
      body: level !== null ? JSON.stringify({ fatigueLevel: level }) : undefined,
    })
    completeOpen.value = false
    cat.note('/tasks/' + task.value.id)
    toast.success('任务已完成')
    await load()
  } catch (e: any) {
    toast.error(e?.message || '完成失败')
  } finally {
    acting.value = false
  }
}

async function handleDelete() {
  if (!task.value || acting.value) return
  if (!canDeleteTeamTask(task.value)) {
    toast.error('已完成任务不能删除')
    return
  }
  if (!window.confirm('确认删除此任务？')) return
  acting.value = true
  try {
    await auth.authedRequest(`/team-tasks/${task.value.id}`, { method: 'DELETE' })
    toast.success('任务已删除')
    router.back()
  } catch (e: any) {
    toast.error(e?.message || '删除失败')
    acting.value = false
  }
}

const joinPanel=ref<HTMLDialogElement>()
const joining=ref(false)
function closeJoin(){
  joining.value=false
  joinPanel.value?.close()
}
function linked(id:number){
  closeJoin()
  router.push('/schedules/'+id)
}
function conflict(){
  closeJoin()
  toast.error('任务已变化或已加入，已重新读取任务')
  void load()
}
onMounted(load)
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>任务详情</h1>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <template v-else-if="error">
      <StateBlock kind="error" :detail="error" @retry="load"/>
      <ExecutionPanel v-if="offline && cachedExecution(auth.executionOwner, 'team_task', Number(route.params.id))"
        :key="auth.executionOwner+'-offline-'+route.params.id" :owner="auth.executionOwner" kind="team_task"
        :target-id="Number(route.params.id)" :request="auth.authedRequest"/>
    </template>

    <template v-else-if="task">
      <section class="card">
        <div class="card-title-row">
          <h2 class="ticket-title">{{ task.title }}</h2>
          <span class="status-pill" :class="{ done: task.status === 'completed' }">
            {{ statusLabels[task.status] || task.status }}
          </span>
        </div>
        <p class="card-detail">{{ task.teamName }} · {{ task.groupName }} · 创建人 {{ task.creatorName }}</p>
        <p v-if="permissionHint" class="card-detail permission-hint">{{ permissionHint }}</p>
        <p class="card-detail">
          <template v-if="task.timeType">{{ timeTypeLabel(task.timeType) }} · </template>
          <template v-if="task.startTime">{{ task.timeType === 'point_event' ? '发生' : '开始' }} {{ formatTime(task.startTime) }}</template>
          <template v-if="task.startTime && task.deadlineTime"> · </template>
          <template v-if="task.deadlineTime">{{ task.timeType === 'duration_task' ? '结束' : '截止' }} {{ formatTime(task.deadlineTime) }}</template>
          <template v-if="!task.startTime && !task.deadlineTime">未设置时间</template>
        </p>
        <p v-if="task.description" class="ticket-text">{{ task.description }}</p>

        <router-link v-if="task.personalSchedule" class="link-schedule" :to="'/schedules/'+task.personalSchedule.id">已关联 · 查看个人日程 ›</router-link>
        <button v-else-if="isActionable && myAssignStatus==='accepted'" type="button" class="link-schedule" :disabled="acting" @click="joining=true;joinPanel?.showModal()">＋ 加入个人日程</button>
        <dialog ref="joinPanel" class="bottom-dialog" @cancel.prevent="closeJoin">
          <ScheduleEditPage v-if="joining" editor-id="new" :team="task" @linked="linked" @conflict="conflict" @close="closeJoin"/>
          <AppToast/>
        </dialog>
        <div class="ticket-actions">
          <button
            v-if="task.canManage"
            class="ghost-button small"
            type="button"
            @click="editOpen ? (editOpen = false) : startEdit()"
          >{{ editOpen ? '收起编辑' : '编辑' }}</button>
          <button
            v-if="isActionable && myAssignStatus === 'pending'"
            class="primary-button small"
            type="button"
            :disabled="acting"
            @click="doAction('accept', '已接受任务')"
          >接受</button>
          <button
            v-if="isActionable && myAssignStatus === 'pending'"
            class="ghost-button small"
            type="button"
            :disabled="acting"
            @click="doAction('reject', '已拒绝任务', '确认拒绝这项任务？')"
          >拒绝</button>
          <button
            v-if="isActionable && myAssignStatus === 'accepted'"
            class="primary-button small"
            type="button"
            :disabled="acting"
            @click="handleComplete"
          >完成</button>
          <button
            v-if="canReviewNow"
            class="primary-button small"
            type="button"
            :disabled="acting"
            @click="doAction('approve', '任务审批已通过')"
          >通过审批</button>
          <button
            v-if="canReviewNow"
            class="ghost-button small"
            type="button"
            :disabled="acting"
            @click="doAction('reject-approval', '任务审批已拒绝', '确认拒绝这项任务安排？')"
          >拒绝审批</button>
          <button
            v-if="task.status === 'approval_rejected' && task.canManage"
            class="ghost-button small"
            type="button"
            :disabled="acting"
            @click="doAction('resubmit-approval', '已重新提交审批')"
          >重新提交审批</button>
          <button
            v-if="task.status === 'cancelled' && task.canManage"
            class="ghost-button small"
            type="button"
            :disabled="acting"
            @click="doAction('restore', '任务已恢复')"
          >恢复任务</button>
          <button
            v-if="canCancel"
            class="ghost-button small"
            type="button"
            :disabled="acting"
            @click="doAction('cancel', '任务已取消', '确认取消此任务？')"
          >取消任务</button>
          <button
            v-if="canDelete && task.canManage"
            class="ghost-button small danger-text"
            type="button"
            :disabled="acting"
            @click="handleDelete"
          >删除</button>
        </div>
      </section>

      <!-- 编辑表单（管理者） -->
      <ExecutionPanel v-if="auth.executionOwner" :key="auth.executionOwner+'-'+task.id" :owner="auth.executionOwner"
        kind="team_task" :target-id="task.id" :request="auth.authedRequest">
        <button v-if="isActionable && myAssignStatus==='accepted'" class="ghost-button" type="button"
          @click="router.push({path:'/',query:{focus:task.id,focusKind:'team_task'}})">开始任务专注</button>
      </ExecutionPanel>
      <section v-if="editOpen" class="card form-card">
        <h2>编辑任务</h2>
        <label class="field">
          <span>标题</span>
          <input v-model="editForm.title" type="text" maxlength="120" />
        </label>
        <label class="field">
          <span>分组</span>
          <select v-model="editForm.groupId">
            <option v-for="g in taskGroups" :key="g.id" :value="String(g.id)">{{ g.name }}</option>
          </select>
        </label>
        <label class="field">
          <span>描述</span>
          <textarea v-model="editForm.description" rows="3"></textarea>
        </label>
        <div class="task-time-fields">
          <TeamTaskTimeFields v-model:time-type="editForm.timeType" v-model:start-time="editForm.startTime" v-model:deadline-time="editForm.deadlineTime" :allow-legacy="!task.timeType" />
        </div>
        <label class="field">
          <span>提醒时间</span>
          <input v-model="editForm.remindAt" type="datetime-local" />
        </label>
        <div class="ticket-actions">
          <button class="primary-button small" type="button" :disabled="editSaving" @click="saveEdit">
            {{ editSaving ? '保存中…' : '保存' }}
          </button>
          <button class="ghost-button small" type="button" @click="editOpen = false">取消</button>
        </div>
      </section>

      <section class="card">
        <h2>执行人</h2>
        <ul class="item-list">
          <!-- 包含历史已完成执行人（status=completed），与后端口径一致 -->
          <li v-for="a in task.assignees" :key="a.assigneeId" class="item-row">
            <span class="item-main">
              <span class="item-title">{{ a.nickname }}<template v-if="a.isCurrent">（当前）</template></span>
              <span v-if="a.assignStatus === 'completed'" class="item-meta">
                <template v-if="a.completedAt">{{ formatTime(a.completedAt) }} 完成</template>
                <template v-if="a.completedFatigueLevel"> · {{ fatigueNames[a.completedFatigueLevel - 1] }}</template>
              </span>
            </span>
            <span class="row-actions">
              <button
                v-if="task.canManage && a.assignStatus === 'rejected'"
                class="ghost-button small"
                type="button"
                @click="goReassign(a.assigneeId)"
              >改派</button>
              <button
                v-if="canCorrectAssignee"
                class="ghost-button small"
                type="button"
                @click="router.push(`/tasks/${task.id}/assignees/${a.assigneeId}/status`)"
              >纠正</button>
              <span class="status-pill" :class="{ done: a.assignStatus === 'completed' }">
                {{ assignLabels[a.assignStatus] || a.assignStatus }}
              </span>
            </span>
          </li>
        </ul>

        <!-- 补位候选：成员被移除后留下的空缺 -->
        <template v-if="task.canManage && task.reassignmentCandidates?.length">
          <h2 class="candidate-head">待补位</h2>
          <ul class="item-list">
            <li v-for="c in task.reassignmentCandidates" :key="c.assigneeId" class="item-row">
              <span class="item-main">
                <span class="item-title">{{ c.nickname }}</span>
                <span class="item-meta">已离开团队，需选择新执行人</span>
              </span>
              <button class="ghost-button small" type="button" @click="goReassign(c.assigneeId)">补位</button>
            </li>
          </ul>
        </template>
      </section>

      <section v-if="task.events?.length" class="card">
        <h2>动态</h2>
        <ul class="timeline-list">
          <li v-for="event in task.events" :key="event.id" class="timeline-item">
            <span class="timeline-dot" aria-hidden="true"></span>
            <div class="timeline-body">
              <div class="notice-head">
                <span class="notice-title">{{ eventTypeLabels[event.eventType] || event.eventType }} · {{ event.actorName }}</span>
                <span class="notice-time">{{ formatTime(event.createdAt) }}</span>
              </div>
              <p v-if="event.content" class="card-detail">{{ event.content }}</p>
            </div>
          </li>
        </ul>
      </section>

      <!-- 完成疲劳程度选择 -->
      <section v-if="completeOpen" class="card scope-banner">
        <h2>完成时的疲劳程度</h2>
        <div class="chip-row">
          <button
            v-for="level in [1, 2, 3, 4, 5]"
            :key="level"
            class="chip-button"
            :class="{ active: completingFatigueLevel === level }"
            type="button"
            @click="completingFatigueLevel = level as ScheduleLevel"
          >{{ fatigueNames[level - 1] }}</button>
        </div>
        <div class="ticket-actions">
          <button class="primary-button small" type="button" :disabled="acting" @click="submitComplete(completingFatigueLevel)">确认完成</button>
          <button class="ghost-button small" type="button" @click="completeOpen = false">取消</button>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped>
.task-time-fields {
  display: grid;
  gap: 12px;
}
.task-time-fields :deep(label) {
  display: grid;
  gap: 6px;
}
</style>

<style scoped>
.link-schedule {display:block;text-align:center;width:100%;padding:13px;background:var(--mist);border:0;border-radius:14px;color:var(--brand-strong);font-size:15px;font-weight:600;text-decoration:none;margin:14px 0}
</style>
