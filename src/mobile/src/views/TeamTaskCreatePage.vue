<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import TeamTaskTimeFields from '@web/components/TeamTaskTimeFields.vue'
import { teamTaskTimes, validateTeamTaskTime } from '@/utils/teamTaskTime'
import type { TimeType } from '@web/types'
import type { MyTask, PageResult, TaskGroup, Team, TeamMember, UserProfile } from '@web/types'
import { setDisplayTimezone, toApiTimePayload, toDatetimeLocalInTimezone } from '@web/utils/helpers'

const router = useRouter()
const auth = useAuthStore()
const toast = useToast()

const loading = ref(true)
const error = ref('')
const saving = ref(false)
const timezone = ref('')
const teams = ref<Team[]>([])
const groups = ref<TaskGroup[]>([])
const members = ref<TeamMember[]>([])
const teamLoading = ref(false)
const teamError = ref('')
let teamLoadVersion = 0

const form = ref({
  teamId: '',
  groupId: '',
  title: '',
  description: '',
  timeType: 'deadline_task' as TimeType,
  startTime: '',
  deadlineTime: '',
  remindAt: '',
  assigneeUserIds: [] as number[],
})

const activeMembers = computed(() => members.value.filter(m => m.status === 'active'))

async function loadTeamScoped() {
  const version = ++teamLoadVersion
  const teamId = form.value.teamId
  teamLoading.value = true
  teamError.value = ''
  breakdownOpen.value = false
  breakdownTasks.value = []
  groups.value = []
  members.value = []
  form.value.groupId = ''
  form.value.assigneeUserIds = []
  try {
    if (!teamId) return
    const [groupRes, memberRes] = await Promise.all([
      auth.authedRequest<{ list: TaskGroup[] }>(`/teams/${teamId}/task-groups`),
      auth.authedRequest<{ list: TeamMember[] }>(`/teams/${teamId}/members`),
    ])
    if (version !== teamLoadVersion) return
    groups.value = groupRes.list
    members.value = memberRes.list
    if (groupRes.list.length) form.value.groupId = String(groupRes.list[0].id)
  } catch (e: any) {
    if (version === teamLoadVersion) teamError.value = e?.message || '团队信息加载失败'
  } finally {
    if (version === teamLoadVersion) teamLoading.value = false
  }
}

function toggleAssignee(userId: number) {
  const list = form.value.assigneeUserIds
  const index = list.indexOf(userId)
  if (index >= 0) list.splice(index, 1)
  else list.push(userId)
}

/* ---------- AI 优化描述 ---------- */
const aiOptimizing = ref(false)

async function aiOptimizeDescription() {
  const text = form.value.description.trim() || form.value.title.trim()
  if (!text) { toast.error('请先填写任务标题或说明'); return }
  if (aiOptimizing.value) return
  aiOptimizing.value = true
  try {
    const result = await auth.authedRequest<{ description?: string }>('/ai/text/optimize-task-description', {
      method: 'POST',
      body: JSON.stringify({ text, teamId: Number(form.value.teamId) || null }),
    })
    if (!result.description) { toast.error('AI 未生成优化建议'); return }
    form.value.description = result.description
    toast.success('优化结果已填入任务说明，可继续修改')
  } catch (e: any) {
    toast.error(e?.message || '优化失败')
  } finally {
    aiOptimizing.value = false
  }
}

/* ---------- AI 拆解草稿 ---------- */
interface BreakdownDraftTask {
  title: string
  selected: boolean
  description: string
  deadlineTime: string
  assigneeUserIds: number[]
}
const aiBreaking = ref(false)
const breakdownOpen = ref(false)
const breakdownTasks = ref<BreakdownDraftTask[]>([])
const breakdownCreating = ref(false)

async function aiBreakdown() {
  if (teamLoading.value || teamError.value || !form.value.teamId || !form.value.groupId) {
    toast.error('请先选择有效的团队和分组')
    return
  }
  const text = form.value.title.trim()
  if (!text) { toast.error('请先输入任务目标再使用 AI 拆解'); return }
  if (aiBreaking.value) return
  const version = teamLoadVersion
  aiBreaking.value = true
  try {
    const result = await auth.authedRequest<{ tasks?: any[] }>('/ai/team-tasks/breakdown', {
      method: 'POST',
      body: JSON.stringify({ text, teamId: Number(form.value.teamId) || null }),
    })
    if (version !== teamLoadVersion) return
    const tasks = result.tasks || []
    if (!tasks.length) { toast.error('AI 未能拆解出子任务，请手动创建'); return }
    // 草稿：默认全选、继承当前执行人，确认前可逐条编辑
    breakdownTasks.value = tasks.map((t: any) => ({
      title: t.title || '',
      selected: true,
      description: t.description || '',
      deadlineTime: t.deadlineTime ? toDatetimeLocalInTimezone(t.deadlineTime, timezone.value) : '',
      assigneeUserIds: [...form.value.assigneeUserIds],
    }))
    breakdownOpen.value = true
  } catch (e: any) {
    toast.error('拆解失败: ' + (e?.message || '服务不可用'))
  } finally {
    aiBreaking.value = false
  }
}

