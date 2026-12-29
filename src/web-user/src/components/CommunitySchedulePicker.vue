<script setup lang="ts">
import { ref, watch } from 'vue'
import { CalendarPlus } from 'lucide-vue-next'
import { useCommunityClient } from '../stores/communityClient'
import { getDisplayTimezone } from '../utils/helpers'
import type { PlanItem } from '../stores/community'

const props = defineProps<{remaining:number;startOpen:boolean}>()
const emit = defineEmits<{add:[items:PlanItem[]]}>()
const app = useCommunityClient()
type Candidate = Omit<PlanItem,'title'> & {privateLabel:string}
const today = new Intl.DateTimeFormat('sv-SE',{timeZone:getDisplayTimezone()}).format(new Date())
const start=ref(today), end=ref(today)
const open=ref(props.startOpen), loading=ref(false), error=ref('')
const rows=ref<Candidate[]>([]), checked=ref<number[]>([])
let seq=0
async function load() {
  const ticket=++seq
  rows.value=[]
  checked.value=[]
  error.value=''
  loading.value=false
  if (!open.value) return
  if (!start.value || !end.value || end.value<start.value || Date.parse(end.value)-Date.parse(start.value)>6*86400000) {
    error.value='请选择连续 1 至 7 天'
    return
  }
  loading.value=true
  try {
    const result=await app.request<Candidate[]>('/community/schedule-candidates?start='+start.value+'&end='+end.value)
    if(ticket===seq) rows.value=result
  } catch(e) {
    if(ticket===seq) error.value=e instanceof Error?e.message:'读取日程失败'
  } finally { if(ticket===seq) loading.value=false }
}
watch([start,end,open],load,{immediate:true})
function add() {
  const items=rows.value.filter((_,i)=>checked.value.includes(i)).map(({day,time,minutes,level})=>({
    title:'',day,time,minutes,level
  }))
  if(items.length && items.length<=props.remaining) {
    emit('add',items)
    open.value=false
  }
}
</script>
<template>
  <div class="picker">
    <button type="button" :aria-expanded="open" :disabled="!remaining" @click="open=!open">
      <CalendarPlus :size="16"/> {{open?'收起我的日程':'从我的日程选择'}}
    </button>
    <section v-if="open" class="plan-block">
      <strong>选择日期与事项</strong>
      <p class="hint">只列出本人的普通日程，首日转换成第 1 天。原标题仅自己可见，加入后请另写公开标题。备注、团队资料和附件不会带入。</p>
      <div class="row">
        <label>从 <input type="date" v-model="start" @change="end=start"/></label>
        <label>至 <input type="date" v-model="end" :min="start"/></label>
      </div>
      <p v-if="loading">正在读取…</p>
      <p v-else-if="error" role="alert">{{error}}</p>
      <p v-else-if="!rows.length">这段时间没有可分享的个人日程，换个日期试试。</p>
      <div v-else class="choices">
        <label v-for="(row,i) in rows" :key="i">
          <input type="checkbox" v-model="checked" :value="i" :disabled="!checked.includes(i)&&checked.length>=remaining"/>
          <span>{{row.privateLabel}}<small>第 {{row.day}} 天 · {{row.time}} · {{row.minutes}} 分钟 · {{row.level}} 级</small></span>
        </label>
      </div>
      <small>无时长时默认 30 分钟，跨日时长截到当天 23:59。请在预览前核对时间。</small>
      <button type="button" class="primary" :disabled="!checked.length" @click="add">加入草稿（{{checked.length}}）</button>
    </section>
  </div>
</template>
<style scoped>
.picker,.picker section { display:grid; gap:10px }
.choices { max-height:260px; overflow:auto }
.choices label { display:flex; gap:12px; align-items:center; border-bottom:1px solid var(--border); padding:10px 0; cursor:pointer }
.choices input { width:18px; flex-shrink:0 }
small { display:block; color:var(--muted-strong); margin-top:4px }
</style>
