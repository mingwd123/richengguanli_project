<script setup lang="ts">
import { onMounted, ref } from 'vue'
import type { Page } from '../stores/community'
import { useCommunityClient } from '../stores/communityClient'

const labels = { post: '帖子下架', comment: '评论隐藏', mute: '社区禁言' }
const states = { open: '可申诉', pending: '等待复核', approved: '申诉通过', rejected: '维持原决定', closed: '处置已结束' }
interface Entry {
  id: number; kind: keyof typeof labels; summary: string; until: string | null
  state: keyof typeof states; reason: string | null; reply: string | null; active: boolean
}
const app = useCommunityClient()
const page = ref(1)
const entries = ref<Page<Entry>>({ items: [], more: false })
const drafts = ref<Record<number, string>>({})
const busy = ref(false)
const error = ref('')
const status = ref('')

async function load(next = 1) {
  busy.value = true
  error.value = ''
  try {
    entries.value = await app.request<Page<Entry>>('/community/appeals?page=' + next)
    page.value = next
  } catch (e) {
    error.value = e instanceof Error ? e.message : '处置记录加载失败'
  } finally { busy.value = false }
}
async function send(item: Entry) {
  const reason = drafts.value[item.id]?.trim()
  if (!reason || busy.value) return
  busy.value = true
  status.value = error.value = ''
  try {
    await app.request('/community/appeals/' + item.id, { method: 'POST', body: JSON.stringify({ reason }) })
    item.reason = reason
    item.state = 'pending'
    delete drafts.value[item.id]
    status.value = '已提交申诉，可在此查看复核结果。'
  } catch (e) {
    error.value = e instanceof Error ? e.message : '申诉提交失败'
  } finally { busy.value = false }
}
onMounted(() => load())
</script>

<template>
  <section class="community-card">
    <div class="row">
      <h2>我的申诉</h2>
      <button class="publish" :disabled="busy" @click="load(page)">刷新</button>
    </div>
    <p class="hint">每次处置可申诉一次。禁言期间仍可提交。请勿填写联系方式等隐私信息。</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-if="status || busy" role="status">{{ busy ? '处理中…' : status }}</p>
    <p v-if="!busy && !error && !entries.items.length">暂无社区处置记录</p>
    <article v-for="item in entries.items" :key="item.id">
      <div class="row"><strong>{{ labels[item.kind] }} · #{{ item.id }}</strong>
        <span>{{ states[item.state] }}{{ !item.active && item.state === 'rejected' ? '（已结束）' : '' }}</span>
      </div>
      <p v-if="item.until">原定截止时间 {{ new Date(item.until).toLocaleString() }}</p>
      <p v-else>{{ item.summary }}</p>
      <p v-if="item.reason">我的说明　{{ item.reason }}</p>
      <p v-if="item.reply">复核回复　{{ item.reply }}</p>
      <form v-if="item.state === 'open'" @submit.prevent="send(item)">
        <label>申诉理由<textarea v-model="drafts[item.id]" rows="3" required maxlength="500" :disabled="busy" placeholder="请说明需要重新核实的情况，最多 500 字" /></label>
        <button class="primary" :disabled="busy || !drafts[item.id]?.trim()">提交申诉</button>
      </form>
    </article>
    <div v-if="page > 1 || entries.more" class="row end">
      <button :disabled="busy || page === 1" @click="load(page - 1)">上一页</button>
      第 {{ page }} 页
      <button :disabled="busy || !entries.more" @click="load(page + 1)">下一页</button>
    </div>
  </section>
</template>

<style scoped>
article { display:grid; gap:10px; padding-block:16px; border-top:1px solid var(--border-soft); min-width:0 }
article span { margin-left:auto; color:var(--primary); font-size:14px }
article p { margin:0; white-space:pre-wrap; line-height:1.6 }
textarea { display:block; width:100%; margin:8px 0; resize:vertical }
</style>
