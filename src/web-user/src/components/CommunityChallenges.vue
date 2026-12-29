<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, ArrowUpRight, Award, BookOpen, CalendarPlus, Check, Clock, Focus, Moon, NotebookPen, RefreshCw, Sparkles, Sprout, Trophy, Users } from 'lucide-vue-next'
import { useCommunityClient } from '../stores/communityClient'
import type { PlanItem } from '../stores/community'
import CommunityPlan from './CommunityPlan.vue'
import DaiCat from './DaiCat.vue'

interface Entry {day:string;note:string;source:'manual'|'schedule'}
interface Card {
  challenge:{id:number;title:string;topic:string;description:string;badge:string;goal:number;minutes:number}
  state:'none'|'active'|'paused'|'left'
  joined:string|null
  participants:number
  entries:Entry[]
  scheduled:string[]
  completed:string[]
  planId:number
  items:PlanItem[]
}
interface Board {today:string;timezone:string;challenges:Card[]}
const props=defineProps<{draftKey:string}>()
const emit=defineEmits<{share:[];discussion:[tag:string];imports:[]}>()
const route=useRoute()
const router=useRouter()
const app=useCommunityClient()
const board=ref<Board>()
const busy=ref(false), error=ref(''), message=ref('')
const note=ref(''), day=ref(''), confirmDay=ref('')
const showPlan=ref(false), leaving=ref(false)
const icons=[BookOpen,Focus,Sparkles,NotebookPen,Sprout,Moon,Trophy]
const cards=computed(()=>board.value?.challenges||[])
const selected=computed(()=>cards.value.find(c=>c.challenge.id===Number(route.query.challenge)))
const joined=(c:Card)=>c.state==='active'||c.state==='paused'
const finished=(c:Card)=>c.entries.length>=c.challenge.goal
const mine=computed(()=>cards.value.filter(joined))
const earned=computed(()=>cards.value.filter(finished))
const today=computed(()=>board.value?.today||'')
const yesterday=computed(()=>today.value?new Date(Date.parse(today.value)-86400000).toISOString().slice(0,10):'')
const marked=(c:Card,d:string)=>c.entries.some(e=>e.day===d)
const canBackfill=computed(()=>!!selected.value?.joined && selected.value.joined<=yesterday.value && !marked(selected.value,yesterday.value))
const completeToday=computed(()=>mine.value.filter(c=>marked(c,today.value)).length)
const canSync=computed(()=>selected.value?.completed.includes(day.value))
const visible=computed(()=>{
  if(route.query.challenge==='mine')return mine.value
  if(route.query.challenge==='badges')return earned.value
  return [...cards.value].sort((a,b)=>Number(b.challenge.goal===1)-Number(a.challenge.goal===1))
})
const title=computed(()=>selected.value?.challenge.title||'挑战中心')
const menu=[['all','发现挑战'],['mine','我的挑战'],['badges','我的徽章']]
const firstOpen=computed(()=>{
  const card=selected.value
  if(!card||!today.value)return ''
  const now=new Intl.DateTimeFormat('en-GB',{hour:'2-digit',minute:'2-digit',timeZone:board.value?.timezone}).format(new Date())
  let start=Date.parse(today.value)+(now>=card.items[0].time?86400000:0)
  while(card.scheduled.includes(new Date(start).toISOString().slice(0,10)) || marked(card,new Date(start).toISOString().slice(0,10)))start+=86400000
  return new Date(start).toISOString().slice(0,10)
})
function go(to:string|number) {
  if(!busy.value)void router.push({path:'/community',query:{challenge:String(to)}})
}
function reset() {
  note.value=confirmDay.value=message.value=error.value=''
  showPlan.value=leaving.value=false
  day.value=today.value
}
watch(()=>route.query.challenge,reset)
async function refresh(){
  if(busy.value)return
  busy.value=true
  error.value=''
  try {
    const data=await app.request<Board>('/community/challenges')
    if(data.today!==today.value)day.value=data.today
    board.value=data
  } catch(e){error.value=e instanceof Error?e.message:'读取挑战失败'}
  finally {busy.value=false}
}
async function change(path:string,success:string,body?:object,remove=false) {
  const card=selected.value
  if(!card||busy.value)return
  const id=card.challenge.id
  busy.value=true
  error.value=message.value=''
  try {
    await app.request('/community/challenges/'+id+path,{method:remove?'DELETE':'PUT',body:JSON.stringify(body)})
    if(selected.value===card){reset();message.value=success}
  } catch(e){error.value=e instanceof Error?e.message:'操作失败';return}
  finally {busy.value=false}
  await refresh()
}
function membership(action:string,success:string) {
  return change('/membership?action='+action,success)
}
function record(){
  return change('/checkins',day.value===today.value?'今天已打卡，做得好！':'昨天的记录已补上。',{
    day:day.value,note:note.value.trim(),fromSchedule:!!canSync.value
  })
}
function undo(d:string){
  return change('/checkins?day='+d,'打卡已撤销，个人日程保持不变。',undefined,true)
}
function share(){
  const card=selected.value
  if(!card||!props.draftKey)return
  error.value=''
  try {
    if(localStorage.getItem(props.draftKey)){
      error.value='已有未发布的社区草稿，请先处理原草稿。你的打卡记录已保留。'
      return
    }
    const c=card.challenge
    localStorage.setItem(props.draftKey,JSON.stringify({
      kind:'打卡',title:c.title+' · 已坚持 '+card.entries.length+' 天',tags:c.topic,
      category:'习惯养成',items:[],content:'我的「'+c.title+'」挑战已完成 '+card.entries.length+' / '+c.goal+' 天。'+
        (finished(card)?'获得「'+c.badge+'」徽章！':'')
    }))
    emit('share')
  }catch{error.value='无法保存本机草稿，请检查浏览器存储。'}
}
onMounted(refresh)
defineExpose({refresh})
</script>

