<script setup lang="ts">
import ScheduleFiles from '@/components/ScheduleFiles.vue'
import { addReminder, parseQuick } from '@/utils/quickSchedule'
import { shiftDay } from '@/utils/planner'
import RecoveryControl from '@web/components/RecoveryControl.vue'
import { useCatStore } from '@/stores/cat'
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import RepeatRuleEditor from '@web/components/RepeatRuleEditor.vue'
import type { TeamTask, PageResult, Schedule, ScheduleForm, ScheduleLevel, TaskGroup, TimeType, UserProfile } from '@web/types'
import { dateKeyInTimezone, setDisplayTimezone, toDatetimeLocalInTimezone, toSchedulePayload } from '@web/utils/helpers'

const route = useRoute()
const router = useRouter()
const cat = useCatStore()
const auth = useAuthStore()
const toast = useToast()

const props = defineProps<{ editorId?: string; selectedDate?: string; copy?: Schedule; team?:TeamTask; defer?:boolean }>()
const emit = defineEmits<{ close: [saved: boolean]; linked:[id:number]; conflict:[] }>()
const scheduleId = computed(() => props.editorId || route.params.id)
const isEdit = computed(() => !!scheduleId.value && scheduleId.value !== 'new')
const quick = ref(props.editorId==='new' && !props.copy && !props.team)
const files = ref<File[]>([])
const fileBusy = ref(false)
const saveError = ref('')
const lead = ref(-1)
const typed = ref('')
const inferred = computed(()=>timezone.value ? parseQuick(typed.value,timezone.value) : null)
const pickedTime = ref(false)
const unrecognizedTime = computed(()=>!pickedTime.value && !inferred.value &&
  /^(今天|明天|后天|今晚|明晚|下周|上午|下午|中午|晚上|早上|\d+[:：点时]|\d+分钟后)/.test(typed.value.trim()))
const today = computed(()=>dateKeyInTimezone(Date.now(),timezone.value || undefined))
function interpret(){
  if(inferred.value){
    if(!pickedTime.value)form.value.startTime=inferred.value.time
    form.value.title=inferred.value.title
  }else form.value.title=typed.value
}
function pickDate(delta:number){
  pickedTime.value=true
  form.value.startTime=shiftDay(today.value,delta)+'T'+(form.value.startTime.slice(11)||'09:00')
}
function expand(){
  form.value.remindAt=addReminder(form.value.startTime,lead.value,timezone.value)
  quick.value=false
}
function close(saved: boolean) {
  if(!saved && (saving.value||fileBusy.value))return
  if (props.editorId) emit('close', saved)
  else if (window.history.state?.back) router.back()
  else router.replace('/schedule')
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
      error.value = '请先在「我的 → 模块分组」创建一个模块分组'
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
        remindAt: item.remindAt || item.pendingReminders?.length ? toDatetimeLocalInTimezone(item.remindAt || item.pendingReminders[0].remindAt, profile.timezone) : '',
        urgencyLevel: item.urgencyLevel,
        fatigueLevel: item.fatigueLevel ?? null,
        recoveryType: item.recoveryType,
        expectedMinutes: item.expectedMinutes ?? null,
        rrule: item.rrule || '',
        excludedDates: item.excludedDates ? [...item.excludedDates] : [],
        progressTrackingEnabled: item.progressTrackingEnabled ?? false,
      }
      initialRemindAt.value = form.value.remindAt
      if(props.defer){
        for(const field of ['startTime','endTime','deadlineTime','remindAt'] as const){
          const old=form.value[field]
          if(old)form.value[field]=shiftDay(old.slice(0,10),1)+old.slice(10)
        }
      }
    } else {
      form.value.groupId = String(groups.value[0].id)
      if(props.team) {
        const t=props.team
        const local=(s?:string|null)=>s?toDatetimeLocalInTimezone(s,profile.timezone):''
        const type=t.timeType || (t.deadlineTime?'deadline_task':'point_event')
        Object.assign(form.value,{ title:t.title, description:t.description || '', timeType:type,
          startTime:local(t.startTime),endTime:type==='duration_task'?local(t.deadlineTime):'',
          deadlineTime:local(t.deadlineTime), fatigueLevel:3 })
      } else if (props.copy) {
        const source=props.copy
        const local=(t:string)=>t?toDatetimeLocalInTimezone(t,profile.timezone):''
        Object.assign(form.value,{
          title:source.title,description:source.description,groupId:String(source.groupId||groups.value[0].id),
          timeType:source.timeType,startTime:local(source.startTime),endTime:local(source.endTime),
          deadlineTime:local(source.deadlineTime),urgencyLevel:source.urgencyLevel,fatigueLevel:source.fatigueLevel,
          expectedMinutes:source.expectedMinutes,recoveryType:source.recoveryType,
        })
      } else if (props.selectedDate) {
        const local = toDatetimeLocalInTimezone(new Date().toISOString(), profile.timezone)
        const hour = props.selectedDate === local.slice(0,10) ? Math.min(23, Number(local.slice(11,13)) + 1) : 9
        form.value.startTime = props.selectedDate + 'T' + String(hour).padStart(2,'0') + ':00'
        if(props.selectedDate===local.slice(0,10))form.value.startTime=toDatetimeLocalInTimezone(new Date(Date.now()+30*60000).toISOString(),profile.timezone)
        form.value.deadlineTime = props.selectedDate + 'T18:00'
      }
    }
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