async function createOneTask(payloadBase: Record<string, any>) {
  return auth.authedRequest<MyTask>('/team-tasks', { method: 'POST', body: JSON.stringify(payloadBase) })
}

async function confirmBreakdown() {
  if (saving.value || breakdownCreating.value) return
  if (teamLoading.value || teamError.value || !form.value.teamId || !form.value.groupId) {
    toast.error('请先选择有效的团队和分组')
    return
  }
  const selected = breakdownTasks.value.filter(t => t.selected)
  if (!selected.length) { toast.error('请至少选择一条子任务'); return }
  if (selected.some(t => !t.title.trim() || !t.assigneeUserIds.length)) {
    toast.error('所选子任务需要标题和执行人')
    return
  }
  for (const task of selected) {
    const message = validateTeamTaskTime({ ...form.value, deadlineTime: task.deadlineTime })
    if (message) { toast.error(`${task.title}：${message}`); return }
  }
  const payloads = selected.map(task => toApiTimePayload({
    teamId: Number(form.value.teamId),
    groupId: Number(form.value.groupId),
    title: task.title.trim(),
    description: task.description,
    ...teamTaskTimes({ ...form.value, deadlineTime: task.deadlineTime }),
    remindAt: form.value.remindAt,
    assigneeUserIds: [...task.assigneeUserIds],
  }, timezone.value))
  breakdownCreating.value = true
  let created = 0
  try {
    for (const [index, payload] of payloads.entries()) {
      await createOneTask(payload)
      breakdownTasks.value = breakdownTasks.value.filter(draft => draft !== selected[index])
      created++
    }
    breakdownOpen.value = false
    toast.success(`已创建 ${created} 条子任务`)
    router.replace('/tasks')
  } catch (e: any) {
    toast.error(`已创建 ${created} 条，其余失败：${e?.message || '创建失败'}`)
  } finally {
    breakdownCreating.value = false
  }
}

