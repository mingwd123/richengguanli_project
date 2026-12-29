<script setup lang="ts">
import { computed, ref, watch, onMounted } from 'vue'
import { Sparkles, X, ArrowRight, Pin, CalendarClock, MessageCircle, ChartNoAxesColumn, Undo2, Check, ChevronRight } from 'lucide-vue-next'

type Move = { delta:number; id:number; title:string; from:string; to:string; end:string; reason:string }
type Plan = {
  source:'ai'|'local'|'empty'|'intent'|'error'; error?:string; model?:string; summary?:string; analyzed?:number
  date:string; zone:string; todayLoad:number; capacity:number; score:number|null; dynamicScore?:number|null; predicted:number|null; gap:number; gentle:boolean; token?:string
  moves:Move[]; kept:{title:string;time:string;reason:string}[]
  filter?:{keyword:string;from:string;to:string;maxUrgency:number;target?:string;at?:string}
}
type Undo = {token?:string;count?:number}
type Review = {source:string;summary?:string;error?:string;facts:Record<string,string|number>}
const props = defineProps<{
  request:<T>(path:string,options?:RequestInit)=>Promise<T>
  bare?:boolean
  report?:boolean
  tired?:boolean
}>()
const emit = defineEmits<{updated:[]}>()
const dialog = ref<HTMLDialogElement>()
const tabs = [
  {key:'plan',label:'排程',icon:CalendarClock},
  {key:'chat',label:'对话',icon:MessageCircle},
  {key:'review',label:'复盘',icon:ChartNoAxesColumn},
]
const tab = ref('plan')
const mode = ref('today')
const style = ref('balanced')
const text = ref('')
const begin = ref('08:00')
const stop = ref('21:00')
const period = ref('day')
const selected = ref<number[]>([])
const plan = ref<Plan>()
const projected = computed(()=>{
  const p=plan.value
  if (!p?.capacity) return null
  const delta=p.moves.reduce((sum,m)=>selected.value.includes(m.id)?sum+m.delta:sum,0)
  return Math.max(0,Math.min(100,Math.round((p.todayLoad+delta)*75/p.capacity)))
})
const review = ref<Review>()
const undo = ref<Undo>({})
const askUndo = ref(false)
const overdue = ref(0)
let updated = false
function refreshParent() {
  if (updated) {updated=false;emit('updated')}
  text.value=''
}
async function status() {
  const data = await props.request<{undo:Undo;overdue:number}>(base+'status')
  undo.value=data.undo
  overdue.value=data.overdue
}
onMounted(()=>{if(!props.report && !props.bare) void status().catch(()=>{})})
const pending = ref('')
const error = ref('')
const notice = ref('')
const base = '/ai/assistant/'
const when = computed(()=>new Intl.DateTimeFormat('zh-CN',{ timeZone:plan.value?.zone, month:'2-digit', day:'2-digit',hour:'2-digit',minute:'2-digit',hourCycle:'h23' }))
function fmt(value:string) {return when.value.format(new Date(value))}
function reset() {
  plan.value = undefined
  selected.value = []
  askUndo.value = false
  error.value = notice.value = ''
}
watch([style,text,begin,stop,mode],reset)
function post<T>(op:string,data:unknown) {
  return props.request<T>(base+op,{method:'POST',body:JSON.stringify(data)})
}
async function run(name:string, action:()=>Promise<void>) {
  if (pending.value) return
  error.value = notice.value = ''
  pending.value = name
  try { await action() }
  catch(e:any) { error.value = e?.message || '暂时无法连接，请重试' }
  finally { pending.value = '' }
}
async function open() {
  dialog.value?.showModal()
  reset()
  mode.value = 'today'
  tab.value = props.report ? 'review' : 'plan'
  style.value = props.tired ? 'gentle' : 'balanced'
  review.value = undefined
  undo.value = {}
  await run('加载中',status)
  if (props.report && dialog.value?.open && !error.value) await summarize(false)
}
function changeTab(key:string) {
  reset()
  tab.value = key
  if (key==='review' && !review.value) void summarize(false)
}
function preview(local=false) {
  reset()
  return run(local?'正在计算空档':'正在请求 AI 分析',async()=>{
    const data = await post<Plan>(local?'preview?local=true':'preview',{mode:tab.value==='chat'?'chat':mode.value,style:tab.value==='chat'?'balanced':style.value,
      begin:begin.value,stop:stop.value,text:tab.value==='chat'?text.value.trim():undefined})
    if (data.error) {
      error.value = data.error + '。未生成 AI 方案，可重试或选择本地排程。'
      return
    }
    plan.value = data
    selected.value = data.moves.map(m=>m.id)
  })
}
function commit(revert:boolean) {
  return run(revert?'正在撤销':'正在保存',async()=>{
    const data = await post<{count:number;undo:Undo}>(revert?'undo':'apply',
      revert?{token:undo.value.token}:{token:plan.value?.token,ids:selected.value})
    reset()
    undo.value = data.undo
    review.value = undefined
    notice.value = '已'+(revert?'撤销':'调整')+' '+data.count+' 项日程'
    updated=true
    await status().catch(()=>{})
  })
}
function summarize(generate:boolean) {
  return run(generate?'正在生成复盘':'加载中',async()=>{
    review.value=undefined
    review.value=await post<Review>('review?period='+period.value+'&generate='+generate,{})
  })
}
defineExpose({open})
</script>

