<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, ArrowUpRight, Check, Flag, Plus, RefreshCw, Search, Users, UserPlus } from 'lucide-vue-next'
import { useCommunityClient } from '../stores/communityClient'
import { formatTime } from '../utils/helpers'

type State='pending'|'approved'|'rejected'|'closed'|'withdrawn'|'invited'
type View='discover'|'mine'|'manage'
type Action='approve'|'reject'|'close'|'withdraw'
interface Team {id:number;name:string;recruiting:boolean}
interface Application {id:number;nickname:string;message:string;state:State;createdAt:string}
interface Listing {
  id:number;teamName:string;teamId:number|null;title:string;description:string
  capacity:number;admitted:number;accepting:boolean;manager:boolean;state:State|null;message:string|null
  applications:Application[]
}
interface Board {teams:Team[];items:Listing[];more:boolean}
const labels={pending:'待审批',approved:'已通过',rejected:'未通过',closed:'招募已结束',withdrawn:'已撤回',invited:'已通过邀请码加入'}
const tabs={discover:'发现团队',mine:'我的申请',manage:'招募管理'}
const confirmLabels={approve:'确认通过',reject:'确认拒绝',close:'确认结束',withdraw:'确认撤回'}
const emit=defineEmits<{changed:[]}>()
const app=useCommunityClient()
const route=useRoute()
const router=useRouter()
const view=computed<View>(()=>route.query.recruit==='mine'?'mine':route.query.recruit==='manage'?'manage':'discover')
const board=ref<Board>()
const rootElement=ref<HTMLElement>()
function reveal(selector:string){
  nextTick(()=>rootElement.value?.querySelector(selector)?.scrollIntoView?.({block:'nearest'}))
}
const page=ref(1)
const keyword=ref('')
const loading=ref(false),saving=ref(false),publishing=ref(false)
const error=ref(''),feedback=ref('')
const applying=ref(0),note=ref('')
const confirm=ref<{listing:Listing;action:Action;person?:Application}>()
const eligible=computed(()=>board.value?.teams.filter(t=>!t.recruiting)??[])
const form=ref({teamId:0,title:'',description:'',capacity:3})
const selected=computed(()=>eligible.value.find(t=>t.id===form.value.teamId))
const busy=computed(()=>loading.value||saving.value)
let version=0
const url='/community/recruitments'
async function load(next=1){
  const current=++version
  loading.value=true
  error.value=''
  try {
    const params=new URLSearchParams({view:view.value,page:String(next),keyword:keyword.value.trim()})
    const result=await app.request<Board>(url+'?'+params)
    if(current!==version)return
    board.value=result
    page.value=next
    if(next>1&&!result.items.length)await load(next-1)
  }catch(e){
    if(current===version){board.value=undefined;error.value=e instanceof Error?e.message:'无法加载招募'}
  }finally{if(current===version)loading.value=false}
}
function reset(){
  confirm.value=undefined
  applying.value=0
  publishing.value=false
  note.value=''
}
function refresh(){
  if(!busy.value){feedback.value='';confirm.value=undefined;return load(page.value)}
}
defineExpose({refresh})
watch(view,()=>{
  reset()
  keyword.value=feedback.value=''
  board.value=undefined
  void load()
},{immediate:true})
function navigate(target:View){
  if(!busy.value)void router.push({path:'/community',query:{recruit:target}})
}
function start(){
  reset()
  form.value.teamId=eligible.value.find(t=>t.id===Number(route.query.team))?.id ?? eligible.value[0]?.id ?? 0
  publishing.value=true
  feedback.value=error.value=''
}
function ask(listing:Listing,action:Action,person?:Application){
  reset()
  confirm.value={listing,action,person}
  reveal('.decision')
}
async function submit(path:string,method:string,success:string,data?:object,go?:View){
  if(busy.value)return
  const current=version
  saving.value=true
  feedback.value=error.value=''
  try{
    await app.request(url+path,{method,body:JSON.stringify(data)})
    emit('changed')
    void app.loadUnreadCount?.(true)
    if(current!==version)return
    reset()
    if(!path)form.value={teamId:0,title:'',description:'',capacity:3}
    if(go){keyword.value='';if(go!==view.value)await router.push({path:'/community',query:{recruit:go}});else await load()}
    else await load(page.value)
    feedback.value=success
  }catch(e){
    if(current===version)error.value=e instanceof Error?e.message:'操作失败，请刷新后重试'
  }finally{saving.value=false;reveal('.notice')}
}
function decide(){
  const target=confirm.value
  if(!target)return
  const {listing,action,person}=target
  const root='/'+listing.id
  if(action==='close')return submit(root+'/close','PUT','本轮招募已结束。')
  if(action==='withdraw')return submit(root+'/applications/me','DELETE','已撤回申请。')
  if(person)return submit(root+'/applications/'+person.id+'?decision='+action,'PUT',
    action==='approve'?person.nickname+' 已加入团队。':'已拒绝该申请。')
}
</script>

