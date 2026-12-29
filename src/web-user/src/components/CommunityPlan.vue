<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useCommunityClient } from '../stores/communityClient'
import { useCommunityStore, type CommunityPost } from '../stores/community'
import { dateKeyInTimezone } from '../utils/helpers'

interface Preview { timezone: string; dates: string[]; conflicts: string[]; conflictVersion: string; scores: { date: string; before: number; after: number }[] }
const props = defineProps<{ post: Pick<CommunityPost, "id"|"items">; initialStart?:string }>()
const app = useCommunityClient()
const community = useCommunityStore()
const emit=defineEmits<{imported:[]}>()
const start = ref(props.initialStart||dateKeyInTimezone())
const rows = ref(props.post.items.map((item, index) => ({ ...item, index, checked: true })))
const pending = ref(false)
const error = ref('')
const completed = ref(0)
const acceptConflicts = ref(false)
const preview = ref<Preview | null>(null)
const draft = computed(() => ({
  start: start.value,
  selected: rows.value.filter(row => row.checked).map(({ index, time, level }) => ({ index, time, level }))
}))
watch(draft, () => { preview.value = null; error.value = ''; acceptConflicts.value = false }, { flush: 'sync' })

function resetRows(light=false) {
  const selectedDays=new Set<number>()
  rows.value=props.post.items.map((item,index)=>{
    const checked=!light || !selectedDays.has(item.day)
    selectedDays.add(item.day)
    return {...item,index,checked}
  })
}
async function submit() {
  if (pending.value || !draft.value.selected.length) return
  if (preview.value?.conflicts?.length && !acceptConflicts.value) return
  pending.value = true
  error.value = ''
  const payload = draft.value
  const path = '/' + props.post.id
  try {
    if (!preview.value) {
      const data = await community.posts<Preview>(path + '/preview', 'POST', payload)
      if (draft.value === payload) preview.value = data
    } else {
      const ids = await community.posts<number[]>(path + '/import', 'POST', {
        ...payload, acceptedConflicts: acceptConflicts.value ? preview.value.conflictVersion : undefined
      })
      completed.value = ids.length
      emit("imported")
      void app.loadAll?.().catch(() => app.notify('导入已完成，请刷新日程查看'))
    }
  } catch (e) {
    if (preview.value) {
      preview.value = null
      acceptConflicts.value = false
    }
    error.value = e instanceof Error ? e.message : '操作失败'
  } finally { pending.value = false }
}
</script>

<template>
  <div v-if="completed" class="plan-block" role="status">
    已将 {{ completed }} 项加入「社区计划」分组。<RouterLink :to="app.schedulesPath || '/schedules'">查看个人日程</RouterLink>
  </div>
  <form v-else class="plan-block" @submit.prevent="submit">
    <fieldset :disabled="pending">
      <div class="row"><strong>选择要加入的事项</strong><label>开始日期 <input v-model="start" type="date" required /></label></div>
      <div class="row" v-if="rows.length>1">
        <button type="button" @click="resetRows()">恢复原计划</button>
        <button v-if="new Set(rows.map(row=>row.day)).size<rows.length" type="button" @click="resetRows(true)">每天只选首项</button>
        <small>已选 {{draft.selected.length}} 项 · {{rows.reduce((n,row)=>n+(row.checked?row.minutes:0),0)}} 分钟</small>
      </div>
      <div v-for="row in rows" :key="row.index" class="plan-row">
        <label class="item"><input v-model="row.checked" type="checkbox" /> 第 {{ row.day }} 天 · {{ row.title }}（{{ row.minutes }} 分钟）</label>
        <label>开始<input v-model="row.time" type="time" :disabled="!row.checked" required /></label>
        <label>疲劳度<select v-model.number="row.level" :disabled="!row.checked">
          <option v-for="n in 5" :key="n" :value="n">{{ n }} 级</option>
        </select></label>
      </div>
      <div v-if="preview" class="plan-preview" aria-live="polite">
        <strong>导入预览 · {{ preview.timezone }}</strong>
        <p v-for="s in preview.scores" :key="s.date" :class="{ elevated: s.after >= 70 }">
          {{ s.date }}　预计负荷 {{ s.before }} → {{ s.after }} 分 {{ s.after >= 70 ? ' · 建议留出休息时间' : '' }}
        </p>
        <p v-if="!preview.scores.length">{{ preview.dates.join('、') }} · 未启用疲劳评估</p>
        <div v-if="preview.conflicts?.length" class="conflicts">
          <strong>有时间冲突</strong>
          <p v-for="(conflict, i) in preview.conflicts" :key="i">{{ conflict }}</p>
          <label><input v-model="acceptConflicts" type="checkbox" /> 保留重叠的时间安排</label>
        </div>
        <p v-else-if="preview.conflicts" class="hint">与当前待办和本批其他事项没有时间冲突。</p>
        <p class="hint">将保存为独立的个人日程，同一开始日期仅可导入一次。在「导入记录」中可撤销未修改的整批日程。</p>
      </div>
      <p v-if="error" role="alert">{{ error }}</p>
      <button type="submit" class="primary" :disabled="!draft.selected.length || (!!preview?.conflicts?.length && !acceptConflicts)">
        {{ pending ? '处理中…' : preview ? '确认加入个人日程' : '预览日程与负荷' }}（{{ draft.selected.length }} 项）
      </button>
    </fieldset>
  </form>
</template>

<style scoped>
.conflicts { display:grid; gap:8px; padding:12px; margin-top:12px; border:1px solid var(--warning, #c48c30); border-radius:10px; font-size:14px }
.conflicts label { display:flex; align-items:center; gap:8px }
.conflicts input { width:16px; height:16px }
fieldset { padding:0; margin:0; border:0; min-width:0; display:grid; gap:12px }
.plan-row label.item { flex:1 1 185px; display:flex; gap:9px; align-items:center; align-self:center; font-size:14px; line-height:1.6; cursor:pointer }
.item input { width:16px; height:16px; margin:0; flex:none; accent-color:var(--primary) }
.plan-preview { display:grid; gap:8px; border-top:1px solid var(--border); padding-top:14px }
.plan-preview p { margin:0; line-height:1.6 }
.row label { display:flex; align-items:center; gap:8px; flex-wrap:wrap }
.elevated { color:var(--warning, #b45309) }
</style>