<template>
  <section class="challenge-hub" :aria-busy="busy">
    <div class="row">
      <button class="plain-button" @click="selected?go('all'):router.push('/community')">
        <ArrowLeft :size="16"/>{{selected?'挑战中心':'社区广场'}}
      </button>
      <button class="plain-button publish" :disabled="busy" @click="refresh"><RefreshCw :size="15"/>刷新</button>
    </div>
    <div class="challenge-hero">
      <div>
        <strong class="eyebrow"><Trophy :size="16"/> DAYLIANE　/　{{selected?selected.challenge.goal+' 天挑战':'一起坚持'}}</strong>
        <h2>{{title}}</h2>
        <p>{{selected?.challenge.description||'按自己的节奏慢慢来。休息一天，之前的进度也会保留。'}}</p>
        <div v-if="selected" class="row facts">
          <span><Clock :size="15"/>每次 {{selected.challenge.minutes}} 分钟</span>
          <span><Users :size="15"/>{{selected.participants}} 人参与</span>
        </div>
        <div v-else class="row facts">
          <span>参与 {{mine.length}}</span><span>今日打卡 {{completeToday}}</span><span>徽章 {{earned.length}}</span>
        </div>
      </div>
      <DaiCat class="challenge-cat" :pose="0" :reaction="selected&&(marked(selected,today)||finished(selected))?'celebrate':'wave'"/>
    </div>
    <p v-if="error" role="alert">{{error}}</p>
    <p v-if="message" class="result" role="status">{{message}}</p>
    <template v-if="board&&!selected">
      <div class="row sections">
        <button v-for="[key,name] in menu" :key="key" :aria-pressed="route.query.challenge===key" @click="go(key)">{{name}}</button>
      </div>
      <div v-if="!visible.length" class="community-card empty">
        <Award :size="32"/><h2>{{route.query.challenge==='mine'?'还没有加入挑战':'达成目标后，徽章会出现在这里'}}</h2>
        <button class="primary" @click="go('all')">去发现挑战</button>
      </div>
      <div class="challenges">
        <button v-for="card in visible" :key="card.challenge.id" type="button" class="challenge-card" :class="{starter:card.challenge.goal===1 && route.query.challenge==='all'}"
          :data-tone="card.challenge.id%3" @click="go(card.challenge.id)">
          <span class="card-top">
            <span class="symbol"><component :is="finished(card)?Award:icons[card.challenge.id-1]" :size="22"/></span>
            {{card.challenge.goal}} 天 · {{card.challenge.minutes}} 分钟
            <ArrowUpRight class="publish" :size="18"/>
          </span>
          <strong>{{route.query.challenge==='badges'?card.challenge.badge:card.challenge.title}}</strong>
          <span class="intro">{{card.challenge.description}}</span>
          <progress v-if="joined(card)" :value="card.entries.length" :max="card.challenge.goal" :aria-label="card.challenge.title"/>
          <span class="card-foot">
            <span>{{joined(card)?card.entries.length+' / '+card.challenge.goal+' 天':card.participants+' 人参与'}}</span>
            <b>{{finished(card)?'已达成':card.state==='paused'?'已暂停':!joined(card)?'查看挑战':marked(card,today)?'今日已打卡':'去打卡'}}</b>
          </span>
        </button>
      </div>
    </template>
    <template v-else-if="selected && board">
      <div class="challenge-columns">
        <article class="community-card journey">
          <div class="row">
            <h2>{{finished(selected)?'挑战达成！':joined(selected)?'我的进度':'挑战目标'}}</h2>
            <strong class="publish">{{selected.entries.length}} / {{selected.challenge.goal}} 天</strong>
          </div>
          <div class="steps" aria-label="累计打卡进度">
            <span v-for="i in selected.challenge.goal" :key="i" :class="{filled:i<=selected.entries.length}">
              <Check v-if="i<=selected.entries.length" :size="16"/><template v-else>{{i}}</template>
            </span>
          </div>
          <div class="award" :class="{earned:finished(selected)}"><Award :size="24"/>{{finished(selected)?'已获得':'完成可获得'}}「{{selected.challenge.badge}}」</div>
          <template v-if="!joined(selected)">
            <p>累计 {{selected.challenge.goal}} 个打卡日即可完成，没有截止日期。加入不会创建日程或发布动态。</p>
            <button class="primary" :disabled="busy" @click="membership('join','已加入，随时可以开始。')">{{selected.state==='left'?'重新加入并保留进度':'加入挑战'}}</button>
          </template>
          <template v-else-if="selected.state==='paused'">
            <p>挑战已暂停，已记录的天数会保留。已创建的日程仍可在个人日程中管理。</p>
            <button class="primary" :disabled="busy" @click="membership('resume','已继续挑战。')">继续挑战</button>
          </template>
          <template v-else-if="!finished(selected)">
            <div class="row">
              <button v-if="!marked(selected,today)" :aria-pressed="day===today" @click="day=today">今天</button>
              <strong v-else>今天已打卡</strong>
              <button v-if="canBackfill" :aria-pressed="day===yesterday" @click="day=yesterday">补记昨天</button>
            </div>
            <form v-if="!marked(selected,day)" @submit.prevent="record">
              <label>私人心得（可选）
                <textarea v-model="note" maxlength="240" rows="3" placeholder="记录一件今天的小收获…"/>
              </label>
              <small>{{day}} · {{board.timezone}} · 每天一次，心得仅自己可见</small>
              <button class="primary" type="submit" :disabled="busy">{{canSync?'关联日程已完成，确认打卡':day===today?'今日打卡':'确认补记昨天'}}</button>
            </form>
          </template>
          <button v-if="selected.entries.length" :disabled="busy" @click="share">分享进度到社区</button>
          <small v-if="selected.entries.length">分享只生成可编辑草稿，不带入私人心得、日程或疲劳数据。</small>
        </article>
        <section class="community-card options">
          <h2>挑战安排</h2>
          <button class="plain-button" @click="emit('discussion',selected.challenge.topic)"># {{selected.challenge.topic}} · 看大家的动态</button>
          <template v-if="joined(selected)">
            <p v-if="selected.scheduled.length">最近已安排 {{selected.scheduled.slice(0,3).join('、')}}{{selected.scheduled.length>3?' 等日期':''}}</p>
            <button v-if="selected.state==='active'&&!finished(selected)" :aria-expanded="showPlan" @click="showPlan=!showPlan">
              <CalendarPlus :size="17"/>{{showPlan?'收起日程安排':'安排到个人日程'}}
            </button>
            <RouterLink :to="app.schedulesPath||'/schedules'">查看个人日程 ›</RouterLink>
            <button class="plain-button" @click="emit('imports')">导入记录与撤销</button>
            <div v-if="!finished(selected)" class="row">
              <button v-if="selected.state==='active'" :disabled="busy" @click="membership('pause','已暂停，已有日程不受影响。')">暂停挑战</button>
              <button class="plain-button" @click="leaving=!leaving">{{leaving?'取消退出':'退出挑战'}}</button>
            </div>
            <template v-if="leaving">
              <p>退出后保留打卡记录和个人日程。重新加入时，可继续之前的进度。</p>
              <button :disabled="busy" @click="membership('leave','已退出，保留原有记录。')">确认退出</button>
            </template>
          </template>
          <small>休息日无需操作。补记仅限加入后的昨天。完成日程后请回到这里确认打卡。</small>
        </section>
      </div>
      <section v-if="showPlan && selected.state==='active' && !finished(selected)" class="community-card">
        <h2>选择挑战日程</h2>
        <p class="hint">每次安排最多 7 天，可取消勾选休息日。时间与强度可改，确认导入后才会写入个人日程。</p>
        <CommunityPlan :post="{id:selected.planId,items:selected.items.slice(0,selected.challenge.goal-selected.entries.length)}"
          :initial-start="firstOpen" @imported="refresh"/>
      </section>
      <section v-if="selected.entries.length" class="community-card">
        <div class="row"><h2>我的打卡记录</h2><small>仅自己可见 · 按账号时区</small></div>
        <article v-for="log in selected.entries" :key="log.day" class="log">
          <div class="row">
            <strong>{{log.day}}</strong><small>{{log.source==='schedule'?'来自日程':'手动打卡'}}</small>
            <button v-if="selected.state==='active' && (log.day===today||log.day===yesterday)" class="plain-button publish" @click="confirmDay=confirmDay===log.day?'':log.day">{{confirmDay===log.day?'取消':'撤销打卡'}}</button>
          </div>
          <p v-if="log.note">{{log.note}}</p>
          <div v-if="confirmDay===log.day" class="row">撤销会删除当天心得并重新计算徽章。<button :disabled="busy" @click="undo(log.day)">确认撤销</button></div>
        </article>
      </section>
    </template>
    <p v-else-if="busy" role="status">正在读取挑战…</p>
  </section>
