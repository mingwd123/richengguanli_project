<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Mail, MessageCircle, RefreshCw, Send, UserRoundMinus } from 'lucide-vue-next'
import { useCommunityClient } from '../stores/communityClient'
import { formatTime } from '../utils/helpers'

interface Contact {profileId:number;name:string;time:string;preview:string;mine:boolean;unread:boolean}
interface Message {id:number;time:string;text:string;mine:boolean}
interface History {name:string;items:Message[];more:boolean}
const emit=defineEmits<{changed:[]}>()
const app=useCommunityClient()
const route=useRoute(),router=useRouter()
const peer=computed(()=>typeof route.query.dm==='string'&&/^[1-9]\d*$/.test(route.query.dm)?route.query.dm:'')
const base='/community/messages'
const contacts=ref<Contact[]>([]),messages=ref<Message[]>([])
const name=ref(''),draft=ref(''),error=ref('')
const loading=ref(false),sending=ref(false),blocking=ref(false),more=ref(false)
const log=ref<HTMLElement>()
const drafts=new Map<string,string>()
let timer:number|undefined
let generation=0,readThrough=0
function open(id?:number){
  void router.push({path:'/community',query:{dm:id?String(id):'all'}})
}
function notify(){
  emit('changed')
  void app.loadUnreadCount?.(true)
}
function nearBottom(){
  const el=log.value
  return !el||el.scrollHeight-el.scrollTop-el.clientHeight<48
}
function bottom(){
  if(log.value)log.value.scrollTop=log.value.scrollHeight
}
async function mark(){
  const last=messages.value[messages.value.length-1]
  if(!peer.value||!last||last.id<=readThrough||document.hidden||!nearBottom())return
  const version=generation
  const contact=contacts.value.find(c=>String(c.profileId)===peer.value)
  if(!contact?.unread)return
  readThrough=last.id
  try{
    await app.request(base+'/'+peer.value+'/read?through='+last.id,{method:'PUT'})
    if(version===generation){contact.unread=false;notify()}
  }catch{if(version===generation)readThrough=0}
}
async function refresh(earlier=false,forceBottom=false){
  if(loading.value||sending.value)return
  const version=generation
  loading.value=true
  const id=peer.value
  const oldHeight=log.value?.scrollHeight??0
  const last=messages.value[messages.value.length-1]
  const query=earlier?'?before='+messages.value[0].id:last?'?after='+last.id:''
  try{
    const [list,history]=await Promise.all([
      app.request<Contact[]>(base),
      id?app.request<History>(base+'/'+id+query):null
    ])
    if(version!==generation)return
    error.value=''
    const previous=contacts.value.filter(c=>c.unread).length
    contacts.value=list
    if(previous!==list.filter(c=>c.unread).length)notify()
    if(!history)return
    name.value=history.name
    const follow=nearBottom()||forceBottom||!last
    if(earlier||!last)more.value=history.more
    if(earlier)messages.value.unshift(...history.items)
    else messages.value.push(...history.items)
    await nextTick()
    if(version!==generation)return
    if(earlier&&log.value)log.value.scrollTop+=log.value.scrollHeight-oldHeight
    else if(follow)bottom()
    void mark()
  }catch(e){
    if(version!==generation)return
    error.value=e instanceof Error?e.message:'读取私信失败，请刷新重试'
    if(e instanceof Error&&'code' in e&&[403,404,503].includes(Number(e.code))){
      messages.value=[];contacts.value=[];name.value=''
    }
  }finally{if(version===generation)loading.value=false}
}
async function send(){
  const text=draft.value.trim()
  if(!text||sending.value||!name.value)return
  const version=generation
  const id=peer.value
  sending.value=true
  try{
    await app.request(base+'/'+id,{method:'POST',body:JSON.stringify({text})})
    drafts.delete(id)
    if(version!==generation)return
    draft.value=''
    sending.value=false
    await refresh(false,true)
  }catch(e){
    if(version===generation)error.value=e instanceof Error?e.message:'发送失败，内容已保留'
  }finally{if(version===generation)sending.value=false}
}
async function block(){
  const id=peer.value
  const version=generation
  sending.value=true
  try{
    await app.request(base+'/'+id+'/block',{method:'PUT'})
    if(version!==generation)return
    draft.value=''
    drafts.delete(id)
    contacts.value=[]
    notify()
    open()
  }catch(e){if(version===generation)error.value=e instanceof Error?e.message:'屏蔽失败'}
  finally{if(version===generation)sending.value=false}
}
watch(peer,(id,prior)=>{
  generation++
  if(prior&&draft.value)drafts.set(prior,draft.value)
  draft.value=drafts.get(id)??''
  name.value=error.value=''
  more.value=blocking.value=loading.value=sending.value=false
  messages.value=[]
  readThrough=0
  void refresh()
},{immediate:true})
function poll(){
  if(!document.hidden)void refresh()
}
onMounted(()=>{
  timer=window.setInterval(poll,5000)
  window.addEventListener('focus',poll)
})
onUnmounted(()=>{
  generation++
  window.clearInterval(timer)
  window.removeEventListener('focus',poll)
})
defineExpose({refresh})
</script>

