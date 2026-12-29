<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowLeft, CheckCheck, Heart, MessageCircle, RefreshCw, UserPlus } from 'lucide-vue-next'
import { useCommunityClient } from '../stores/communityClient'
import { formatTime } from '../utils/helpers'
import type { Notification } from '../types'

const app=useCommunityClient()
const router=useRouter()
const props=defineProps<{unread:number}>()
const emit=defineEmits<{refresh:[]}>()
const filters={all:'全部',unread:'未读',comments:'评论和回复',likes:'点赞',follows:'关注',recruit:'招募'}
const active=ref<keyof typeof filters>('all')
const rows=ref<Notification[]>([])
const page=ref(1), more=ref(false), busy=ref(false), error=ref('')
async function load(next=1,filter=active.value){
  if(busy.value)return
  busy.value=true
  error.value=''
  try {
    const data=await app.request<{list:Notification[];total:number;size:number}>('/community/interactions?filter='+filter+'&page='+next)
    active.value=filter
    rows.value=data.list
    more.value=next*data.size<data.total
    page.value=next
    emit('refresh')
  } catch(e){error.value=e instanceof Error?e.message:'暂时无法读取消息'}
  finally{busy.value=false}
}
async function read(item?:Notification){
  if(busy.value)return
  busy.value=true
  error.value=''
  try{
    if(!item?.isRead){
      await app.request(item?'/notifications/'+item.id+'/read':'/community/interactions/read',{method:'PUT'})
      void app.loadUnreadCount?.(true)
      emit('refresh')
    }
    if(item){
      const query=item.relatedType==='recruit_request'?{recruit:'manage'}:item.relatedType==='recruit_result'?{recruit:'mine'}:
        item.relatedType==='community_follow'?{profile:item.relatedId}:{post:item.relatedId}
      await router.push({path:'/community',query})
    }
  }catch(e){error.value=e instanceof Error?e.message:'操作失败';return}
  finally{busy.value=false}
  if(!item)await load()
}
onMounted(()=>load())
defineExpose({refresh:()=>load()})
</script>

<template>
  <section class="community-card interactions">
    <div class="row">
      <button class="plain-button" @click="router.push('/community')"><ArrowLeft :size="16"/>社区广场</button>
      <button class="plain-button publish" :disabled="busy" @click="load()"><RefreshCw :size="15"/>刷新</button>
    </div>
    <div class="row">
      <h2>互动消息</h2>
      <strong v-if="props.unread">{{unread}} 未读</strong>
      <button class="publish" :disabled="busy||!unread" @click="read()"><CheckCheck :size="16"/>全部已读</button>
    </div>
    <nav class="inbox-filters" aria-label="互动类型">
      <button v-for="(label,key) in filters" :key="key" :aria-pressed="active===key" :disabled="busy" @click="load(1,key)">{{label}}</button>
    </nav>
    <p v-if="error" role="alert">{{error}}</p>
    <div v-else-if="!rows.length" class="empty-inbox">
      <MessageCircle :size="32"/>
      <b>{{busy?'正在加载…':active==='unread'?'没有未读互动':'暂时没有互动消息'}}</b>
      <span>在这里查看点赞、评论、回复、关注和招募进展。</span>
    </div>
    <div v-else>
      <button v-for="n in rows" :key="n.id" class="interaction" :disabled="busy" @click="read(n)">
        <span class="interaction-icon" :class="n.relatedType">
          <component :is="n.relatedType==='community_like'?Heart:n.relatedType==='community_follow'?UserPlus:MessageCircle" :size="19"/>
        </span>
        <span class="summary"><b>{{n.title}}</b><span>{{n.content}}</span><small>{{formatTime(n.createdAt)}}</small></span>
        <i v-if="!n.isRead" aria-label="未读"></i>
      </button>
    </div>
    <div v-if="page>1||more" class="row">
      <button :disabled="busy||page===1" @click="load(page-1)">上一页</button>
      <span>第 {{page}} 页</span>
      <button :disabled="busy||!more" @click="load(page+1)">下一页</button>
    </div>
  </section>
</template>

<style scoped>
.community .interactions{max-width:800px;margin:auto;gap:18px}
.interactions strong,.empty-inbox svg{color:var(--primary)}
.inbox-filters{display:flex;gap:6px;flex-wrap:wrap}
.community .inbox-filters button{font-size:14px;border:none;background:var(--surface-muted);padding:7px 12px}
.community .inbox-filters button[aria-pressed=true]{background:var(--primary-soft);color:var(--primary);font-weight:700}
.community .interactions .interaction{width:100%;display:grid;grid-template-columns:38px minmax(0,1fr) 10px;text-align:left;padding:16px 4px;gap:12px;background:none;border:0;border-radius:0;border-top:1px solid var(--border);white-space:normal;height:auto}
.interaction-icon,.empty-inbox{display:grid;place-items:center;color:var(--primary);background:var(--primary-soft)}
.interaction-icon{height:38px;border-radius:50%;align-self:start}
.interaction-icon.community_like{background:#fce6eb;color:#b33455}
.interaction-icon.community_follow{background:#e9eafb;color:#5056a4}
.empty-inbox{border-radius:14px;gap:12px;padding:46px 15px;text-align:center}
.summary{display:grid;gap:6px;overflow-wrap:anywhere}
.summary span,.summary small,.empty-inbox span{color:var(--muted-strong);font-weight:400;font-size:13px}
.interaction i{display:block;width:8px;height:8px;border-radius:50%;background:var(--primary)}
@container(max-width:550px){
  .community .interactions{padding:14px}
  .community .inbox-filters button{padding:6px;font-size:13px}
  .inbox-filters{display:grid;grid-template-columns:1fr 1fr 1.5fr;gap:5px}
}
</style>