<template>
  <div ref="rootElement" class="recruit">
    <div class="row">
      <button class="plain-button" @click="router.push('/community')"><ArrowLeft :size="16"/>社区广场</button>
      <button class="publish plain-button" :disabled="busy" @click="refresh"><RefreshCw :size="15"/>刷新</button>
    </div>
    <header class="recruit-banner">
      <strong><Flag :size="15"/> DAYLIANE　/　组队</strong>
      <h2>团队招募</h2>
      <p>找一群目标相同的人，一起完成计划。</p>
      <button v-if="!publishing" class="primary" :disabled="busy||!board" @click="start"><Plus :size="16"/>发布招募</button>
      <svg viewBox="0 0 248 152" aria-hidden="true">
        <circle cx="168" cy="48" r="34" fill="#ffce75"/>
        <path d="M4 148 72 60q6-8 12 0l60 88" fill="#83c3b9"/>
        <path d="M56 148 128 36q6-9 12 0l82 112" fill="#25897e"/>
        <path d="M106 71 128 36q6-9 12 0l26 36-24-10-11 11-11-10Z" fill="#f6fffb"/>
        <path d="M134 33V5" stroke="#275853" stroke-width="4" stroke-linecap="round"/>
        <path d="M136 5h34l-9 9 9 8h-34z" fill="#ef805f"/>
        <path d="M0 150Q29 92 102 113T245 87V152H0Z" fill="#b5ddbd"/>
        <path d="M207 152Q169 124 115 120T111 91" fill="none" stroke="#fff6db" stroke-width="6" stroke-dasharray="8 5"/>
      </svg>
    </header>
    <p v-if="error" class="notice" role="alert">{{error}}</p>
    <p v-if="feedback" class="notice" role="status">{{feedback}}</p>
    <section v-if="publishing&&board" class="community-card">
      <div class="row"><h2>发布团队招募</h2><button class="publish plain-button" @click="reset">取消</button></div>
      <form v-if="eligible.length" class="recruit-form" @submit.prevent="submit('','POST','招募已发布，可在这里处理入队申请。',form,'manage')">
        <div class="form-grid">
          <label>所属团队<select v-model.number="form.teamId" required><option v-for="team in eligible" :key="team.id" :value="team.id">{{team.name}}</option></select></label>
          <label>招募人数<input v-model.number="form.capacity" type="number" min="1" max="50" required/></label>
        </div>
        <label>招募标题<input v-model.trim="form.title" required maxlength="60" placeholder="例如，寻找一起做毕业设计的伙伴"/></label>
        <label>团队目标与分工<textarea v-model.trim="form.description" required maxlength="600" rows="5" placeholder="介绍目标、需要的技能、每周投入时间和协作方式…"/></label>
        <small>将公开团队名称、标题、说明和名额。请勿填写邀请码或私人联系方式。每个团队限一轮进行中的招募。</small>
        <button class="primary" :disabled="busy||!selected||!form.title||!form.description">确认发布</button>
      </form>
      <template v-else-if="board.teams.length">
        <p>你管理的团队均在招募中。结束现有招募后可以重新发布。</p>
        <button @click="reset();navigate('manage')">管理招募</button>
      </template>
      <template v-else>
        <p>团队所有者或管理员可以发布招募。你可以先创建一个团队。</p>
        <RouterLink to="/teams">前往团队管理 ›</RouterLink>
      </template>
    </section>
    <template v-if="!publishing">
    <nav class="recruit-nav" aria-label="团队招募">
      <button v-for="(label,key) in tabs" :key="key" :aria-pressed="view===key" :disabled="busy" @click="navigate(key)">{{label}}</button>
    </nav>
    <form class="search-row" @submit.prevent="reset();load()">
      <input v-model="keyword" type="search" aria-label="搜索招募" placeholder="搜索团队、目标或技能" maxlength="60"/>
      <button :disabled="busy"><Search :size="16"/>搜索</button>
    </form>
    <div v-if="!board&&loading" class="community-card">正在加载招募…</div>
    <section v-else-if="board&&!board.items.length" class="community-card recruit-empty">
      <Users :size="32"/>
      <h2>{{keyword?'没有匹配的招募':view==='mine'?'还没有申请记录':view==='manage'?'还没有管理的招募':'暂时没有正在招募的团队'}}</h2>
      <button v-if="keyword" @click="keyword='';load()">清除搜索</button>
      <button v-else-if="view==='mine'" @click="navigate('discover')">去发现团队</button>
      <RouterLink v-else-if="!board.teams.length" to="/teams">前往团队管理，创建团队 ›</RouterLink>
      <button v-else-if="!publishing" @click="start">发起一次招募</button>
    </section>
    <div v-else-if="board" class="recruit-list" :class="{managing:view==='manage'}">
      <article v-for="item in board.items" :key="item.id" class="community-card listing">
        <div class="row team-label">
          <Users :size="17"/><b>{{item.teamName}}</b>
          <small class="publish">{{item.accepting?'剩余 '+(item.capacity-item.admitted)+' 个名额':item.admitted===item.capacity?'已招满':'已结束'}}</small>
        </div>
        <h2>{{item.title}}</h2>
        <p class="description">{{item.description}}</p>
        <div class="quota"><progress :value="item.admitted" :max="item.capacity" aria-label="已招募人数"/><small>已招 {{item.admitted}} / {{item.capacity}} 人</small></div>
        <p v-if="view==='mine'&&item.message" class="application-note">我的申请 · {{item.message}}</p>
        <div class="row">
          <b v-if="item.state" class="status">{{labels[item.state]}}</b>
          <RouterLink v-if="item.teamId" :to="'/teams/'+item.teamId">查看团队 <ArrowUpRight :size="15"/></RouterLink>
          <button v-if="item.manager&&view!=='manage'" class="publish" @click="navigate('manage')">管理招募</button>
          <button v-else-if="item.manager&&item.accepting" class="publish" @click="ask(item,'close')">结束招募</button>
          <button v-else-if="item.accepting&&item.state==='pending'" class="publish" @click="ask(item,'withdraw')">撤回申请</button>
          <button v-else-if="item.accepting&&!item.teamId&&(!item.state||item.state==='withdrawn')&&applying!==item.id" class="primary" @click="reset();applying=item.id">
            <UserPlus :size="16"/>{{item.state?'重新申请':'申请加入'}}
          </button>
        </div>
        <form v-if="applying===item.id" class="recruit-form" @submit.prevent="submit('/'+item.id+'/applications','POST','申请已提交，审批结果会出现在互动消息中。',{message:note},'mine')">
          <label>申请说明<textarea v-model.trim="note" rows="3" maxlength="240" required placeholder="简单介绍自己和想参与的分工…"/></label>
          <small>申请说明仅你和团队管理者可见。通过后将以普通成员身份加入，团队成员可按现有团队设置查看联系方式。</small>
          <div class="row">
            <button type="button" @click="reset">取消</button>
            <button class="primary" :disabled="busy||!note">提交申请</button>
          </div>
        </form>
        <template v-if="view==='manage'">
          <strong>入队申请 · {{item.applications.filter(a=>a.state==='pending').length}} 待审批</strong>
          <small v-if="!item.applications.length">还没有收到申请</small>
          <section v-for="person in item.applications" :key="person.id" class="candidate">
            <div class="row"><b>{{person.nickname}}</b><small>{{formatTime(person.createdAt)}}</small></div>
            <p>{{person.message}}</p>
            <div v-if="person.state==='pending'" class="row">
              <button :disabled="busy" @click="ask(item,'reject',person)">拒绝</button>
              <button class="primary" :disabled="busy" @click="ask(item,'approve',person)"><Check :size="16"/>通过申请</button>
            </div>
            <small v-else>{{labels[person.state]}}</small>
          </section>
        </template>
        <div v-if="confirm?.listing.id===item.id" class="decision" role="group" aria-label="确认操作">
          <p v-if="confirm.action==='close'">结束后，所有待审批申请将同时结束，已加入的成员不受影响。</p>
          <p v-else-if="confirm.action==='withdraw'">撤回后将清除本次申请说明，招募中可重新申请。</p>
          <p v-else-if="confirm.action==='approve'">将「{{confirm.person?.nickname}}」加入「{{item.teamName}}」并授予普通成员权限。{{item.admitted+1===item.capacity?'这是最后一个名额，其余待审批申请将结束。':''}}</p>
          <p v-else>拒绝「{{confirm.person?.nickname}}」后，对方本轮无法再次申请。</p>
          <div class="row"><button @click="confirm=undefined">取消</button><button class="primary" :disabled="busy" @click="decide">{{confirmLabels[confirm.action]}}</button></div>
        </div>
      </article>
    </div>
    <div v-if="page>1||board?.more" class="row end">
      <button :disabled="busy||page===1" @click="reset();load(page-1)">上一页</button>
      <span>第 {{page}} 页</span>
      <button :disabled="busy||!board?.more" @click="reset();load(page+1)">下一页</button>
    </div>
    </template>
  </div>
