<script setup lang="ts">
import RecoveryControl from '@web/components/RecoveryControl.vue'
import { useCatStore } from '@/stores/cat'
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import RepeatRuleEditor from '@web/components/RepeatRuleEditor.vue'
import type { PageResult, Schedule, ScheduleForm, ScheduleLevel, TaskGroup, TimeType, UserProfile } from '@web/types'
import { setDisplayTimezone, toDatetimeLocalInTimezone, toSchedulePayload } from '@web/utils/helpers'

const route = useRoute()
const router = useRouter()
const cat = useCatStore()
const auth = useAuthStore()
const toast = useToast()

const props = defineProps<{ editorId?: string; selectedDate?: string }>()
const emit = defineEmits<{ close: [saved: boolean] }>()
const scheduleId = computed(() => props.editorId || route.params.id)
const isEdit = computed(() => !!scheduleId.value && scheduleId.value !== 'new')
function close(saved: boolean) {
  if (props.editorId) emit('close', saved)
  else router.back()
}
const loading = ref(true)
const error = ref('')
const saving = ref(false)
const groups = ref<TaskGroup[]>([])
const timezone = ref('')
const initialRemindAt = ref('')
const original = ref<Schedule | null>(null)
// 重复日程编辑范围：single=仅此一天，series=整个系列
const editScope = ref<'single' | 'series'>('single')

const form = ref<ScheduleForm>({
  title: '',
  description: '',
  groupId: '',
  groupName: '',
  timeType: 'point_event',
  startTime: '',
  endTime: '',
  deadlineTime: '',
  remindAt: '',
  urgencyLevel: 3,
  fatigueLevel: null,
  expectedMinutes: null,
  rrule: '',
  excludedDates: [],
  progressTrackingEnabled: false,
})

const timeTypeOptions: Array<{ value: TimeType; label: string }> = [
  { value: 'point_event', label: '时间点' },
  { value: 'deadline_task', label: '截止任务' },
  { value: 'duration_task', label: '持续任务' },
]
const levelOptions: ScheduleLevel[] = [1, 2, 3, 4, 5]

/* ---------- AI 解析草稿（仅新建模式） ---------- */
const aiParsing = ref(false)

/** 分组推断：优先匹配 draft.groupName，其次在原文/标题中找分组名，与 web inferGroupId 一致。 */
function inferGroupId(draft: any, sourceText: string): string {
  const groupName = String(draft.groupName || '').trim()
  if (groupName) {
    const hit = groups.value.find(g => g.name === groupName || g.name.includes(groupName) || groupName.includes(g.name))
    if (hit) return String(hit.id)
  }
  const text = `${sourceText} ${draft.title || ''}`
  const fuzzy = groups.value.find(g => g.name && text.includes(g.name))
  return fuzzy ? String(fuzzy.id) : form.value.groupId
}

async function aiParse() {
  const sourceText = form.value.title.trim()
  if (!sourceText) { toast.error('请先输入标题再使用 AI 解析'); return }
  if (aiParsing.value) return
  aiParsing.value = true
  try {
    const result = await auth.authedRequest<{ draft?: any }>('/ai/schedules/parse', {
      method: 'POST',
      body: JSON.stringify({ text: sourceText }),
    })
    const draft = result.draft || {}
    // 时间类型推断与 web 一致：start+end → 持续任务；仅 deadline → 截止任务；否则取 draft.timeType
    const nextTimeType: TimeType = draft.startTime && draft.endTime
      ? 'duration_task'
      : draft.deadlineTime
        ? 'deadline_task'
        : ['point_event', 'deadline_task', 'duration_task'].includes(draft.timeType)
          ? draft.timeType
          : form.value.timeType
    // 草稿确认流程：解析结果先填入表单，由用户确认/修改后再保存
    form.value.title = draft.title || sourceText
    form.value.groupId = inferGroupId(draft, sourceText)
    form.value.timeType = nextTimeType
    form.value.startTime = draft.startTime ? toDatetimeLocalInTimezone(draft.startTime, timezone.value) : ''
    form.value.endTime = draft.endTime ? toDatetimeLocalInTimezone(draft.endTime, timezone.value) : ''
    form.value.deadlineTime = draft.deadlineTime ? toDatetimeLocalInTimezone(draft.deadlineTime, timezone.value) : ''
    if (draft.remindAt) form.value.remindAt = toDatetimeLocalInTimezone(draft.remindAt, timezone.value)
    form.value.description = draft.description || ''
    toast.success('已按 AI 解析填入，请确认后保存')
  } catch (e: any) {
    toast.error('AI 解析失败: ' + (e?.message || '服务不可用'))
  } finally {
    aiParsing.value = false
  }
}