<template>
  <section class="community-card dm" :class="{chatting:!!peer}">
    <header class="row">
      <button class="plain-button" @click="peer?open():router.push('/community')"><ArrowLeft :size="16"/>{{peer?'全部私信':'社区广场'}}</button>
      <button class="plain-button publish" :disabled="loading||sending" @click="refresh()"><RefreshCw :size="15"/>刷新</button>
    </header>
    <p v-if="error" role="alert">{{error}}</p>
    <div class="dm-grid">
      <aside class="contacts">
        <h2><Mail :size="19"/>我的私信</h2>
        <p v-if="!contacts.length" class="muted">{{loading?'正在加载…':'还没有会话。点击帖子作者的头像或昵称，从主页发起私信。'}}</p>
        <button v-for="c in contacts" :key="c.profileId" :aria-pressed="String(c.profileId)===peer" @click="open(c.profileId)">
          <strong class="user-face">{{c.name.slice(0,1)}}</strong>
          <span class="contact-text"><b>{{c.name}}</b><small>{{c.mine?'我：':''}}{{c.preview}}</small></span>
          <i v-if="c.unread" aria-label="未读"></i>
        </button>
      </aside>
      <div v-if="!peer" class="dm-placeholder">
        <MessageCircle :size="40"/><b>{{contacts.length?'选择一段会话':'和社区伙伴聊聊'}}</b>
        <button @click="router.push('/community')">逛逛社区</button>
      </div>
      <div v-else class="thread">
        <div v-if="name" class="row">
          <h2>{{name}}</h2>
          <button class="plain-button publish" @click="blocking=!blocking"><UserRoundMinus :size="15"/>屏蔽</button>
        </div>
        <div v-if="blocking" class="block-panel">
          屏蔽后，双方无法继续私信，也看不到彼此的会话、动态和评论。可在「我的屏蔽」中解除。
          <div class="row"><button @click="blocking=false">取消</button><button :disabled="sending" @click="block">确认屏蔽</button></div>
        </div>
        <div ref="log" role="log" aria-label="聊天记录" class="chat-log" @scroll="mark">
          <button v-if="more" class="plain-button" :disabled="loading" @click="refresh(true)">加载更早的消息</button>
          <p v-if="!messages.length&&!error">{{name?'打个招呼，开始你们的对话吧。':'正在打开私信…'}}</p>
          <div v-for="m in messages" :key="m.id" class="bubble" :class="{outgoing:m.mine}">
            <span>{{m.text}}</span><time>{{formatTime(m.time)}}</time>
          </div>
        </div>
        <form v-if="name" @submit.prevent="send">
          <textarea v-model="draft" :disabled="sending" aria-label="私信内容" rows="2" maxlength="1000" placeholder="写一条私信…" @keydown.ctrl.enter.prevent="send"/>
          <div class="row"><small>{{draft.length}} / 1000</small>
            <button class="primary publish" :disabled="sending||!draft.trim()"><Send :size="16"/>{{sending?'发送中…':'发送'}}</button>
          </div>
        </form>
      </div>
    </div>
  </section>
</template>

<style scoped>
.community .dm{max-width:940px;margin:auto}
.dm-grid{display:grid;grid-template-columns:minmax(210px,31%) minmax(0,1fr);gap:18px}
.dm h2{display:flex;align-items:center;gap:8px;font-size:17px;overflow-wrap:anywhere}
.dm p,.dm small,.dm time{color:var(--muted-strong);font-size:13px;line-height:1.7}
.dm [role=alert]{color:var(--danger,#ba3f47)}
.contacts{padding-right:14px;border-right:1px solid var(--border);max-height:67dvh;overflow:auto}
.contacts h2{margin:6px 0 16px}
.community .dm .contacts button{display:grid;grid-template-columns:38px minmax(0,1fr) 9px;gap:10px;text-align:left;background:none;border:0;width:100%;padding:12px 8px;height:auto}
.community .dm .contacts button[aria-pressed=true],.community .dm .contacts button:hover{background:var(--primary-soft)}
.contacts .user-face{width:38px;height:38px;font-size:16px;background:var(--primary-soft)}
.contact-text{display:grid;gap:4px}
.contact-text>*{white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.contacts i{width:8px;height:8px;border-radius:50%;background:#c13654}
.dm-placeholder,.chat-log,.block-panel{background:var(--surface-muted);border-radius:15px}
.dm-placeholder{display:grid;place-items:center;align-content:center;gap:16px;color:var(--primary);min-height:400px}
.thread,.thread form{display:grid;gap:10px;grid-template-columns:minmax(0,1fr)}
.chat-log{overflow-y:auto;overscroll-behavior:contain;min-height:200px;height:clamp(240px,45dvh,540px);padding:15px;text-align:center}
.block-panel{padding:12px;font-size:14px;line-height:1.7}
.block-panel .row{margin-top:10px}
.bubble{display:grid;justify-items:start;margin:8px 0;text-align:left;gap:4px}
.bubble span{color:var(--text);background:var(--surface);border-radius:4px 16px 16px 16px;max-width:83%;white-space:pre-wrap;overflow-wrap:anywhere;padding:10px 14px;font-size:15px;line-height:1.65}
.bubble time{font-size:11px}
.outgoing{justify-items:end}
.outgoing span{color:white;background:#137969;border-radius:16px 4px 16px 16px}
.thread textarea{resize:vertical;line-height:1.55;min-width:0;box-sizing:border-box;width:100%;padding:10px}
@container(max-width:680px){
  .community .dm{padding:12px}
  .dm-grid{grid-template-columns:minmax(0,1fr)}
  .chatting .contacts,.dm-placeholder{display:none}
  .contacts{border:0;padding:0}
  .chat-log{height:clamp(200px,39dvh,420px);padding:10px}
}
</style>
