<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Bookmark, CalendarDays, FilePenLine, History, MessagesSquare, Plus, Search, UserRoundMinus } from 'lucide-vue-next'
import { useCommunityClient } from '../stores/communityClient'
import CommunityHistory from '../components/CommunityHistory.vue'
import CommunityAppeals from '../components/CommunityAppeals.vue'
import { Scale } from 'lucide-vue-next'
import { categories, useCommunityStore, type CommunityPost, type Page } from '../stores/community'
import CommunityCard from '../components/CommunityCard.vue'
import CommunityComposer from '../components/CommunityComposer.vue'

const community = useCommunityStore()
const app = useCommunityClient()
const route = useRoute()
const router = useRouter()
const tabs = { latest: '最新动态', featured: '精选', plans: '计划库', mine: '我的发布', saved: '我的收藏' }
type Tab = keyof typeof tabs | 'imports' | 'blocks' | 'appeals'
const view = ref<Tab>('latest')
const detail = computed(() => typeof route.query.post === 'string' && /^\d+$/.test(route.query.post) ? route.query.post : '')
const authorPost = computed(() => typeof route.query.authorPost === 'string' && /^\d+$/.test(route.query.authorPost) ? route.query.authorPost : '')
const editing = ref<CommunityPost>()
const draftKey = computed(() => app.profile?.id ? 'dayliane.community.draft.v1.' + app.profile.id : '')
const hasDraft = ref(false)
function checkDraft() {
  try { hasDraft.value = !!draftKey.value && !!localStorage.getItem(draftKey.value) } catch { hasDraft.value = false }
}
watch(draftKey, checkDraft, { immediate: true })
function compose(post?: CommunityPost) {
  editing.value = post
  composing.value = true
}
function cancel() {
  composing.value = false
  checkDraft()
}
function navigate(tab: Tab) {
  view.value = tab
  category.value = keyword.value = input.value = ''
  if (detail.value || authorPost.value) void router.replace('/community')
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

async function load(next = 1) {
  const current = ++sequence
  error.value = ''
  if (view.value === 'imports' || view.value === 'blocks' || view.value === 'appeals') { loading.value = false; return }
  loading.value = true
  page.value = next
  const params = new URLSearchParams({ view: view.value, category: category.value, keyword: keyword.value, page: String(next) })
  try {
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
  if (editing.value) void load(page.value)
  else navigate('latest')
  editing.value = undefined
}
function removed() {
  if (detail.value || authorPost.value) { navigate('latest'); return }
  void load(posts.value.length === 1 && page.value > 1 ? page.value - 1 : page.value)
}
watch([detail, authorPost], () => {
  if (detail.value || authorPost.value) view.value = 'latest'
  cancel()
  if (community.enabled) void load()
})
watch(() => community.enabled, enabled => {
  if (enabled) void load()
  else { sequence++; posts.value = []; composing.value = false }
}, { immediate: true })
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
  if(['imports','blocks','appeals'].includes(view.value))refreshVersion.value++
  else await load(page.value)
}
defineExpose({refreshCurrent,composing})
onMounted(() => { if (!community.loading) void community.refresh() })
</script>

<template>
  <div class="community">
    <section v-if="!community.enabled" class="community-card">
      <p>{{ community.loading ? '正在获取社区状态…' : community.error || '社区暂未开放' }}</p>
      <button v-if="!community.loading" @click="community.refresh">重新检查</button>
    </section>
    <template v-else>
      <CommunityComposer v-if="composing" :post="editing" :draft-key="draftKey" @cancel="cancel" @published="reset" />
      <div v-else class="community-grid">
        <aside class="community-side">
          <div class="community-intro">
            <div class="community-brand"><CalendarDays :size="21" /> 计划与交流</div>
            <p>分享一段经历，或把一份好计划带进自己的日历。</p>
            <button class="primary" :disabled="!draftKey" @click="compose()">
              <Plus :size="17" /> {{ hasDraft ? '继续本机草稿' : '发布到社区' }}
            </button>
          </div>
          <nav aria-label="我的社区">
            <button :class="{ current:view==='mine' }" @click="navigate('mine')"><FilePenLine :size="16" />我的发布</button>
            <button :class="{ current:view==='saved' }" @click="navigate('saved')"><Bookmark :size="16" />我的收藏</button>
            <button :class="{ current:view==='imports' }" @click="navigate('imports')"><History :size="16" />导入记录</button>
            <button :class="{ current:view==='blocks' }" @click="navigate('blocks')"><UserRoundMinus :size="16" />我的屏蔽</button>
            <button :class="{ current:view==='appeals' }" @click="navigate('appeals')"><Scale :size="16" />我的申诉</button>
          </nav>
        </aside>
        <div class="community-stream">
        <section class="community-card">
          <div class="row">
            <div class="community-tabs">
              <button :class="{ selected: !detail && !authorPost && view === 'latest' }" @click="navigate('latest')">最新动态</button>
              <button :class="{ selected: view === 'featured' }" @click="navigate('featured')">精选</button>
              <button :class="{ selected: !detail && view === 'plans' }" @click="navigate('plans')">计划库</button>
              <strong v-if="detail">帖子详情</strong>
              <strong v-else-if="view === 'mine' || view === 'saved'">{{ tabs[view] }}</strong>
            </div>
            <button v-if="detail || authorPost" class="publish" @click="navigate('latest')">返回列表</button>
          </div>
          <h2 v-if="authorPost && !loading && !error && posts.length">{{ posts[0].author }} 的公开主页</h2>
          <form v-if="!detail && !authorPost && view in tabs" class="row filters" @submit.prevent="keyword = input.trim(); load()">
            <select v-model="category" aria-label="筛选分类" @change="load()">
              <option value="">全部分类</option><option v-for="c in categories" :key="c">{{ c }}</option>
            </select>
            <input v-model="input" type="search" maxlength="80" placeholder="搜索标题或正文" aria-label="搜索帖子" />
            <button type="submit"><Search :size="16" /> 搜索</button>
          </form>
        </section>
        <CommunityHistory v-if="view === 'blocks' || view === 'imports'" :key="view+refreshVersion" :kind="view" />
        <CommunityAppeals v-else-if="view === 'appeals'" :key="app.profile?.id+'/'+refreshVersion" />
        <section v-else-if="loading" class="community-card" role="status">正在加载…</section>
        <section v-else-if="error" class="community-card">
          <p role="alert">{{ error }}</p><button @click="load(page)">重试</button>
        </section>
        <template v-else>
          <section v-if="!posts.length" class="community-card empty">
            <MessagesSquare :size="32" />
            <h2>{{ category || keyword ? '没有找到匹配的帖子' : view === 'saved' ? '还没有收藏' : '这里还没有内容' }}</h2>
            <button v-if="category || keyword || view === 'saved' || view === 'featured'" @click="navigate('latest')">查看最新帖子</button>
            <button v-else class="primary" :disabled="!draftKey" @click="compose()">分享一份计划</button>
          </section>
          <CommunityCard v-for="post in posts" :key="post.id" :post="post" :detail="!!detail" @edit="compose(post)"
            @update="Object.assign(post, $event)" @removed="removed" @unsaved="view === 'saved' && removed()">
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
.community-grid { display:grid; grid-template-columns:minmax(0,1fr) 244px; grid-template-areas:"stream side"; align-items:start; gap:20px }
.community-stream { grid-area:stream; min-width:0; display:grid; grid-template-columns:minmax(0,1fr); gap:16px }
.community-side { grid-area:side; display:grid; overflow:hidden; border:1px solid var(--border); background:var(--surface); border-radius:16px }
.community-intro { display:grid; gap:14px; padding:22px 18px; background:linear-gradient(145deg,var(--primary-soft),var(--surface)) }
.community-brand { display:flex; gap:8px; align-items:center; font-size:17px; font-weight:700; color:var(--primary) }
.community-intro p { font-size:13px; color:var(--muted-strong); line-height:1.75 }
.community-side nav { display:grid; gap:4px; padding:10px }
.community .community-side nav button { gap:10px; justify-content:flex-start; border:0; font-size:14px; background:transparent }
.community .community-side nav button:is(.current,:hover) { color:var(--primary); background:var(--primary-soft) }
.community-tabs { display:flex; gap:18px; align-items:center; flex-wrap:wrap }
.community-tabs button { border:0; border-radius:0; padding:0 0 6px; border-bottom:2px solid transparent; font-weight:650; background:none }
.community-tabs :is(.selected,strong) { color:var(--primary); border-color:currentColor }
.community .hint { margin-top:0; line-height:1.6 }
@container (max-width: 790px) {
  .community-grid { grid-template-columns:minmax(0,1fr); grid-template-areas:"side" "stream"; gap:12px }
  .community-intro { display:flex; align-items:center; justify-content:space-between; flex-wrap:wrap; padding:14px }
  .community-intro p { display:none }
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
</style>
