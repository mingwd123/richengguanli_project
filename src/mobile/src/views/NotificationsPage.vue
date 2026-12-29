<script setup lang="ts">
import PullRefresh from '@/components/PullRefresh.vue'
import { computed, onMounted, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import { useUnreadStore } from '@/stores/unread'
import { noticeKind, noticeTarget } from '@/utils/notices'
import { collectPages } from '@/utils/planner'
import StateBlock from '@/components/StateBlock.vue'
import type { Notification, PageResult } from '@web/types'
import { formatTime } from '@web/utils/helpers'

const unread = useUnreadStore()
const onlyUnread = ref(false)
const auth = useAuthStore()
const toast = useToast()
const loading = ref(true)
const error = ref('')
const items = ref<Notification[]>([])
const marking = ref(false)
const visible = computed(() => onlyUnread.value ? items.value.filter(n => !n.isRead) : items.value)
const count = computed(() => items.value.filter(n => !n.isRead).length)

async function read(n: Notification) {
  if (n.isRead || marking.value) return
  marking.value = true
  try {
    await auth.authedRequest('/notifications/' + n.id + '/read', {method:'PUT'})
    n.isRead = true
    await unread.refresh()
  } catch {
    toast.error('未能标为已读，请稍后重试')
  } finally {
    marking.value = false
  }
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    items.value = await collectPages(page => auth.authedRequest<PageResult<Notification>>(
      '/notifications?page=' + page + '&size=50&sort=created_desc',
    ))
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

async function markAllRead() {
  if (marking.value) return
  marking.value = true
  try {
    await auth.authedRequest('/notifications/read-all', { method: 'PUT' })
    items.value = items.value.map(n => ({ ...n, isRead: true }))
    unread.clear()
    toast.success('已全部标记为已读')
  } catch (e: any) {
    toast.error(e?.message || '操作失败')
  } finally {
    marking.value = false
  }
}

async function refreshInbox(){
  await Promise.all([load(),unread.refresh()])
}
onMounted(load)
</script>

<template>
  <div class="page planner inbox">
    <PullRefresh :refresh="refreshInbox" :disabled="loading || marking"/>
    <header class="page-header">
      <h1>通知中心</h1>
      <router-link to="/mine/notification-settings">通知偏好 ›</router-link>
    </header>
    <nav aria-label="通知筛选">
      <button :aria-pressed="!onlyUnread" @click="onlyUnread=false">全部</button>
      <button :aria-pressed="onlyUnread" @click="onlyUnread=true">未读 {{ count }}</button>
      <button v-if="count" class="read-all" :disabled="marking" @click="markAllRead">全部已读</button>
    </nav>
    <StateBlock v-if="loading" kind="loading"/>
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load"/>
    <StateBlock v-else-if="!visible.length" kind="empty" :title="onlyUnread ? '没有未读通知' : '暂无通知'"/>
    <article v-for="n in visible" v-else :key="n.id" class="card" :class="{fresh:!n.isRead}">
      <header><b>{{ noticeKind(n) }}</b><time>{{ formatTime(n.createdAt) }}</time><small>{{ n.isRead ? '已读' : '未读' }}</small></header>
      <h2>{{ n.title }}</h2>
      <p>{{ n.content }}</p>
      <footer v-if="!n.isRead || noticeTarget(n)">
        <router-link v-if="noticeTarget(n)" :to="noticeTarget(n)" @click="read(n)">{{ n.relatedType === 'community_dm' ? '查看私信' : n.relatedType?.startsWith('recruit_') ? '查看招募' : n.relatedType === 'community_follow' ? '查看主页' : n.type === 'community' ? '查看讨论' : '查看详情' }} ›</router-link>
        <button v-if="!n.isRead" class="read-all" :disabled="marking" @click="read(n)">标为已读</button>
      </footer>
    </article>
  </div>
</template>

<style scoped>
.inbox {gap:12px}
header,nav,footer {display:flex;align-items:center;gap:8px}
button,a {display:inline-flex;align-items:center;justify-content:center;min-height:44px;padding:0;background:none;border:none;font-size:14px;color:var(--brand-strong);text-decoration:none}
nav {padding:4px 10px 4px 4px;background:var(--card);border-radius:16px}
nav button {padding:0 10px}
nav [aria-pressed=true] {background:var(--mist);border-radius:12px;font-weight:600}
.read-all,small {margin-left:auto}
article {border-radius:18px;padding:16px;overflow-wrap:anywhere}
article:has(footer) {padding-bottom:4px}
article header {color:var(--text-secondary);font-size:12px}
article b {background:var(--surface);border-radius:8px;padding:4px 9px}
.fresh b,.fresh small {color:var(--brand-strong)}
.fresh b {background:var(--mist)}
.fresh small:before {content:"";display:inline-block;border-radius:50%;background:var(--brand);height:7px;width:7px;margin-right:5px}
article h2 {font-size:16px;margin:10px 0 5px}
article p {font-size:14px;line-height:1.65;color:var(--text-secondary);margin:0;white-space:pre-wrap}
footer {margin-top:6px}
</style>