async function submit() {
  if (teamLoading.value || teamError.value) {
    toast.error('请等待团队信息加载完成，失败时请重试')
    return
  }
  if (!form.value.teamId || !form.value.groupId || !form.value.title.trim()) {
    toast.error('请选择团队、分组并填写标题')
    return
  }
  if (!form.value.assigneeUserIds.length) {
    toast.error('请选择执行人')
    return
  }
  const timeError = validateTeamTaskTime(form.value)
  if (timeError) { toast.error(timeError); return }
  if (saving.value) return
  saving.value = true
  try {
    const payload = toApiTimePayload({
      teamId: Number(form.value.teamId),
      groupId: Number(form.value.groupId),
      title: form.value.title.trim(),
      description: form.value.description,
      ...teamTaskTimes(form.value),
      remindAt: form.value.remindAt,
      assigneeUserIds: form.value.assigneeUserIds,
    }, timezone.value)
    const created = await auth.authedRequest<MyTask>('/team-tasks', { method: 'POST', body: JSON.stringify(payload) })
    toast.success(created.status === 'pending_approval' || created.approvalStatus === 'pending'
      ? '团队任务已提交管理员审批'
      : '团队任务已创建')
    router.replace(`/tasks/${created.id}`)
  } catch (e: any) {
    toast.error(e?.message || '创建失败')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  loading.value = true
  error.value = ''
  try {
    const [profile, teamRes] = await Promise.all([
      auth.authedRequest<UserProfile>('/user/profile'),
      auth.authedRequest<PageResult<Team>>('/teams?page=1&size=50&sort=created_desc'),
    ])
    timezone.value = profile.timezone
    setDisplayTimezone(profile.timezone)
    teams.value = teamRes.list
    if (!teams.value.length) {
      error.value = '还没有加入任何团队，请先在「团队」页创建或加入'
      return
    }
    form.value.teamId = String(teams.value[0].id)
    await loadTeamScoped()
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>新建团队任务</h1>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="empty" :title="error" />

    <section v-else class="card form-card">
      <label class="field">
        <span>团队</span>
        <select v-model="form.teamId" :disabled="saving || breakdownCreating" @change="loadTeamScoped">
          <option v-for="t in teams" :key="t.id" :value="String(t.id)">{{ t.name }}</option>
        </select>
      </label>

      <p v-if="teamLoading" role="status">正在加载团队信息…</p>
      <div v-if="teamError" role="alert">
        <p>{{ teamError }}</p>
        <button class="ghost-button small" type="button" @click="loadTeamScoped">重试</button>
      </div>

      <label class="field">
        <span>任务分组</span>
        <select v-model="form.groupId">
          <option v-for="g in groups" :key="g.id" :value="String(g.id)">{{ g.name }}</option>
        </select>
      </label>

      <label class="field">
        <span>标题</span>
        <input v-model="form.title" type="text" maxlength="120" placeholder="要做什么？" />
      </label>

      <div class="ticket-actions">
        <button class="ghost-button small" type="button" :disabled="aiBreaking || breakdownCreating" @click="aiBreakdown">
          {{ aiBreaking ? 'AI 拆解中…' : 'AI 拆解为子任务' }}
        </button>
      </div>

      <label class="field">
        <span>描述（可选）</span>
        <textarea v-model="form.description" rows="3"></textarea>
      </label>

      <div class="ticket-actions">
        <button class="ghost-button small" type="button" :disabled="aiOptimizing" @click="aiOptimizeDescription">
          {{ aiOptimizing ? 'AI 优化中…' : 'AI 优化描述' }}
        </button>
      </div>

      <div class="field">
        <span>执行人（必选，可多选）</span>
        <div class="chip-row">
          <button
            v-for="m in activeMembers"
            :key="m.userId"
            class="chip-button"
            :class="{ active: form.assigneeUserIds.includes(m.userId) }"
            type="button"
            @click="toggleAssignee(m.userId)"
          >{{ m.nickname }}</button>
        </div>
      </div>

      <div class="task-time-fields">
        <TeamTaskTimeFields v-model:time-type="form.timeType" v-model:start-time="form.startTime" v-model:deadline-time="form.deadlineTime" />
      </div>
      <label class="field">
        <span>提醒时间（可选）</span>
        <input v-model="form.remindAt" type="datetime-local" />
      </label>

      <button class="primary-button" type="button" :disabled="saving || breakdownCreating || teamLoading || Boolean(teamError)" @click="submit">
        {{ saving ? '创建中…' : '创建任务' }}
      </button>
    </section>

    <!-- AI 拆解草稿确认面板 -->
    <section v-if="breakdownOpen" class="card form-card">
      <h2>AI 拆解草稿</h2>
      <p class="card-detail">确认需要创建的子任务，可逐条修改后提交</p>
      <div v-for="(task, index) in breakdownTasks" :key="index" class="breakdown-item">
        <label class="member-option" :class="{ selected: task.selected }">
          <input v-model="task.selected" type="checkbox" />
          <span class="item-main">
            <span class="item-title">子任务 {{ index + 1 }}</span>
            <span class="item-meta">{{ task.assigneeUserIds.length }} 位执行人</span>
          </span>
        </label>
        <template v-if="task.selected">
          <label class="field">
            <span>标题</span>
            <input v-model="task.title" type="text" maxlength="120" />
          </label>
          <label class="field">
            <span>描述</span>
            <textarea v-model="task.description" rows="2"></textarea>
          </label>
          <label v-if="form.timeType !== 'point_event'" class="field">
            <span>{{ form.timeType === 'duration_task' ? '结束' : '截止' }}时间（{{ timezone }}）</span>
            <input v-model="task.deadlineTime" type="datetime-local" />
          </label>
          <div class="field">
            <span>执行人</span>
            <div class="chip-row">
              <button
                v-for="m in activeMembers"
                :key="m.userId"
                class="chip-button"
                :class="{ active: task.assigneeUserIds.includes(m.userId) }"
                type="button"
                @click="() => {
                  const i = task.assigneeUserIds.indexOf(m.userId)
                  if (i >= 0) task.assigneeUserIds.splice(i, 1)
                  else task.assigneeUserIds.push(m.userId)
                }"
              >{{ m.nickname }}</button>
            </div>
          </div>
        </template>
      </div>
      <div class="ticket-actions">
        <button class="primary-button small" type="button" :disabled="breakdownCreating" @click="confirmBreakdown">
          {{ breakdownCreating ? '创建中…' : `确认创建 ${breakdownTasks.filter(t => t.selected).length} 条` }}
        </button>
        <button class="ghost-button small" type="button" :disabled="breakdownCreating" @click="breakdownOpen = false">取消</button>
      </div>
    </section>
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
