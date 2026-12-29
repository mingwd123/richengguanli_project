<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Mail, Bell, Award, Trophy, Bookmark, Compass, Hash, Users, UserRound, UserPlus, MoreHorizontal, CalendarDays, FilePenLine, History, MessagesSquare, Plus, Search, UserRoundMinus } from 'lucide-vue-next'
import { useCommunityClient } from '../stores/communityClient'
import CommunityFolders from '../components/CommunityFolders.vue'
import CommunityMessages from '../components/CommunityMessages.vue'
import CommunityRecruitment from '../components/CommunityRecruitment.vue'
import CommunityInbox from '../components/CommunityInbox.vue'
import CommunityChallenges from '../components/CommunityChallenges.vue'
import CommunityExamples from '../components/CommunityExamples.vue'
import CommunityHistory from '../components/CommunityHistory.vue'
import CommunityAppeals from '../components/CommunityAppeals.vue'
import { Scale } from 'lucide-vue-next'
import { kinds, type Folder, type PublicProfile, categories, useCommunityStore, type CommunityPost, type Page } from '../stores/community'
import CommunityCard from '../components/CommunityCard.vue'
import CommunityComposer from '../components/CommunityComposer.vue'

const community = useCommunityStore()
const app = useCommunityClient()
const route = useRoute()
const router = useRouter()
const feeds = { recommended:'推荐', latest:'最新动态', following:'关注', hot:'热门', featured:'精选', plans:'计划库' }
const tabs = { ...feeds, mine: '我的发布', saved: '我的收藏' }
type Tab = keyof typeof tabs | 'imports' | 'blocks' | 'appeals' | 'fans' | 'friends'
const view = ref<Tab>('recommended')
const detail = computed(() => typeof route.query.post === 'string' && /^\d+$/.test(route.query.post) ? route.query.post : '')
const authorPost = computed(() => typeof route.query.authorPost === 'string' && /^\d+$/.test(route.query.authorPost) ? route.query.authorPost : '')
const profileKey=computed(()=> typeof route.query.profile==='string' && /^(me|[1-9]\d*)$/.test(route.query.profile)?route.query.profile:'')
const profile=ref<PublicProfile>()
const showChallenges=ref(false)
const recruitment=ref<InstanceType<typeof CommunityRecruitment>>()
const recruitmentView=computed(()=>typeof route.query.recruit==='string')
const dmView=computed(()=>typeof route.query.dm==='string')
const messages=ref<InstanceType<typeof CommunityMessages>>()
const unreadChats=ref(0)
const folders=ref<Folder[]>([])
const folder=ref<number>()
function selectFolder(id?:number){
  folder.value=id
  void load()
}
const inboxView=computed(()=>route.query.inbox==='1')
const inbox=ref<InstanceType<typeof CommunityInbox>>()
const unread=ref(0)
let countRequest=0
async function refreshUnread(){
  const request=++countRequest
  if(!community.enabled||!draftKey.value){unread.value=unreadChats.value=0;return}
  try{
    const [count,chats]=await Promise.all([
      app.request<number>('/community/interactions/unread'),
      app.request<number>('/community/messages/unread').catch(()=>0)
    ])
    if(request===countRequest){unread.value=count;unreadChats.value=chats}
  }catch{ /* Don't interrupt browsing if the counter is unavailable. */ }
}
const people=ref<{id:number;name:string;followed:boolean}[]>([])
const suggestions=['今天完成了什么','一起阅读','猫猫日记','我的时间表'].map(name=>({name,count:0}))
const topics=ref<{name:string;count:number}[]>([])
const kind=ref(''),topic=ref('')
const scheduleMode=ref(false)
const extraMenu=ref(false),extraTopics=ref(false)
const bio=ref(''),editingBio=ref(false),socialBusy=ref(false)
const editing = ref<CommunityPost>()
const draftKey = computed(() => app.profile?.id ? 'dayliane.community.draft.v1.' + app.profile.id : '')
const challenges=ref<InstanceType<typeof CommunityChallenges>>()
const challengeView=computed(()=>typeof route.query.challenge==='string')
const hasDraft = ref(false)
function checkDraft() {
  try { hasDraft.value = !!draftKey.value && !!localStorage.getItem(draftKey.value) } catch { hasDraft.value = false }
}
watch(draftKey, checkDraft, { immediate: true })
function compose(post?: CommunityPost,schedule=false) {
  scheduleMode.value=schedule
  editing.value = post
  composing.value = true
}
function shareCheckin() {
  checkDraft()
  compose()
}
function cancel() {
  composing.value = false
  checkDraft()
}
function navigate(tab: Tab,tag='') {
  extraMenu.value=extraTopics.value=false
  topic.value=tag
  kind.value=''
  folder.value=undefined
  view.value = tab
  category.value = keyword.value = input.value = ''
  if (detail.value || authorPost.value || profileKey.value || challengeView.value) void router.replace('/community')
  else void load()
}
const category = ref('')
const input = ref('')
const keyword = ref('')
const posts = ref<CommunityPost[]>([])
const page = ref(1)
const more = ref(false)
const loading = ref(false)
const error = ref('')
const composing = ref(false)
let sequence = 0
let discovery=0
async function loadTopics() {
  const current=++discovery
  try {
    const data=await app.request<typeof topics.value>('/community/topics')
    if(discovery===current)topics.value=data
  } catch { if(discovery===current)topics.value=[] }
}
function updatePost(post:CommunityPost,patch:Partial<CommunityPost>){
  const current=profile.value
  if(current && posts.value.includes(post)){
    if(patch.liked!==undefined && patch.liked!==post.liked)current.likes+=patch.liked?1:-1
    if(patch.saved!==undefined && patch.saved!==post.saved)current.saves+=patch.saved?1:-1
  }
  Object.assign(post,patch)
  if(view.value==='saved'&&patch.saved===undefined&&'folderId' in patch){
    void load(posts.value.length===1&&page.value>1?page.value-1:page.value)
  }
}
function followed(id:number,active:boolean) {
  posts.value.filter(p=>p.profileId===id).forEach(p=>p.following=active)
  if(profile.value?.id===id && profile.value.followed!==active) {
    profile.value.followed=active
    profile.value.followers+=active?1:-1
  }
  if(view.value==='following'&&!active) void load()
}
async function updateProfile() {
  const target=profile.value
  if(!target||socialBusy.value)return
  socialBusy.value=true
  try {
    if(target.mine) {
      const data=await app.request<PublicProfile>('/community/profile',{method:'PUT',body:JSON.stringify({bio:bio.value,showChallenges:showChallenges.value})})
      if(profile.value===target){profile.value=data;editingBio.value=false}
    } else {
      const active=!target.followed
      await community.follow(target.id,active)
      followed(target.id,active)
    }
  } catch(e) {app.notify(e instanceof Error?e.message:'操作失败')}
  finally {socialBusy.value=false}
}
function chooseTopic(tag:string) {navigate('latest',tag)}
function search() {
  keyword.value=input.value.trim()
  void load()
}