</template>

<style scoped>
.challenge-hub,.journey form {display:grid;grid-template-columns:minmax(0,1fr);gap:16px}
.challenge-hub {max-width:1050px;margin:auto}
.challenge-hub p {margin:0;line-height:1.7}
.challenge-hub a,.challenge-hub .result {color:var(--primary);font-weight:600}
.challenge-hub small,.challenge-hub .intro {color:var(--muted-strong);line-height:1.6;font-size:13px}
.challenge-hero {border:1px solid var(--border);border-radius:22px;display:grid;grid-template-columns:1fr min(25%,172px);align-items:center;gap:10px;
 padding:18px 32px;background:linear-gradient(125deg,var(--surface),var(--primary-soft))}
.challenge-hero .eyebrow,.facts span,.award,.card-top,.card-foot {display:flex;gap:7px;align-items:center}
.challenge-hero .eyebrow {font-size:12px;letter-spacing:1px;color:var(--primary)}
.challenge-cat {width:100%;max-height:150px}
.challenge-hero h2 {font-size:26px;margin:8px 0}
.challenge-hero p,.options p {font-size:14px;color:var(--muted-strong)}
.challenge-hero .facts {margin-top:14px;font-size:13px;color:var(--primary);font-weight:600}
.challenges {display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px}
.challenge-hub button.challenge-card {background:var(--surface);border:1px solid var(--border);border-radius:18px;display:flex;align-items:stretch;flex-direction:column;
 padding:20px;gap:10px;height:auto;white-space:normal;text-align:left;box-shadow:var(--shadow-soft);transition:border-color .18s,transform .18s}