const showProgressToggle = computed(() =>
  (form.value.timeType === 'deadline_task' || form.value.timeType === 'duration_task') && !form.value.rrule,
)
const isRecurringInstance = computed(() => !!(original.value?.rrule && original.value?.occurrenceDate))

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [profile, groupRes] = await Promise.all([
      auth.authedRequest<UserProfile>('/user/profile'),
      auth.authedRequest<PageResult<TaskGroup>>('/task-groups?scope=personal'),
    ])
    timezone.value = profile.timezone
    setDisplayTimezone(profile.timezone)
    groups.value = groupRes.list
    if (!groups.value.length) {
      error.value = '请先在网页端创建至少一个模块分组'
      return
    }

    if (isEdit.value) {
      const item = await auth.authedRequest<Schedule>(`/schedules/${scheduleId.value}`)
      original.value = item
      form.value = {
        title: item.title,
        description: item.description,
        groupId: item.groupId ? String(item.groupId) : String(groups.value[0].id),
        groupName: item.groupName,
        timeType: item.timeType,
        startTime: item.startTime ? toDatetimeLocalInTimezone(item.startTime, profile.timezone) : '',
        endTime: item.endTime ? toDatetimeLocalInTimezone(item.endTime, profile.timezone) : '',
        deadlineTime: item.deadlineTime ? toDatetimeLocalInTimezone(item.deadlineTime, profile.timezone) : '',
        remindAt: item.remindAt ? toDatetimeLocalInTimezone(item.remindAt, profile.timezone) : '',
        urgencyLevel: item.urgencyLevel,
        fatigueLevel: item.fatigueLevel ?? null,
        recoveryType: item.recoveryType,
        expectedMinutes: item.expectedMinutes ?? null,
        rrule: item.rrule || '',
        excludedDates: item.excludedDates ? [...item.excludedDates] : [],
        progressTrackingEnabled: item.progressTrackingEnabled ?? false,
      }
      initialRemindAt.value = form.value.remindAt
    } else {
      form.value.groupId = String(groups.value[0].id)
      if (props.selectedDate) {
        const local = toDatetimeLocalInTimezone(new Date().toISOString(), profile.timezone)
        const hour = props.selectedDate === local.slice(0,10) ? Math.min(23, Number(local.slice(11,13)) + 1) : 9
        form.value.startTime = props.selectedDate + 'T' + String(hour).padStart(2,'0') + ':00'
        form.value.deadlineTime = props.selectedDate + 'T18:00'
      }
    }
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

function validate(): string {
  if (!form.value.title.trim()) return '请输入标题'
  if (!form.value.groupId) return '请选择模块'
  if (form.value.timeType === 'point_event' && !form.value.startTime) return '请选择开始时间'
  if (form.value.timeType === 'deadline_task' && !form.value.deadlineTime) return '请选择截止时间'
  if (form.value.timeType === 'duration_task' && (!form.value.startTime || !form.value.endTime)) return '请选择开始和结束时间'
  if (form.value.timeType === 'duration_task' && form.value.endTime <= form.value.startTime) return '结束时间应晚于开始时间'
  if (form.value.fatigueLevel != null && !Number.isInteger(form.value.fatigueLevel)) return '疲劳等级必须是 1-5 的整数'
  return ''
}