const follows = computed(()=>{
  const t=props.team
  if(!t)return false
  const type=t.timeType || (t.deadlineTime?'deadline_task':'point_event')
  const same=(a:string,b?:string|null)=>!!b && a===toDatetimeLocalInTimezone(b,timezone.value)
  return form.value.timeType===type && (type==='deadline_task'?same(form.value.deadlineTime,t.deadlineTime):
    same(form.value.startTime,t.startTime) && (type!=='duration_task' || same(form.value.endTime,t.deadlineTime)))
})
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
  if (fileBusy.value || saving.value) return
  if(isEdit.value && files.value.length){toast.error('有附件未上传，请重试或移除');return}
  if(quick.value && unrecognizedTime.value){
    toast.error('请手动确认日期和时间后再创建')
    return
  }
  if(quick.value) form.value.remindAt=addReminder(form.value.startTime,lead.value,timezone.value)
  saveError.value=''
  const message = validate()
  if (message) { toast.error(message); return }
  if (saving.value) return
  saving.value = true
  try {
    const payload = toSchedulePayload(form.value, timezone.value)
    // Preserve the precise team timestamps when only text or other fields change.
    if(original.value?.sourceTeamTaskId && form.value.timeType===original.value.timeType){
      for(const field of ['startTime','endTime','deadlineTime'] as const){
        const source=original.value[field]
        if(source && form.value[field]===toDatetimeLocalInTimezone(source,timezone.value))payload[field]=source
      }
    }
    // 提醒时间：编辑时仅在有变化时提交，与 web 端口径一致
    const reminderChanged = form.value.remindAt !== initialRemindAt.value
    if (isEdit.value && !reminderChanged) delete payload.remindAt
    if (isEdit.value && reminderChanged && !form.value.remindAt) payload.remindAt=null

    if (props.team) {
      const source=props.team
      payload.teamTaskId=source.id
      payload.followTeamTime=follows.value
      if(follows.value){
        if(payload.timeType==='deadline_task')payload.deadlineTime=source.deadlineTime
        else payload.startTime=source.startTime
        if(payload.timeType==='duration_task')payload.endTime=source.deadlineTime
      }
      const created=await auth.authedRequest<{id:number}>('/schedules',{method:'POST',body:JSON.stringify(payload)})
      toast.success('已加入个人日程')
      emit('linked',created.id)
      return
    }
    if (!isEdit.value) {
      if(files.value.length){
        const data=new FormData()
        data.append('schedule',new Blob([JSON.stringify(payload)],{type:'application/json'}),'schedule.json')
        for(const file of files.value)data.append('files',file)
        await auth.authedRequest('/schedules/with-attachments',{method:'POST',body:data})
      }else await auth.authedRequest('/schedules', { method: 'POST', body: JSON.stringify(payload) })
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
    if(props.team && e.code===409){emit('conflict');return}
    saveError.value=e?.message || '保存失败，请重试'
    toast.error(saveError.value)
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="editor" :class="{panel:editorId}">
    <header class="page-header">
      <button class="back-button" type="button" :disabled="saving||fileBusy" @click="close(false)">取消</button>
      <h1>{{ isEdit ? '编辑日程' : team ? '加入个人日程' : quick ? '快速创建' : copy ? '复制日程' : '新建日程' }}</h1>
      <button class="primary-button" type="button" :disabled="loading || !!error || saving || aiParsing || fileBusy" @click="save">{{ saving ? '保存中' : saveError ? '重试' : team ? '加入' : quick ? '创建' : '保存' }}</button>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />

    <section v-else class="form-card">
      <div v-if="saveError" class="form-error" role="alert">{{ saveError }}</div>
      <section v-if="quick" class="card form-card compact">
        <label class="field"><span>安排什么？</span>
          <input v-model="typed" maxlength="120" placeholder="明天下午3点开会" @input="interpret" />
        </label>
        <small v-if="unrecognizedTime" class="recognized">时间还没识别出来，请在下方选择日期和时间。</small>
        <small v-else-if="inferred" class="recognized">{{pickedTime?'已选择':'已识别'}} · {{form.title || '请补充事项名称'}} · {{form.startTime.replace('T',' ')}}</small>
        <div class="chip-row">
          <button v-for="(label,i) in ['今天','明天','后天']" :key="label" type="button" class="chip-button" :class="{active:form.startTime.startsWith(shiftDay(today,i))}" @click="pickDate(i)">{{label}}</button>
        </div>
        <label class="field"><span>日期和时间</span><input type="datetime-local" v-model="form.startTime" @input="pickedTime=true"></label>
        <div class="pair">
          <label class="field"><span>模块</span><select v-model="form.groupId">
            <option v-for="g in groups" :key="g.id" :value="String(g.id)">{{g.name}}</option>
          </select></label>
          <label class="field"><span>提醒</span><select v-model="lead">
            <option :value="-1">不提醒</option><option :value="0">准时</option>
            <option v-for="n in [5,15,30,60]" :key="n" :value="n">提前{{n}}分钟</option>
          </select></label>
        </div>
        <button class="ghost-button more" type="button" @click="expand">更多设置 · 时段、重复、AI 解析 ›</button>
      </section>
      <template v-else>
      <div v-if="team" class="card team-note">
        <strong>{{team.title}}</strong>
        <small>团队时间 · {{team.startTime ? toDatetimeLocalInTimezone(team.startTime,timezone).replace('T',' ') : ''}} {{team.deadlineTime ? '截止 '+toDatetimeLocalInTimezone(team.deadlineTime,timezone).replace('T',' ') : ''}}{{!team.startTime&&!team.deadlineTime?'未指定':''}}</small>
        <small>{{follows?'当前时间将跟随团队改期':'使用个人时间，不跟随团队改期'}}。完成时会同步团队任务。</small>
      </div>
      <div v-if="original?.sourceTeamTaskId && original.followTeamTime" class="card-detail">修改个人排期后将不再跟随团队改期。</div>
      <div v-if="copy" class="card-detail">复制为独立日程，请核对时间。附件、提醒与团队关联不会复制。</div>
      <div v-if="defer" class="card-detail">已预填推迟一天的时间，确认后再保存。{{original?.sourceTeamTaskId?'改期后不再跟随团队时间。':''}}</div>
      <div v-if="isRecurringInstance"  class="scope-banner">
        <p class="card-detail">这是一条重复日程的实例，请选择修改范围：</p>
        <div class="chip-row">
          <button class="chip-button" :class="{ active: editScope === 'single' }" type="button" @click="editScope = 'single'">仅此一天</button>
          <button class="chip-button" :class="{ active: editScope === 'series' }" type="button" @click="editScope = 'series'">整个系列</button>
        </div>
      </div>

      <section class="card form-card">
      <label v-if="!team" class="field">
        <span>标题</span>
        <input v-model="form.title" type="text" maxlength="120" placeholder="要做什么？" />
      </label>

      <button
        v-if="!isEdit && !team"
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
      <RecoveryControl v-if="!team" :form="form" :request="auth.authedRequest"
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
          <button v-if="!team && !original?.sourceTeamTaskId"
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
      <section v-if="!team && !original?.sourceTeamTaskId && !form.recoveryType && (editScope === 'series' || !isRecurringInstance || showProgressToggle)" class="card form-card">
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
      </template>
      <ScheduleFiles v-if="!team" v-model="files" :id="original?.id" :disabled="saving" :recurring="!!form.rrule" @busy="fileBusy=$event"/>
    </section>
  </div>
</template>
<style scoped>
.team-note {display:grid;gap:8px;overflow-wrap:anywhere;background:var(--mist);color:var(--brand-strong)}
.pair {display:grid;grid-template-columns:1fr 1fr;gap:10px}
.compact,.compact input,.compact select {width:100%;min-width:0}
.compact .more,.recognized {color:var(--brand-strong);overflow-wrap:anywhere}
.more {font-size:14px}

.editor {min-height:100%;max-width:650px;margin:auto;background:var(--surface);padding:var(--safe-top) 14px calc(28px + var(--safe-bottom))}
.editor.panel {padding-top:0;min-height:0}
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
