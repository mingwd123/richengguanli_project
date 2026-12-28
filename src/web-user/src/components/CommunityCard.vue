<script setup lang="ts">
import { onMounted, ref, nextTick } from 'vue'
import { Bookmark, CalendarDays, Heart, MessageCircle } from 'lucide-vue-next'
import { useCommunityStore, type CommunityPost, type Discussion, type Page } from '../stores/community'
import { getDisplayTimezone } from '../utils/helpers'
import CommunityPlan from './CommunityPlan.vue'
import CommunityImage from './CommunityImage.vue'

const props = defineProps<{ post: CommunityPost; detail?: boolean }>()
const emit = defineEmits<{ removed: []; unsaved: []; edit: []; update: [patch: Partial<CommunityPost>] }>()
const community = useCommunityStore()
const open = ref(false)
const planOpen = ref(false)
const busy = ref(false)
const error = ref('')
const message = ref('')
const comments = ref<Discussion[]>([])
const page = ref(1)
const more = ref(false)
const confirming = ref(false)
const replying = ref<Discussion>()
const entry = ref<HTMLInputElement>()
const target = ref<{ author: string; commentId?: number }>()
const reason = ref('')
const notice = ref('')
function reply(item: Discussion) {
  replying.value = item
  nextTick(() => entry.value?.focus())
}
function options(author: string, commentId?: number) {
  target.value = { author, commentId }
  notice.value = reason.value = ''
  nextTick(() => panel.value?.scrollIntoView?.({ block: 'nearest' }))
}
const panel = ref<HTMLElement>()
function moderate(action: 'reports' | 'block') {
  return run(async () => {
    await community.posts(path + '/' + action, 'POST', {
      commentId: target.value?.commentId, reason: reason.value, revision: props.post.revision
    })
    target.value = undefined
    if (action === 'reports') notice.value = '举报已提交，管理员会查看相关内容。'
    else emit('removed')
  })
}
onMounted(() => { if (props.detail) toggleDiscussion() })
const path = '/' + props.post.id
const stamp = (value: string) => new Date(value).toLocaleString('zh-CN', {
  timeZone: getDisplayTimezone(), dateStyle: 'medium', timeStyle: 'short'
})

async function run(action: () => Promise<void>) {
  if (busy.value) return
  error.value = ''
  busy.value = true
  try { await action() }
  catch (e) { error.value = e instanceof Error ? e.message : '操作失败' }
  finally { busy.value = false }
}

function react(kind: 'like' | 'save') {
  return run(async () => {
    const post = props.post
    const active = kind === 'like' ? !post.liked : !post.saved
    await community.posts(path + '/reactions/' + kind + '?active=' + active, 'PUT')
    if (kind === 'like') emit('update', { liked: active, likes: post.likes + (active ? 1 : -1) })
    else {
      emit('update', { saved: active })
      if (!active) emit('unsaved')
    }
  })
}
async function discussion(next = 1) {
  const result = await community.posts<Page<Discussion>>(path + '/comments?page=' + next)
  comments.value = next === 1 ? result.items : [...comments.value, ...result.items]
  more.value = result.more
  page.value = next
}
function toggleDiscussion() {
  open.value = !open.value
  if (open.value) void run(() => discussion())
}
function send() {
  if (!message.value.trim()) return
  return run(async () => {
    await community.posts(path + '/comments', 'POST', { content: message.value, replyTo: replying.value?.id })
    replying.value = undefined
    message.value = ''
    emit('update', { comments: props.post.comments + 1 })
    await discussion()
  })
}
function removeComment(id: number) {
  return run(async () => {
    await community.posts(path + '/comments/' + id, 'DELETE')
    comments.value = comments.value.filter(item => item.id !== id)
    emit('update', { comments: props.post.comments - 1 })
    await discussion()
  })
}
function withdraw() {
  return run(async () => {
    await community.posts(path, 'DELETE')
    emit('removed')
  })
}
</script>