async function save() {
  const message = validate()
  if (message) { toast.error(message); return }
  if (saving.value) return
  saving.value = true
  try {
    const payload = toSchedulePayload(form.value, timezone.value)
    // 提醒时间：编辑时仅在有变化时提交，与 web 端口径一致
    const reminderChanged = form.value.remindAt !== initialRemindAt.value
    if (isEdit.value && !reminderChanged) delete payload.remindAt

    if (!isEdit.value) {
      await auth.authedRequest('/schedules', { method: 'POST', body: JSON.stringify(payload) })
      cat.note()
      toast.success('日程已创建')
    } else if (isRecurringInstance.value && editScope.value === 'single') {
      // “仅此一天”：剔除系列字段，后端会把原日期写入 EXDATE
      delete payload.rrule
      delete payload.excludedDates
      await auth.authedRequest(`/schedules/${scheduleId.value}/occurrence`, { method: 'PUT', body: JSON.stringify(payload) })
      toast.success('已更新此实例')
    } else if (original.value?.seriesId && original.value?.rrule) {
      await auth.authedRequest(`/schedules/series/${original.value.seriesId}`, { method: 'PUT', body: JSON.stringify(payload) })
      toast.success('已更新整个系列')
    } else {
      await auth.authedRequest(`/schedules/${scheduleId.value}`, { method: 'PUT', body: JSON.stringify(payload) })
      toast.success('日程已更新')
    }
    close(true)
  } catch (e: any) {
    toast.error(e?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="editor" :class="{panel:editorId}">
    <header class="page-header">
      <button class="back-button" type="button" :disabled="saving" @click="close(false)">取消</button>
      <h1>{{ isEdit ? '编辑日程' : '新建日程' }}</h1>
      <button class="primary-button" type="button" :disabled="loading || !!error || saving || aiParsing" @click="save">{{ saving ? '保存中' : '保存' }}</button>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />

    <section v-else class="form-card">
      <div v-if="isRecurringInstance" class="scope-banner">
        <p class="card-detail">这是一条重复日程的实例，请选择修改范围：</p>
        <div class="chip-row">
          <button class="chip-button" :class="{ active: editScope === 'single' }" type="button" @click="editScope = 'single'">仅此一天</button>
          <button class="chip-button" :class="{ active: editScope === 'series' }" type="button" @click="editScope = 'series'">整个系列</button>
        </div>
      </div>

      <section class="card form-card">
      <label class="field">
        <span>标题</span>
        <input v-model="form.title" type="text" maxlength="120" placeholder="要做什么？" />
      </label>

      <button
        v-if="!isEdit"
        class="ghost-button small ai-parse-button"
        type="button"
        :disabled="aiParsing"
        @click="aiParse"
      >{{ aiParsing ? 'AI 解析中…' : '✧ 从标题识别时间和分组' }}</button>

      <label class="field">
        <span>模块分组</span>
        <select v-model="form.groupId">
          <option v-for="g in groups" :key="g.id" :value="String(g.id)">{{ g.name }}</option>
        </select>
      </label>

      </section>
      <section class="card form-card">
      <div class="field">
        <span>时间类型</span>
        <div class="chip-row">
          <button
            v-for="t in timeTypeOptions"
            :key="t.value"
            class="chip-button"
            :class="{ active: form.timeType === t.value }"
            type="button"
            @click="form.timeType = t.value"
          >{{ t.label }}</button>
        </div>
      </div>

      <label v-if="form.timeType !== 'deadline_task'" class="field">
        <span>开始时间（{{ timezone }}）</span>
        <input v-model="form.startTime" type="datetime-local" />
      </label>
      <label v-if="form.timeType === 'duration_task'" class="field">
        <span>结束时间（{{ timezone }}）</span>
        <input v-model="form.endTime" type="datetime-local" />
      </label>
      <label v-if="form.timeType === 'deadline_task'" class="field">
        <span>截止时间（{{ timezone }}）</span>
        <input v-model="form.deadlineTime" type="datetime-local" />
      </label>
      <label class="field">
        <span>提醒时间（可选）</span>
        <input v-model="form.remindAt" type="datetime-local" />
      </label>

      </section>
      <section class="card form-card">
      <RecoveryControl :form="form" :request="auth.authedRequest"
        :locked="!!isRecurringInstance || !!original?.sourceTeamTaskId || !!original?.progressTrackingEnabled || (!!original && original.status!=='pending')"/>
      <template v-if="!form.recoveryType">
      <div class="field">
        <span>紧急程度</span>
        <div class="chip-row">
          <button
            v-for="level in levelOptions"
            :key="level"
            class="chip-button"
            :class="{ active: form.urgencyLevel === level }"
            type="button"
            @click="form.urgencyLevel = level"
          >{{ level }}</button>
        </div>
      </div>

      <div class="field">
        <span>疲劳等级（自动时按预计时长推断）</span>
        <div class="chip-row">
          <button
            class="chip-button"
            :class="{ active: form.fatigueLevel == null }"
            type="button"
            @click="form.fatigueLevel = null"
          >自动</button>
          <button
            v-for="level in levelOptions"
            :key="level"
            class="chip-button"
            :class="{ active: form.fatigueLevel === level }"
            type="button"
            @click="form.fatigueLevel = level"
          >{{ level }}</button>
        </div>
      </div>

      </template>
      <label class="field">
        <span>{{ form.recoveryType ? '恢复时长' : '预计投入时长' }}（分钟，可选）</span>
        <input v-model.number="form.expectedMinutes" type="number" min="1" max="1440" placeholder="例如 60" />
      </label>

      <label class="field">
        <span>描述（可选）</span>
        <textarea v-model="form.description" rows="3"></textarea>
      </label>

      </section>
      <section v-if="!form.recoveryType && (editScope === 'series' || !isRecurringInstance || showProgressToggle)" class="card form-card">
      <RepeatRuleEditor
        v-if="editScope === 'series' || !isRecurringInstance"
        v-model:rrule="form.rrule"
        v-model:excluded-dates="form.excludedDates"
      />

      <label v-if="showProgressToggle" class="switch-row">
        <span>开启每日进度跟踪</span>
        <input v-model="form.progressTrackingEnabled" type="checkbox" role="switch" />
      </label>

      </section>
    </section>
  </div>
</template>
<style scoped>
.editor {min-height:100%;max-width:650px;margin:auto;background:var(--surface);padding:var(--safe-top) 14px calc(28px + var(--safe-bottom))}
.panel {padding-top:0}
header {position:sticky;top:0;z-index:2;background:var(--surface);padding:14px 0;align-items:center}
.panel header:before {content:"";width:38px;height:4px;border-radius:8px;background:var(--border);position:absolute;top:6px;left:calc(50% - 19px)}
header h1 {font-size:18px}
header button {min-width:64px;min-height:44px}
.card {border-radius:20px;padding:16px}
.field {min-width:0;gap:8px}
.field>span {font-size:14px;font-weight:600;color:var(--text)}
.field input,.field select,.field textarea {min-width:0;max-width:100%;background:var(--surface);min-height:46px}
.field input[type=text] {font-size:18px;font-weight:600}
.chip-row {flex-wrap:wrap;gap:5px}
.chip-button {flex:1;min-width:44px;min-height:44px;padding:0 4px;border-radius:12px;white-space:nowrap}
.chip-button.active {background:#137969;color:white}
.ai-parse-button {color:var(--brand-strong);background:var(--mist);min-height:44px}
:deep(.repeat-block) {min-width:0;border:0;padding:0}
:deep(.repeat-block input),:deep(.repeat-block select) {min-width:0;max-width:100%}
:deep(.exdate-row) {flex-wrap:wrap}
</style>