async function load(next = 1) {
  const current = ++sequence
  error.value = ''
  if (view.value === 'imports' || view.value === 'blocks' || view.value === 'appeals') { loading.value = false; return }
  loading.value = true
  page.value = next
  const params = new URLSearchParams({ view: view.value, category: category.value, keyword: keyword.value, page: String(next), topic:topic.value,kind:kind.value })
  try {
    if(view.value==='saved'){
      const data=await app.request<Folder[]>('/community/folders')
      if(current!==sequence)return
      folders.value=data
      if(!data.some(f=>f.id===folder.value))folder.value=undefined
      if(folder.value!==undefined)params.set('folder',String(folder.value))
    }
    if(view.value==='friends'||view.value==='fans') {
      const list=await app.request<typeof people.value>('/community/people?fans='+(view.value==='fans'))
      if(current===sequence)people.value=list
      return
    }
    if(profileKey.value){
      const data=await app.request<PublicProfile>(profileKey.value==='me'?'/community/profile':'/community/profiles/'+profileKey.value)
      if(current!==sequence)return
      profile.value=data
      if(data.mine)params.set('view','mine')
      else params.set('author',String(data.id))
    }
    const result = detail.value
      ? { items: [await community.posts<CommunityPost>('/' + detail.value)], more: false }
      : await community.posts<Page<CommunityPost>>(authorPost.value ? '/' + authorPost.value + '/author?page=' + next : '?' + params)
    if (current !== sequence) return
    posts.value = result.items
    more.value = result.more
  } catch (e) {
    if (current === sequence) error.value = e instanceof Error ? e.message : '无法加载社区'
  } finally {
    if (current === sequence) loading.value = false
  }
}
function reset() {
  cancel()
  void loadTopics()
  if (editing.value) void load(page.value)
  else navigate('latest')
  editing.value = undefined
}
function removed() {
  void loadTopics()
  if (detail.value || authorPost.value || profileKey.value) { navigate('latest'); return }
  void load(posts.value.length === 1 && page.value > 1 ? page.value - 1 : page.value)
}
watch(dmView,active=>{
  if(!active){
    view.value='recommended'
    category.value=keyword.value=input.value=topic.value=kind.value=''
    folder.value=undefined
  }
})
watch([detail, authorPost,profileKey,challengeView,inboxView,recruitmentView,dmView], () => {
  sequence++; loading.value=false
  if(!inboxView.value) void refreshUnread()
  profile.value=undefined
  editingBio.value=false
  if (detail.value || authorPost.value || profileKey.value) {
    view.value='latest'
    category.value=keyword.value=input.value=topic.value=kind.value=''
  }
  cancel()
  if (community.enabled&&!challengeView.value&&!inboxView.value&&!recruitmentView.value&&!dmView.value) void load()
})
watch([()=>community.enabled,draftKey], ([enabled]) => {
  sequence++; discovery++
  posts.value=[];people.value=[];topics.value=[];profile.value=undefined
  editingBio.value=false; composing.value=false
  unread.value=unreadChats.value=0
  folders.value=[];folder.value=undefined
  void refreshUnread()
  if(enabled && draftKey.value){if(!challengeView.value&&!inboxView.value&&!recruitmentView.value&&!dmView.value)void load();void loadTopics()}
}, { immediate: true })
watch([draftKey,()=>community.enabled,()=>route.query.shareSchedule],([key,enabled,fromSchedule])=>{
  if(key && enabled && fromSchedule==='1'){
    compose(undefined,true)
    void router.replace('/community')
  }
},{immediate:true})
watch([draftKey,()=>community.enabled,()=>route.query.diary],([key,enabled,fromDiary])=>{
  if(key && enabled && fromDiary==='1' && hasDraft.value){
    compose()
    void router.replace('/community')
  }
},{immediate:true})
const refreshVersion=ref(0)
async function refreshCurrent(){
  if(composing.value || loading.value)return
  if(!community.enabled){await community.refresh();return}
  if(messages.value){await messages.value.refresh();return}
  if(recruitment.value){await recruitment.value.refresh();return}
  if(inbox.value){await inbox.value.refresh();return}
  void refreshUnread()
  if(challenges.value){await challenges.value.refresh();return}
  void loadTopics()
  if(['imports','blocks','appeals'].includes(view.value))refreshVersion.value++
  else await load(page.value)
}
defineExpose({refreshCurrent,composing})
let unreadTimer:number|undefined
onMounted(() => {
  if (!community.loading) void community.refresh()
  window.addEventListener('focus',refreshUnread)
  unreadTimer=window.setInterval(()=>{if(!document.hidden)void refreshUnread()},60000)
})
onUnmounted(()=>{
  window.removeEventListener('focus',refreshUnread)
  window.clearInterval(unreadTimer)
})
</script>