<template>
  <div class="assistant-host" :style="bare?{display:'contents'}:undefined">
    <button v-if="!bare" type="button" class="assistant-launch" @click="open">
      <Sparkles :size="18"/>
      <strong>{{ report?'AI 复盘':'AI 助手' }}</strong>
      <span>{{ report?'今日总结 · 本周复盘':tired?'有点累？帮你调轻安排':overdue?overdue+' 项逾期 · 帮我安排':'规划今天 · 调整日程' }}</span>
      <ChevronRight :size="16"/>
    </button>
    <dialog ref="dialog" @keydown.esc.stop class="planner-dialog" aria-label="AI 助手" @close="refreshParent" @cancel="pending && $event.preventDefault()">
      <div class="planner-shell">
        <header class="planner-title">
          <Sparkles :size="21"/><strong>AI 助手</strong>
          <button type="button" aria-label="关闭助手" :disabled="!!pending" @click="dialog?.close()"><X :size="20"/></button>
        </header>
        <nav class="planner-tabs" aria-label="助手功能">
          <button v-for="t in tabs" :key="t.key" type="button" :disabled="!!pending" :aria-pressed="tab===t.key" @click="changeTab(t.key)">
            <component :is="t.icon" :size="16"/>{{ t.label }}
          </button>
        </nav>
        <div class="planner-scroll">
          <fieldset :disabled="!!pending">
            <div v-if="undo.token" class="planner-undo">
              <span>{{ askUndo?'恢复调整前的时间？':'上次调整 '+undo.count+' 项 · 30 分钟内可撤销' }}</span>
              <button type="button" @click="askUndo?commit(true):askUndo=true"><Undo2 :size="14"/>{{ askUndo?'确认撤销':'撤销' }}</button>
              <button v-if="askUndo" type="button" @click="askUndo=false">取消</button>
            </div>
            <template v-if="tab!=='review'">
              <button type="button" v-if="tab==='plan' && overdue && mode!=='overdue'" @click="mode='overdue'">近 30 天有 {{ overdue }} 项已过时间，查看逾期事项 ›</button>
              <div v-if="tab==='plan'" class="planner-options">
                <label>安排范围
                  <select v-model="mode">
                    <option value="today">规划今天</option><option value="remaining">重排剩余时间</option><option value="overdue">处理逾期事项</option>
                  </select>
                </label>
                <label>安排偏好
                  <select v-model="style">
                    <option value="balanced">均衡</option><option value="efficient">效率优先</option>
                    <option value="gentle">轻松</option><option value="deadline">原时间优先</option>
                  </select>
                </label>
              </div>
              <template v-else>
                <label>想怎么调整已有日程？
                  <textarea v-model="text" maxlength="500" rows="3" placeholder="把今天不紧急的事项移到明天"></textarea>
                </label>
                <div class="planner-examples">
                  <button v-for="example in ['今天只保留紧急事项，其他移到明天','把明天的学习移到晚上八点']" :key="example" type="button" @click="text=example">{{ example }}</button>
                </div>
                <small>仅将输入的文字交给当前 AI 服务理解。可调整未来 14 天的安排。</small>
              </template>
              <div class="planner-options">
                <label>每天可用时间<input type="time" v-model="begin"/></label>
                <label>结束时间<input type="time" v-model="stop"/></label>
              </div>
              <small v-if="tab==='plan'">{{ mode==='overdue'?'检查近 30 天未完成的安排。':mode==='remaining'?'保留已经过去和正在进行的安排。':'包含今天已错过的事项。' }}空档不足时最多顺延 6 天。</small>
              <small>保留团队、重复、恢复、截止和已识别的固定事项。点状日程按预计时长占位，未填写时按 30 分钟。请取消勾选不能移动的安排。</small>
              <small v-if="tab==='plan'">AI 根据时长、紧急度、时间和负荷决定先后顺序。仅发送编号和排程数据，不发送标题、正文或附件。</small>
              <div class="planner-actions">
              <button class="planner-primary" type="button" :disabled="!begin || !stop || stop<=begin || (tab==='chat' && !text.trim())" @click="preview()">
                <Sparkles :size="16"/>{{ tab==='chat'?'理解指令并预览':plan?'AI 重新规划':'AI 规划并预览' }}
              </button>
              <button v-if="tab==='plan'" type="button" :disabled="!begin || !stop || stop<=begin" @click="preview(true)">本地排程</button>
              </div>
              <small v-if="stop<=begin">结束时间需要晚于开始时间。</small>
              <template v-if="plan">
                <div class="planner-summary">
                  <strong v-if="plan.source==='ai'">AI 规划 · {{ plan.model }} · 分析 {{ plan.analyzed }} 项</strong>
                  <strong v-else-if="plan.source==='intent'">AI 解析 · 系统校验时间</strong>
                  <strong v-else-if="plan.source==='empty'">没有可移动的事项，未调用 AI</strong>
                  <strong v-else>本地排程 · 未调用 AI</strong>
                  <p v-if="plan.summary">{{ plan.summary }}</p>
                  <div v-if="plan.source!=='empty'">{{ plan.gentle?'轻松安排':'安排预览' }} · {{ plan.moves.length }} 项可调整</div>
                  <small v-if="plan.predicted!=null">今日预计 {{ plan.predicted }}<template v-if="plan.moves.length && projected!==null"> → {{ projected }}</template> 分 · {{ plan.score!=null?'自评 '+plan.score+' 分':'尚未自评' }}<template v-if="plan.dynamicScore!=null"> · 动态 {{plan.dynamicScore}} 分</template></small>
                  <small>间隔至少 {{ plan.gap }} 分钟 · {{ plan.zone }}</small>
                  <small v-if="plan.filter">匹配 {{ plan.filter.from }} 至 {{ plan.filter.to }} · {{ plan.filter.keyword||'全部事项' }} · 紧急度 ≤ {{ plan.filter.maxUrgency }}</small>
                </div>
                <p v-if="!plan.moves.length && !plan.kept.length">没有符合条件的日程，可以换个范围再试。</p>
                <label v-for="item in plan.moves" :key="item.id" class="planner-move">
                  <input type="checkbox" v-model="selected" :value="item.id"/>
                  <span><strong>{{ item.title }}</strong><small>{{ fmt(item.from) }} · {{ item.reason }}</small>
                    <b><ArrowRight :size="14"/>{{ fmt(item.to) }} – {{ fmt(item.end).slice(-5) }}</b>
                  </span>
                </label>
                <details v-if="plan.kept.length" :open="!plan.moves.length">
                  <summary><Pin :size="14"/> 保留原安排 · {{ plan.kept.length }} 项</summary>
                  <div v-for="(item,i) in plan.kept" :key="i" class="planner-kept">{{ item.title }}<small>{{ fmt(item.time) }} · {{ item.reason }}</small></div>
                </details>
              </template>
            </template>
            <template v-else>
              <div class="planner-options">
                <button type="button" v-for="p in ['day','week']" :key="p" :aria-pressed="period===p" @click="period=p;review=undefined;summarize(false)">
                  {{ p==='day'?'今日总结':'本周复盘' }}
                </button>
              </div>
              <template v-if="review">
                <div class="planner-facts">
                  <div v-for="(value,key) in review.facts" :key="key"><small>{{ key }}</small><strong>{{ value }}</strong></div>
                </div>
                <div class="planner-summary">
                  <strong>{{ review.source }}</strong>
                  <p v-if="review.error" role="alert">{{ review.error }}，未生成 AI 复盘。</p>
                  <p v-else-if="review.summary">{{ review.summary }}</p>
                  <button v-if="Number(review.facts['已过期未完成'])>0" type="button" @click="changeTab('plan');mode='overdue'">转到逾期处理 ›</button>
                </div>
              </template>
              <small>总结个人日程和恢复情况，仅向当前 AI 服务发送上述汇总数据。</small>
              <button class="planner-primary" type="button" @click="summarize(true)"><Sparkles :size="16"/>生成 AI 复盘</button>
            </template>
          </fieldset>
        </div>
        <div v-if="notice||error||pending" role="status" class="planner-state" :class="{failed:error}">{{ pending||error||notice }}</div>
        <footer v-if="plan?.moves.length">
          <button type="button" :disabled="!!pending" @click="selected=selected.length===plan.moves.length?[]:plan.moves.map(m=>m.id)">{{ selected.length===plan.moves.length?'全不选':'全选' }}</button>
          <button class="planner-primary" type="button" :disabled="!!pending||!selected.length" @click="commit(false)"><Check :size="16"/>确认调整 {{ selected.length }} 项</button>
        </footer>
      </div>
    </dialog>
  </div>