</template>

<style scoped>
.recruit{max-width:960px;margin:auto;display:grid;grid-template-columns:minmax(0,1fr);gap:16px}
.recruit h2,.recruit p{margin:0;overflow-wrap:anywhere}
.recruit p{line-height:1.7}
.recruit small,.description,.recruit-banner p{color:var(--muted-strong);line-height:1.6;font-size:14px}
.recruit-banner{position:relative;isolation:isolate;overflow:hidden;border:1px solid var(--border);padding:24px 28px;border-radius:20px;background:linear-gradient(110deg,var(--surface),var(--primary-soft))}
.recruit-banner>svg{position:absolute;width:34%;right:3%;bottom:0;max-height:96%;z-index:-1}
.recruit-banner strong,.recruit a{display:inline-flex;gap:6px;align-items:center;color:var(--primary);font-size:14px;text-decoration:none;font-weight:650}
.recruit-banner strong{font-size:12px;letter-spacing:1px}
.recruit .recruit-banner h2{font-size:26px;margin:7px 0}
.recruit-banner button{margin-top:16px}
.recruit-nav,.search-row,.quota{display:flex;align-items:center;gap:8px}
.recruit-nav{background:var(--surface-muted);border-radius:13px;padding:5px}
.community .recruit-nav button{background:transparent;border:0;flex:1;padding:9px 3px;color:var(--muted-strong);font-weight:600}
.community .recruit-nav button[aria-pressed=true]{background:var(--surface);color:var(--primary);box-shadow:var(--shadow-soft)}
.search-row input{min-width:0;flex:1}
.recruit-empty{justify-items:center;text-align:center;color:var(--muted-strong);padding:38px 12px}
.recruit-list{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:14px;align-items:start}
.recruit-list.managing,.recruit-list:has(>.listing:only-child){grid-template-columns:minmax(0,1fr)}
.recruit .notice,.decision{scroll-margin:100px 0}
.recruit .listing{gap:12px}
.team-label,.status,.recruit-empty svg{color:var(--primary);font-size:14px}
.team-label small{border-radius:15px;background:var(--primary-soft);color:var(--primary);padding:4px 9px;font-size:13px}
.quota progress{height:7px;width:42%;accent-color:var(--primary)}
.recruit-form,.candidate,.decision,.recruit-form label{display:grid;gap:10px;grid-template-columns:minmax(0,1fr)}
.recruit-form{gap:15px}
.recruit-form label{font-size:14px;line-height:1.5;font-weight:600}
.recruit-form :is(select,textarea,input){box-sizing:border-box;width:100%;min-width:0;padding:11px;line-height:1.5}
.form-grid{display:grid;gap:12px;grid-template-columns:minmax(0,1fr) 110px}
.candidate,.decision,.application-note,.notice{background:var(--surface-muted);border-radius:12px;padding:14px;font-size:14px}
.description,.candidate p,.application-note{white-space:pre-wrap}
.decision,.notice{background:var(--primary-soft);color:var(--primary)}
.notice[role=alert]{background:#fff0ea;color:#98351f}
@container(max-width:710px){
  .recruit-list{grid-template-columns:minmax(0,1fr)}
  .recruit-banner{padding:18px}
  .recruit-banner>svg{right:0;width:46%}
  .recruit-banner p{max-width:60%;font-size:13px}
  .recruit .recruit-banner h2{font-size:22px}
  .community .recruit-nav button,.community .recruit button{font-size:14px}
  .recruit{gap:12px}
  .form-grid{grid-template-columns:minmax(0,1fr) 84px}
  .recruit .community-card{padding:15px}
}
</style>
