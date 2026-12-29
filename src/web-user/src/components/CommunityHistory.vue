<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useCommunityClient } from '../stores/communityClient'

interface Batch { post: number; date: string; count: number; canUndo: boolean; exampleTitle?: string }
interface Block { id: number; name: string }
const props = defineProps<{ kind: 'blocks' | 'imports' }>()
const app = useCommunityClient()
const batches = ref<Batch[]>([])
const blocks = ref<Block[]>([])
const confirm = ref<Batch>()
const busy = ref(false)
const error = ref('')
const feedback = ref('')
async function run(fn: () => Promise<void>) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try { await fn() }
  catch (e) { error.value = e instanceof Error ? e.message : '操作失败' }
  finally { busy.value = false }
}
function load() {
  return run(async () => {
    if (props.kind === 'imports') batches.value = await app.request<Batch[]>('/community/imports')
    else blocks.value = await app.request<Block[]>('/community/blocks')
  })
}
function undo(batch: Batch) {
  return run(async () => {
    const count = await app.request<number>('/community/imports/' + batch.post + '?start=' + batch.date, { method: 'DELETE' })
    batches.value = batches.value.filter(b => b !== batch)
    feedback.value = '已撤销 ' + count + ' 项个人日程'
    confirm.value = undefined
    void app.loadAll?.().catch(() => app.notify('请刷新个人日程'))
  })
}
function unblock(user: Block) {
  return run(async () => {
    await app.request('/community/blocks/' + user.id, { method: 'DELETE' })
    blocks.value = blocks.value.filter(b => b.id !== user.id)
    feedback.value = '已解除对 ' + user.name + ' 的屏蔽'
  })
}
onMounted(load)
</script>
<template>
  <section class="community-card">
    <h2>{{ kind === 'imports' ? '导入记录' : '我的屏蔽' }}</h2>
    <div v-if="error" class="row"><p role="alert">{{ error }}</p><button :disabled="busy" @click="load">刷新</button></div>
    <p v-if="feedback" role="status">{{ feedback }}</p>
    <template v-if="kind === 'imports'">
      <p class="hint">最近 30 批。只有整批日程均未变更时可以撤销，撤销后可以重新导入。</p>
      <article v-for="batch in batches" :key="batch.post + batch.date" class="record">
        <div class="row"><strong>{{ batch.date }} 开始</strong><span>{{ batch.count }} 项</span>
          <strong v-if="batch.post<0">{{batch.exampleTitle||'示例计划'}}</strong>
          <RouterLink v-else :to="{ path: '/community', query: { post: batch.post } }">查看原帖 #{{ batch.post }}</RouterLink>
          <button v-if="batch.canUndo" :disabled="busy" @click="confirm = batch">撤销导入</button>
          <small v-else>旧记录，请前往个人日程管理</small>
        </div>
        <div v-if="confirm === batch" class="row">
          <span>确定从个人日程移除本批 {{ batch.count }} 项安排？</span>
          <button :disabled="busy" @click="confirm = undefined">取消</button>
          <button :disabled="busy" @click="undo(batch)">确认撤销</button>
        </div>
      </article>
    </template>
    <div v-for="user in blocks" :key="user.id" class="row record">
      <strong>{{ user.name }}</strong><button :disabled="busy" @click="unblock(user)">解除屏蔽</button>
    </div>
    <p v-if="busy">处理中…</p>
    <p v-else-if="!error && !blocks.length && !batches.length" class="hint">暂无记录</p>
  </section>
</template>
<style scoped>
.record { border-top:1px solid var(--border-soft); padding:14px 0; display:grid; gap:10px; font-size:14px }
.record button:first-of-type { margin-left:auto }
</style>