<template>
  <div class="community" :key="draftKey">
    <section v-if="!community.enabled" class="community-card">
      <p>{{ community.loading ? '正在获取社区状态…' : community.error || '社区暂未开放' }}</p>
      <button v-if="!community.loading" @click="community.refresh">重新检查</button>
    </section>
    <template v-else>
      <CommunityComposer v-if="composing" :post="editing" :topic="topic" :from-schedule="scheduleMode" :draft-key="draftKey" @cancel="cancel" @published="reset" />
      <CommunityMessages v-else-if="dmView && draftKey" ref="messages" @changed="refreshUnread"/>
      <CommunityRecruitment v-else-if="recruitmentView && draftKey" ref="recruitment" @changed="refreshUnread"/>
      <CommunityInbox v-else-if="inboxView && draftKey" ref="inbox" :unread="unread" @refresh="refreshUnread"/>
      <CommunityChallenges v-else-if="challengeView && draftKey" ref="challenges" :draft-key="draftKey"
        @discussion="chooseTopic" @share="shareCheckin" @imports="navigate('imports')"/>
      <div v-else class="community-grid">
        <header v-if="!profileKey&&!detail&&!authorPost" class="square-banner">
          <div>
            <div class="brand-line"><Compass :size="16"/> DAYLIANE　/　社区广场</div>
            <h2>{{topic?'# '+topic:view==='plans'?'把好计划带进日历':'今天，有什么新发现？'}}</h2>
            <p>{{topic?'看看大家的安排，分享自己的做法。':'记录日常、交流经验，让好计划被更多人看见。'}}</p>
            <div class="row">
              <button class="primary" :disabled="!draftKey" @click="compose()"><Plus :size="17"/>{{hasDraft?'继续本机草稿':'发布到社区'}}</button>
              <button class="challenge-entry" @click="router.push('/community?challenge=all')"><Trophy :size="16"/>挑战中心</button>
              <button class="recruit-entry" @click="router.push('/community?recruit=discover')"><Users :size="16"/>团队招募</button>
              <button :disabled="!draftKey" @click="compose(undefined,true)"><CalendarDays :size="16"/>分享日程</button>
            </div>
          </div>
          <svg class="postcards" viewBox="0 0 280 152" fill="none" aria-hidden="true">
            <path d="M10 115Q96 8 179 44T270 16" stroke="#579f92" stroke-dasharray="5 7" stroke-width="2"/>
            <g transform="rotate(-13 113 92)">
              <rect x="46" y="36" width="130" height="94" rx="13" fill="#fbcb7a"/>
              <rect x="40" y="30" width="130" height="94" rx="13" fill="#fff7e4"/>
              <circle cx="78" cy="60" r="13" fill="#f6b452"/>
              <path d="M50 102L88 79L108 92L139 59L161 72V113H50Z" fill="#8ad2be"/>
            </g>
            <g transform="rotate(9 181 76)">
              <rect x="123" y="21" width="110" height="119" rx="14" fill="#55a996"/>
              <rect x="120" y="17" width="110" height="119" rx="14" fill="#fff"/>
              <path d="M144 15v14m61-14v14M141 49h36" stroke="#185c53" stroke-width="7" stroke-linecap="round"/>
              <path d="M166 72h43m-43 19h38m-38 19h25" stroke="#b4d9d2" stroke-width="5" stroke-linecap="round"/>
              <path d="m139 70 5 5 9-10m-14 24 5 5 9-10" stroke="#169b86" stroke-width="4" stroke-linecap="round"/>
              <circle cx="145" cy="110" r="5" stroke="#ffb242" stroke-width="3"/>
            </g>
            <path d="m247 62 6 11 12 2-9 9 2 12-11-6-11 6 2-12-9-9 12-2Z" fill="#ffbf50"/>
          </svg>
        </header>
        <aside class="community-side">
          <div v-if="!detail&&!authorPost&&!profileKey" :class="{expanded:extraTopics}" class="topic-board">
            <strong><Hash :size="17"/>{{topics.length?'热门话题':'试试这些话题'}}</strong>
            <div class="topic-list">
              <button v-for="(tag,i) in (topics.length ? topics : suggestions)" :key="tag.name" @click="chooseTopic(tag.name)">
                <b>{{i+1}}</b><span>{{tag.name}}</span><small v-if="tag.count">{{tag.count}} 篇</small>
              </button>
            </div>
            <button v-if="!topics.length||topics.length>2" class="more-topics" :aria-expanded="extraTopics" @click="extraTopics=!extraTopics">{{extraTopics?'收起':'更多话题'}}</button>
          </div>
          <nav aria-label="我的社区" :class="{expanded:extraMenu}">
            <button @click="router.push('/community?profile=me')"><UserRound :size="16"/>我的主页</button>
            <button class="inbox-entry" @click="router.push('/community?inbox=1')"><Bell :size="16"/>互动消息<span v-if="unread">{{unread>99?'99+':unread}}</span></button>
            <button class="inbox-entry dm-entry" @click="router.push('/community?dm=all')"><Mail :size="16"/>我的私信<span v-if="unreadChats">{{unreadChats>99?'99+':unreadChats}}</span></button>
            <button :class="{ current:view==='saved' }" @click="navigate('saved')"><Bookmark :size="16" />我的收藏</button>
            <button class="more-links" :aria-expanded="extraMenu" @click="extraMenu=!extraMenu"><MoreHorizontal :size="16"/>{{extraMenu?'收起':'更多'}}</button>
            <button :class="{ current:view==='mine' }" @click="navigate('mine')"><FilePenLine :size="16" />我的发布</button>
            <button :class="{current:view==='friends'}" @click="navigate('friends')"><UserPlus :size="16"/>我的关注</button>
            <button :class="{current:view==='fans'}" @click="navigate('fans')"><Users :size="16"/>我的粉丝</button>
            <button :class="{ current:view==='imports' }" @click="navigate('imports')"><History :size="16" />导入记录</button>
            <button :class="{ current:view==='blocks' }" @click="navigate('blocks')"><UserRoundMinus :size="16" />我的屏蔽</button>
            <button :class="{ current:view==='appeals' }" @click="navigate('appeals')"><Scale :size="16" />我的申诉</button>
          </nav>
        </aside>
        <div class="community-stream">
        <section class="community-card discovery-bar">
          <div v-if="detail||authorPost||profileKey" class="row">
            <strong>{{detail?'帖子详情':'社区主页'}}</strong>
            <button class="publish plain-button" @click="navigate('latest')">返回广场</button>
          </div>
          <div v-else class="community-tabs">
            <button v-for="(name,key) in feeds" :key="key" :class="{selected:view===key}" @click="navigate(key)">{{name}}</button>
          </div>
          <h2 v-if="authorPost && !loading && !error && posts.length">{{ posts[0].author }} 的公开主页</h2>
          <div v-if="profile && profileKey" class="profile-box">
            <div class="row">
              <strong class="user-face">{{profile.name.slice(0,1)}}</strong>
              <h2>{{profile.name}}</h2>
              <button v-if="!profile.mine" class="publish" @click="router.push('/community?dm='+profile.id)"><Mail :size="15"/>发私信</button>
              <button v-if="!profile.mine" :class="{primary:!profile.followed}" :disabled="socialBusy" @click="updateProfile">{{profile.followed?'取消关注':'＋ 关注'}}</button>
              <button v-else-if="!editingBio" class="publish" @click="bio=profile.bio;showChallenges=profile.showChallenges;editingBio=true">编辑主页</button>
            </div>
            <form v-if="editingBio" class="row" @submit.prevent="updateProfile">
              <textarea v-model.trim="bio" rows="2" maxlength="120" aria-label="公开简介" placeholder="写一句公开简介，最多 120 字"/>
              <label class="share-progress"><input type="checkbox" v-model="showChallenges"/>在主页公开挑战进度和徽章</label>
              <small>仅展示挑战名称、累计天数、状态和徽章。心得和日程始终仅自己可见。</small>
              <button type="button" @click="editingBio=false">取消</button><button class="primary" :disabled="socialBusy">保存</button>
            </form>
            <p v-else class="hint">{{profile.bio||'还没有填写社区简介'}}</p>
            <div class="profile-numbers">
              <span><b>{{profile.posts}}</b>动态</span><span><b>{{profile.plans}}</b>计划</span>
              <span><b>{{profile.likes}}</b>获赞</span><span><b>{{profile.saves}}</b>被收藏</span>
              <span><b>{{profile.following}}</b>关注</span><span><b>{{profile.followers}}</b>粉丝</span>
            </div>
            <section v-if="profile.mine || profile.milestones?.length" class="milestones">
              <div class="row">
                <strong><Award :size="18"/>挑战与徽章</strong>
                <small v-if="profile.mine">{{profile.showChallenges?'已公开':'仅自己可见'}}</small>
                <button v-if="profile.mine" class="publish plain-button" @click="router.push('/community?challenge=all')">挑战中心 ›</button>
              </div>
              <div v-if="profile.milestones?.length" class="milestone-grid">
                <button v-for="m in profile.milestones" :key="m.id" :class="{earned:m.days>=m.goal}" @click="router.push('/community?challenge='+m.id)">
                  <template v-if="m.days>=m.goal"><b><Award :size="17"/>{{m.badge}}</b><small>{{m.title}} · 已达成</small></template>
                  <template v-else><b>{{m.title}}</b><small>{{m.paused?'已暂停 · ':''}}{{m.days}} / {{m.goal}} 天</small>
                    <progress :value="m.days" :max="m.goal"/></template>
                </button>
              </div>
              <p v-else>试试「今天先做一件事」，完成一次打卡就能获得首枚徽章。</p>
            </section>
            <div class="row"><button :class="{primary:!kind}" @click="kind='';load()">全部发布</button><button :class="{primary:kind}" @click="kind='计划';load()">分享的计划</button></div>
          </div>
          <strong v-if="!profileKey && view==='mine'">{{tabs[view]}}</strong>
          <CommunityFolders v-if="!profileKey&&view==='saved'" :folders="folders" :selected="folder" @select="selectFolder"/>
          <form v-if="!detail && !authorPost && !profileKey && view in tabs" class="filters" @submit.prevent="search">
            <input v-model="input" type="search" maxlength="80" placeholder="搜索帖子、作者或话题" aria-label="搜索帖子"/>
            <button type="submit" class="primary"><Search :size="16"/> 搜索</button>
            <div class="row">
              <select v-model="category" aria-label="筛选分类" @change="load()">
                <option value="">全部分类</option><option v-for="c in categories" :key="c">{{c}}</option>
              </select>
              <select v-if="view!=='plans'" v-model="kind" aria-label="筛选类型" @change="load()">
                <option value="">全部类型</option><option v-for="k in kinds" :key="k">{{k}}</option>
              </select>
              <button v-if="topic" type="button" class="plain-button" @click="topic='';load()"># {{topic}} ×</button>
            </div>
          </form>
          <small v-if="!profileKey && view==='hot'" class="hint">近 7 天的帖子，按点赞、收藏和讨论热度排序</small>
        </section>
        <CommunityExamples v-if="view==='plans'&&!detail&&!profileKey&&!authorPost" :category="category" :keyword="keyword"/>
        <strong v-if="view==='plans'">社区分享</strong>
        <CommunityHistory v-if="view === 'blocks' || view === 'imports'" :key="view+refreshVersion" :kind="view" />
        <CommunityAppeals v-else-if="view === 'appeals'" :key="app.profile?.id+'/'+refreshVersion" />
        <section v-else-if="loading" class="community-card" role="status">正在加载…</section>
        <section v-else-if="error" class="community-card">
          <p role="alert">{{ error }}</p><button @click="load(page)">重试</button>
        </section>
        <section v-else-if="view==='fans'||view==='friends'" class="community-card">
          <h2>{{view==='fans'?'我的粉丝':'我的关注'}}</h2>
          <p class="hint" v-if="!people.length">{{view==='fans'?'还没有粉丝，分享一份计划让大家认识你。':'还没有关注任何人。点击帖子上的「关注」试试。'}}</p>
          <button v-for="person in people" :key="person.id" class="person-row" @click="router.push('/community?profile='+person.id)">
            <span class="user-face">{{person.name.slice(0,1)}}</span>{{person.name}} <small class="publish">{{person.followed?'已关注':'查看主页'}} ›</small>
          </button>
        </section>
        <template v-else>
          <section v-if="!posts.length" class="community-card empty">
            <MessagesSquare :size="32" />
            <h2>{{ view==='plans'?'还没有匹配的社区计划':view==='following'?'关注的作者还没有新动态':topic?'来发布这个话题的第一篇内容吧':category || keyword ? '没有找到匹配的帖子' : view === 'saved' ? (folder===undefined?'还没有收藏':'这个收藏夹还是空的') : '这里还没有内容' }}</h2>
            <button v-if="category || keyword || view === 'saved' || view === 'featured'" @click="navigate('latest')">查看最新帖子</button>
            <button v-else class="primary" :disabled="!draftKey" @click="compose()">分享一份计划</button>
          </section>
          <CommunityCard v-for="post in posts" :key="post.id" :post="post" :detail="!!detail" :folder-name="folders.find(f=>f.id===post.folderId)?.name" @pinned="load(page)" @topic="chooseTopic" @follow="followed" @edit="compose(post)"
            @update="updatePost(post,$event)" @removed="removed" @unsaved="view === 'saved' && removed()">
            <template #timeline="{items}"><slot name="timeline" :items="items" /></template>
          </CommunityCard>
          <div v-if="more || page > 1" class="row end">
            <button :disabled="page === 1" @click="load(page - 1)">上一页</button>
            <span>第 {{ page }} 页</span><button :disabled="!more" @click="load(page + 1)">下一页</button>
          </div>
        </template>
        </div>
      </div>
    </template>
  </div>