<template>
  <article class="community-card">
    <div class="row meta">
      <span class="avatar">{{ post.author?.slice(0, 1) || '人' }}</span>
      <RouterLink class="profile-link" :to="{ path: '/community', query: { authorPost: post.id } }" :title="'查看 ' + post.author + ' 的公开主页'">{{ post.author }}</RouterLink>
      <span>{{ stamp(post.createdAt) }}</span>
      <strong v-if="post.featured" class="featured">精选</strong>
      <span class="tag">{{ post.category }}</span>
      <small v-if="post.revision > 1">已编辑</small>
      <template v-if="post.mine && !confirming">
        <button class="plain-button aside" @click="emit('edit')">编辑</button>
        <button class="plain-button" @click="confirming = true">撤回</button>
      </template>
      <button v-if="!post.mine" class="plain-button aside" @click="options(post.author)">举报 / 屏蔽</button>
    </div>
    <div v-if="confirming" class="row">
      <span>撤回后无法恢复，不影响已导入的副本。</span>
      <button :disabled="busy" @click="confirming = false">取消</button>
      <button :disabled="busy" @click="withdraw">确认撤回</button>
    </div>
    <h2>{{ post.title }}</h2>
    <p class="copy" :class="{ brief: !open }">{{ post.content }}</p>
    <div v-if="post.mine && post.imageState === 'pending'" class="image-note">
      配图审核中，暂不对其他用户展示。正文和计划已发布。
    </div>
    <div v-if="post.mine && post.imageState === 'rejected'" class="image-note">
      <strong>配图未通过审核</strong>
      <p>{{ post.imageNote }}</p>
      <button class="plain-button" @click="emit('edit')">编辑并替换配图</button>
    </div>
    <CommunityImage v-if="post.hasImage" :id="post.id" :revision="post.revision" />
    <div v-if="post.items.length" class="row summary">
      <CalendarDays :size="20" />
      <strong>{{ Math.max(...post.items.map(item => item.day)) }} 天计划</strong>
      <span>{{ post.items.length }} 项 · 共 {{ post.items.reduce((n, item) => n + item.minutes, 0) }} 分钟</span>
      <button class="aside" :aria-expanded="planOpen" @click="planOpen = !planOpen">{{ planOpen ? '收起计划' : '查看与使用' }}</button>
    </div>
    <slot v-if="post.items.length && !planOpen" name="timeline" :items="post.items" />
    <CommunityPlan v-if="planOpen" :post="post" />
    <div class="row actions">
      <button :disabled="busy" :aria-pressed="post.liked" @click="react('like')"><Heart :size="16" /> {{ post.liked ? '已赞' : '赞' }} {{ post.likes }}</button>
      <button :disabled="busy" :aria-pressed="post.saved" @click="react('save')"><Bookmark :size="16" />{{ post.saved ? '已收藏' : '收藏' }}</button>
      <button :disabled="busy" :aria-expanded="open" @click="toggleDiscussion"><MessageCircle :size="16" />{{ open ? '收起讨论' : '全文与讨论' }} {{ post.comments }}</button>
    </div>
    <section v-if="target" ref="panel" class="plan-block discussion">
      <strong>{{ target.author }} 的{{ target.commentId ? '评论' : '帖子' }}</strong>
      <textarea v-model.trim="reason" rows="2" maxlength="300" placeholder="请说明举报原因，最多 300 字" aria-label="举报原因" />
      <p v-if="post.hasImage && !target.commentId" class="hint">提交后会保存当前公开配图供管理员核查。</p>
      <p class="hint">屏蔽后双方将看不到彼此的帖子和评论。可在「我的屏蔽」解除。</p>
      <div class="row">
        <button :disabled="busy" @click="target = undefined">取消</button>
        <button :disabled="busy" @click="moderate('block')">屏蔽此人</button>
        <button class="primary" :disabled="busy || !reason" @click="moderate('reports')">提交举报</button>
      </div>
    </section>
    <p v-if="notice" role="status">{{ notice }}</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <section v-if="open" class="discussion">
      <div v-if="replying" class="row meta">回复 {{ replying.author }} · {{ replying.content.slice(0, 40) }}
        <button class="plain-button" @click="replying = undefined">取消回复</button>
      </div>
      <form class="row" @submit.prevent="send">
        <input ref="entry" v-model="message" :disabled="busy" placeholder="写下你的看法…" aria-label="评论" maxlength="800" />
        <button class="primary" :disabled="busy || !message.trim()">{{ replying ? '回复' : '评论' }}</button>
      </form>
      <div v-for="item in comments" :key="item.id" class="comment" :class="{ reply: item.replyTo }">
        <div class="row meta"><strong>{{ item.author }}</strong>{{ stamp(item.createdAt) }}
          <button class="plain-button aside" :disabled="busy" @click="reply(item)">回复</button>
          <button v-if="item.mine" class="plain-button" :disabled="busy" @click="removeComment(item.id)">删除</button>
          <button v-else class="plain-button" @click="options(item.author, item.id)">举报 / 屏蔽</button>
        </div>
        <p class="copy"><span v-if="item.replyTo" class="reply-target">回复 {{ item.replyAuthor || '不可见的评论' }}　</span>{{ item.content }}</p>
      </div>
      <button v-if="more" :disabled="busy" @click="run(() => discussion(page + 1))">更多评论</button>
    </section>
  </article>
</template>

<style scoped>
.image-note { padding:12px 14px; border-radius:10px; background:var(--surface-muted); line-height:1.6; font-size:14px }
.image-note p { margin:4px 0; white-space:pre-wrap }
.reply { margin-left:20px; padding-left:14px; border-left:2px solid var(--border-soft) }
.reply-target { color:var(--primary); font-size:13px }
.discussion .comment .plain-button, .meta .plain-button { font-size:12px; min-height:26px; padding:0 6px }
.discussion .comment p { margin-top:5px }
.meta { font-size:13px; color:var(--muted) }
.meta strong { color:var(--text) }
.profile-link { color:var(--text); font-weight:700; text-decoration:none }
.profile-link:hover { text-decoration:underline }
.meta .featured { color:var(--primary); padding:3px 7px; border-radius:6px; background:var(--primary-soft) }
.avatar { display:grid; place-items:center; width:30px; height:30px; border-radius:50%; background:var(--primary-soft); color:var(--primary); font-weight:700 }
.aside { margin-left:auto }
.copy { white-space:pre-wrap; line-height:1.8; margin:0 }
.brief { display:-webkit-box; -webkit-line-clamp:4; -webkit-box-orient:vertical; overflow:hidden }
.summary { background:var(--primary-soft); color:var(--primary); padding:12px; border-radius:10px }
.summary span { color:var(--muted-strong); font-size:13px }
.actions button { background:none; border:0; font-size:13px; padding:6px }
.actions button[aria-pressed=true] { color:var(--primary); background:var(--primary-soft) }
.discussion { display:grid; gap:12px }
.discussion input { flex:1; min-width:100px }
.comment { border-top:1px solid var(--border); padding-top:12px }
</style>