.challenge-hub .challenge-card:hover {border-color:var(--primary);transform:translateY(-2px)}
.card-top,.card-foot {font-size:13px;color:var(--muted-strong);font-weight:500}
.card-top .symbol {display:grid;place-items:center;border-radius:14px;width:43px;height:43px;background:var(--primary-soft);color:var(--primary)}
[data-tone="2"] .symbol {color:#855018;background:#ffebc5}
[data-tone="0"] .symbol {color:#5e58ab;background:#eae9fd}
.challenge-card strong {font-size:19px;color:var(--text)}
.challenge-card .intro {flex:1;font-weight:400}
.card-foot {justify-content:space-between;padding-top:10px;border-top:1px solid var(--border-soft)}
.card-foot b {color:var(--primary)}
progress {width:100%;height:7px;accent-color:var(--primary)}
.challenge-hub button[aria-pressed=true],.award.earned {color:var(--primary);border-color:var(--primary);background:var(--primary-soft);font-weight:700}
.challenge-columns {display:grid;grid-template-columns:minmax(0,1.6fr) minmax(270px,1fr);gap:16px;align-items:start}
.steps {display:grid;grid-template-columns:repeat(7,minmax(0,1fr));gap:7px}
.steps span {border:1px solid var(--border);border-radius:10px;display:grid;place-items:center;min-height:32px;background:var(--surface-muted);color:var(--muted-strong);font-size:13px}
.steps .filled {background:var(--primary);border-color:transparent;color:var(--surface)}
.award {background:var(--surface-muted);font-size:14px;border-radius:12px;padding:12px}
.journey textarea {display:block;width:100%;margin-top:8px;box-sizing:border-box;resize:vertical}
.log {border-top:1px solid var(--border);padding-top:10px}
.log p {white-space:pre-wrap}
@container (max-width:800px){
  .challenges {grid-template-columns:repeat(2,minmax(0,1fr))}
  .challenge-columns {grid-template-columns:minmax(0,1fr)}
}
@container (max-width:520px){
  .challenge-hero {padding:18px;position:relative;display:block}
  .challenge-cat {position:absolute;right:9px;top:8px;width:68px}
  .challenge-hero .eyebrow {font-size:11px}
  .challenge-hub .challenge-hero h2 {font-size:21px;margin:6px 0 18px}
  .challenge-hub .challenge-hero p {padding-right:55px}
  .challenge-hub .challenge-hero .facts {gap:12px}
  .challenge-hub,.challenges {gap:12px}
  .challenge-hub .sections {display:grid;grid-template-columns:repeat(3,minmax(0,1fr))}
  .challenge-hub .sections button {padding-inline:3px;font-size:14px}
  .challenges {grid-template-columns:minmax(0,1fr)}
  .challenge-hub button.challenge-card {padding:16px;gap:9px;border-radius:18px}
  .steps {gap:4px}
}
@container (min-width:521px){
  .challenge-hub button.challenge-card.starter {grid-column:1/-1;display:grid;grid-template-columns:auto 1fr auto;align-items:center;column-gap:18px;background:linear-gradient(110deg,var(--primary-soft),var(--surface))}
  .starter .card-top {grid-column:1;grid-row:1/3}
  .starter .card-top .publish {display:none}
  .starter .card-foot {grid-column:3;grid-row:1/3;padding:0;border:0}
  .starter strong,.starter .intro {grid-column:2}
  .starter progress {grid-column:1/-1}
}
</style>