</template>

<style>
.community { width:min(100%, 1120px); margin:18px auto; container-type:inline-size; min-width:0 }
.community-grid { display:grid; grid-template-columns:minmax(0,1fr) 244px; grid-template-areas:"banner banner" "stream side"; align-items:start; gap:20px }
.community-stream { grid-area:stream; min-width:0; display:grid; grid-template-columns:minmax(0,1fr); gap:16px }
.community-side { grid-area:side; display:grid; overflow:hidden; border:1px solid var(--border); background:var(--surface); border-radius:16px }
.community-side nav { display:grid; gap:4px; padding:10px }
.community .community-side nav button { gap:10px; justify-content:flex-start; border:0; font-size:14px; background:transparent }
.community .community-side nav button:is(.current,:hover) { color:var(--primary); background:var(--primary-soft) }
.community-tabs { display:flex; gap:18px; align-items:center; flex-wrap:wrap }
.community-tabs button { border:0; border-radius:0; padding:0 0 6px; border-bottom:2px solid transparent; font-weight:650; background:none }
.community-tabs :is(.selected,strong) { color:var(--primary); border-color:currentColor }
.community .hint { margin-top:0; line-height:1.6 }
@container (max-width: 790px) {
  .community-grid { grid-template-columns:minmax(0,1fr); grid-template-areas:"banner" "side" "stream"; gap:12px }
  .community-side nav { grid-template-columns:repeat(auto-fit,minmax(105px,1fr)); padding:6px }
  .community .community-side nav button { padding:0 4px; justify-content:center; font-size:13px; gap:5px }
}
.community .community-card { display:grid; grid-template-columns:minmax(0,1fr); gap:14px; padding:22px; border:1px solid var(--border); border-radius:16px; background:var(--surface); box-shadow:var(--shadow-soft); overflow-wrap:anywhere }
.community h2 { font-size:18px; margin:0; line-height:1.45 }
.community .row, .community .plan-row { display:flex; flex-wrap:wrap; align-items:center; gap:10px }
.community .end { justify-content:flex-end }
.community .publish { margin-left:auto }
.community button { display:inline-flex; align-items:center; justify-content:center; gap:6px }
.community .filters input { flex:1 1 145px; min-width:0 }
.community .filters select, .community .plan-row select, .community .plan-row input[type=time] { width:auto }
.community .plan-row { padding:12px 0; border-top:1px solid var(--border-soft); align-items:flex-end }
.community .plan-row label { display:grid; gap:5px; font-size:13px }
.community .plan-block { background:var(--surface-muted); padding:15px; border-radius:12px }
.community .empty { justify-items:center; padding-block:46px; color:var(--muted-strong) }
.community [role=alert] { color:var(--danger, #c24140); margin:0 }
@media (max-width: 600px) {
  .community .community-card { padding:14px; gap:12px }
  .community .row { gap:6px }
  .community .plan-row .item-title { flex-basis:100%; min-width:0 }
  .community .segmented-control button { padding-inline:8px }
}
.community .square-banner { grid-area:banner;position:relative;isolation:isolate;overflow:hidden;padding:25px 30px;border-radius:20px;
  border:1px solid var(--border);background:linear-gradient(110deg,var(--surface),var(--primary-soft)) }
.square-banner .postcards { position:absolute;right:4%;top:8%;height:84%;z-index:-1 }
.square-banner .brand-line,.topic-board strong {display:flex;gap:7px;align-items:center;color:var(--primary);font-size:12px;letter-spacing:1px;font-weight:700}
.community .square-banner h2 { font-size:clamp(21px,3cqw,28px);margin:10px 0 3px;max-width:67%;overflow-wrap:anywhere }
.square-banner p,.profile-box p {margin:0;color:var(--muted-strong);font-size:14px}
.square-banner .row {margin-top:18px}
.topic-board {padding:18px 14px 12px;border-bottom:1px solid var(--border)}
.topic-board strong {font-size:15px;letter-spacing:0;margin-bottom:8px}
.topic-list {display:grid;gap:4px}
.community .topic-list button {background:none;border:0;padding:6px;gap:9px;min-width:0;justify-content:flex-start;text-align:left;font-size:14px}
.topic-list b {font-size:13px;color:var(--muted-strong)}
.topic-list button:nth-child(-n+3) b {color:#db8136}
.topic-list span {overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.topic-list small {margin-left:auto;flex:none;color:var(--muted-strong)}
.community .topic-list button:hover {background:var(--primary-soft)}
.community .filters {display:grid;grid-template-columns:minmax(0,1fr) auto;gap:10px}
.community .filters input {width:100%}
.community .filters .row {grid-column:1/-1}
.community .filters select {font-size:13px;min-height:34px;max-width:48%;padding-block:4px}
.community .inbox-entry {position:relative}
.community button.save-folder{width:fit-content;max-width:100%;font-size:13px;white-space:normal;overflow-wrap:anywhere;color:var(--primary);padding:4px 6px}
.inbox-entry span {position:absolute;top:0;right:3px;background:#c13654;color:white;border-radius:14px;padding:1px 5px;font-size:11px}
.community .profile-box {display:grid;grid-template-columns:minmax(0,1fr);gap:15px;background:linear-gradient(130deg,var(--primary-soft),var(--surface-muted) 65%);padding:18px;border-radius:16px}
.community .profile-box h2{overflow-wrap:anywhere;min-width:0}
.profile-numbers{display:grid;grid-template-columns:repeat(6,minmax(0,1fr));gap:12px 4px}
.profile-numbers span{display:grid;text-align:center;color:var(--muted-strong);font-size:13px;gap:4px}
.profile-numbers b{color:var(--text);font-size:19px}
.community .profile-box textarea{box-sizing:border-box;width:100%;min-width:0;resize:vertical;line-height:1.6;padding:10px}
.profile-box form small{display:block;width:100%;color:var(--muted-strong);line-height:1.6}
.profile-box .share-progress,.milestones strong,.milestones b{display:flex;align-items:center;gap:6px}
.profile-box .share-progress{width:100%;font-size:14px;cursor:pointer}
.community .profile-box .share-progress input{width:16px;height:16px;margin:0;accent-color:var(--primary)}
.milestones{display:grid;gap:12px;border-top:1px solid var(--border);padding-top:12px}
.milestones strong{font-size:15px}
.milestones small,.community .milestones p{font-size:13px;color:var(--muted-strong)}
.milestone-grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,155px),1fr));gap:9px}
.community .milestone-grid button{display:grid;gap:5px;justify-content:stretch;text-align:left;padding:13px;font-size:14px;background:var(--surface);border-radius:12px}
.community .milestone-grid .earned{background:linear-gradient(120deg,#fff7e5,#ffeac3);color:#84480d;border-color:#eecb8f}
.earned small{color:#885e2e}
.milestone-grid progress{width:100%;height:7px;accent-color:var(--primary)}
@container(max-width:520px){
  .community .profile-box{padding:13px;gap:12px}
  .profile-numbers{grid-template-columns:repeat(3,minmax(0,1fr))}
  .community .profile-box button{font-size:13px;padding:6px}
  .community .milestones .row{gap:6px}
  .milestones small{font-size:12px}
}
.community .user-face {display:grid;place-items:center;border-radius:50%;width:44px;height:44px;font-size:19px;color:var(--primary);background:var(--primary-soft)}
.community .person-row {justify-content:flex-start}
.community .community-side {min-width:0;grid-template-columns:minmax(0,1fr)}
.community .community-tabs {gap:14px}
.community .community-tabs button {font-size:15px}
.community-grid:not(:has(.square-banner)) {grid-template-areas:"stream side"}
@container (max-width:790px) {
  .community .square-banner {padding:18px}
  .community .square-banner .row {display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px}
  .community .square-banner .row button {min-width:0}
  .square-banner .postcards {width:28%;right:0;top:6px;height:auto}
  .square-banner p {display:none}
  .community .square-banner h2 {font-size:19px}
  .community .topic-board {padding:9px 10px;display:flex;align-items:center;gap:8px}
  .topic-board strong {font-size:12px;flex:none;margin:0}
  .topic-board strong svg,.topic-list b,.topic-list small {display:none}
  .community .topic-list,.community .community-side nav,.community .community-tabs {display:flex;flex-wrap:nowrap;overflow:auto;gap:5px;scrollbar-width:thin}
  .community .topic-list button,.community .community-side nav button,.community .community-tabs button {flex:none;white-space:nowrap;font-size:13px;min-height:34px;padding:5px 7px}
  .community .topic-list button {background:var(--primary-soft);color:var(--primary);border-radius:16px}
  .community-grid:not(:has(.square-banner)) {grid-template-areas:"stream" "side"}
}
@container (min-width:920px) {
  .community .discovery-bar .filters { grid-template-columns:minmax(0,1fr) auto auto }
  .community .discovery-bar .filters .row {grid-row:1;grid-column:2}
  .community .discovery-bar .filters select {max-width:140px}
  .community .discovery-bar .filters:has(.row button) {grid-template-columns:minmax(0,1fr) auto}
  .community .discovery-bar .filters:has(.row button) .row {grid-row:2;grid-column:1/-1}
}
.community .community-side nav .more-links,.community .community-side .more-topics {display:none}
@container (max-width:790px) {
  .community .community-side nav[aria-label] {display:grid; grid-template-columns:repeat(5,minmax(0,1fr)); gap:3px}
  .community .community-side nav[aria-label] button {display:grid;justify-items:center;align-content:center;justify-content:center;min-width:0;gap:5px;min-height:48px;font-size:12px;white-space:normal;padding:2px}
  .community .community-side nav[aria-label]:not(.expanded) button:nth-child(n+6) {display:none}
  .community .community-side .more-topics {display:block;border:0;padding:0;min-height:30px;flex:none;color:var(--primary);font-size:12px;background:none}
  .community .community-side .topic-board {align-items:flex-start}
  .community .community-side .topic-board strong {line-height:32px}
  .community .community-side .topic-list {display:grid;flex:1;min-width:0;grid-template-columns:repeat(2,minmax(0,1fr));gap:5px;overflow:visible}
  .community .community-side .topic-list button {justify-content:center}
  .community .community-side .topic-list button span {max-width:100%}
  .community .community-side .topic-board:not(.expanded) .topic-list button:nth-child(n+3) {display:none}
  .community .community-side .topic-board.expanded .topic-list button span {white-space:normal;overflow-wrap:anywhere}
}
@container (max-width:520px) {
  .community .square-banner .row button {padding-inline:2px;font-size:13px;white-space:normal}
}
</style>