</template>

<style scoped>
.assistant-host {grid-column:1/-1;min-width:0;max-width:100%;margin:4px 0 12px;color:inherit;--ac:var(--ui-accent,#08766e);--bg:var(--ui-paper,#fff);--soft:var(--ui-soft,#eaf6f3);--line:var(--ui-line,#d4e7e3);--sub:var(--ui-muted,#516a68)}
.assistant-host button {display:inline-flex;align-items:center;justify-content:center;gap:6px;border:0;border-radius:10px;padding:9px 11px;background:transparent;color:var(--ac);font-size:14px;font-weight:600;min-width:0;min-height:38px;cursor:pointer;line-height:1.4}
.assistant-host button:hover:not(:disabled) {background:var(--soft);filter:brightness(.96)}
.assistant-host button:disabled {opacity:.55;cursor:default}
.assistant-host .assistant-launch {width:100%;background:linear-gradient(110deg,var(--soft),var(--bg));border:1px solid var(--line);padding:12px 15px;gap:9px;flex-wrap:wrap}
.assistant-launch span {color:var(--sub);font-size:12px;font-weight:400;margin-right:auto}
.planner-dialog {position:fixed;inset:0;margin:auto;padding:0;border:1px solid var(--line);border-radius:20px;color:inherit;background:var(--bg);width:min(540px,calc(100vw - 20px));max-width:none;max-height:none;box-shadow:0 20px 90px #10272530;font-size:14px;text-align:left;overflow:hidden}
.planner-dialog::backdrop {background:#10252570;backdrop-filter:blur(3px)}
.planner-shell {max-height:calc(100dvh - 32px - env(safe-area-inset-top) - env(safe-area-inset-bottom));display:flex;flex-direction:column;padding:14px 18px;box-sizing:border-box;gap:12px}
.planner-title,.planner-tabs,.planner-undo,.planner-shell footer,.planner-move b,.planner-examples {display:flex;align-items:center;gap:8px;flex-shrink:0}
.planner-title {color:var(--ac);font-size:18px}
.planner-title button,.planner-undo span {margin-right:0;margin-left:auto}
.planner-tabs {background:var(--soft);padding:4px;border-radius:12px}
.planner-tabs button {flex:1;padding:6px 4px}
.planner-tabs button[aria-pressed=true] {background:var(--bg);box-shadow:0 1px 5px #14242115}
.planner-scroll {min-height:0;overflow-y:auto;overscroll-behavior:contain}
.planner-scroll fieldset {min-width:0;padding:2px;margin:0;border:0;display:grid;grid-template-columns:minmax(0,1fr);gap:12px;overflow-wrap:anywhere}
.planner-shell small {display:block;color:var(--sub);font-size:12px;line-height:1.6;font-weight:400}
.planner-actions {display:flex;gap:4px;flex-wrap:wrap}
.planner-actions .planner-primary {flex:1}
.planner-summary p {margin:5px 0 8px}
.planner-options,.planner-facts {display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px}
.planner-shell label {display:grid;gap:6px;min-width:0;font-size:13px;font-weight:600}
.planner-shell :is(input[type=time],select,textarea) {width:100%;min-width:0;max-width:100%;box-sizing:border-box;min-height:42px;border:1px solid var(--line);border-radius:10px;background:var(--bg);color:inherit;padding:8px;font:inherit}
.planner-shell button.planner-primary,.planner-shell button.planner-primary:hover:not(:disabled) {background:#08776d;color:white;min-height:42px}
.planner-shell button.planner-primary:hover:not(:disabled) {background:#06665e}
.planner-summary,.planner-facts>div,.planner-options button[aria-pressed=true],.planner-state {padding:12px;background:var(--soft);border-radius:12px;line-height:1.7}
.planner-shell p {margin:0;white-space:pre-line;font:inherit}
.planner-shell .planner-move {grid-template-columns:20px minmax(0,1fr);gap:10px;align-items:center;padding:10px;border:1px solid var(--line);border-radius:12px;cursor:pointer}
.planner-move span {display:grid;gap:4px}
.planner-move input {width:17px;height:17px;min-height:0;margin:0;accent-color:var(--ac)}
.planner-move b,.planner-summary strong {color:var(--ac)}
.planner-shell summary {cursor:pointer;color:var(--sub)}
.planner-kept {border-bottom:1px solid var(--line);padding:10px 0}
.planner-state {padding:8px 10px;overflow-wrap:anywhere;max-height:18vh;overflow:auto}
.planner-state.failed {color:#b44c29}
.planner-shell footer {justify-content:space-between;border-top:1px solid var(--line);padding-top:10px}
.planner-examples,.planner-undo {flex-wrap:wrap;gap:4px}
.planner-examples button,.planner-undo button {min-height:32px;background:var(--soft);font-size:12px}
.planner-undo span {margin-left:0;margin-right:auto;color:var(--sub);font-size:12px}
@media(max-width:460px){.planner-shell{padding:10px 12px;gap:8px}.assistant-host .assistant-launch{padding:10px;gap:6px}.planner-options{gap:6px}}
</style>
