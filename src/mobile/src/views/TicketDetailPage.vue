<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import { apiDownload, apiUpload } from '@web/api/http'
import StateBlock from '@/components/StateBlock.vue'
import {
  ticketCategoryLabel,
  ticketCloseReasonLabel,
  ticketModuleLabel,
  ticketStatusLabel,
  type TicketAttachmentView,
  type TicketDetail,
  type TicketMessage,
} from '@web/utils/ticketLabels'
import { formatTime } from '@web/utils/helpers'

const route = useRoute()
const auth = useAuthStore()
const toast = useToast()

const loading = ref(true)
const error = ref('')
const detail = ref<TicketDetail | null>(null)
const messages = ref<TicketMessage[]>([])
const imageUrls = ref(new Map<number, string>())

const replyContent = ref('')
const replyAttachments = ref<Array<{ id: number; name: string }>>([])
const uploading = ref(false)
const submitting = ref(false)
const replyError = ref('')

const ticketId = () => Number(route.params.id)

/** 图片需要 Authorization，先取 Blob 再转 object URL（与 web 端一致）。 */
async function preloadImages(attachments: TicketAttachmentView[]) {
  for (const attachment of attachments) {
    if (!attachment.mimeType.startsWith('image/') || imageUrls.value.has(attachment.id)) continue
    try {
      const blob = await apiDownload(`/tickets/attachments/${attachment.id}`, auth.accessToken)
      imageUrls.value.set(attachment.id, URL.createObjectURL(blob))
    } catch {
      // 单张图片失败不阻塞详情展示
    }
  }
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [data, messageRes] = await Promise.all([
      auth.authedRequest<TicketDetail>(`/tickets/${ticketId()}`),
      auth.authedRequest<{ items: TicketMessage[]; total: number }>(`/tickets/${ticketId()}/messages?page=1&size=50`),
    ])
    detail.value = data
    messages.value = messageRes.items
    await preloadImages([...data.attachments, ...messageRes.items.flatMap(m => m.attachments)])
  } catch (e: any) {
    error.value = e?.code === 503 ? '问题反馈模块当前已关闭' : e?.message || '工单详情加载失败'
  } finally {
    loading.value = false
  }
}

async function toggleFollow() {
  const d = detail.value
  if (!d?.viewer) return
  try {
    detail.value = await auth.authedRequest<TicketDetail>(`/tickets/${d.id}/follow`, {
      method: d.viewer.following ? 'DELETE' : 'PUT',
    })
    toast.success(detail.value.viewer?.following ? '已关注，进展会通知你' : '已取消关注')
  } catch (e: any) {
    toast.error(e?.message || '操作失败')
  }
}

async function toggleSameIssue() {
  const d = detail.value
  if (!d?.viewer) return
  try {
    detail.value = await auth.authedRequest<TicketDetail>(`/tickets/${d.id}/same-issue`, {
      method: d.viewer.reacted ? 'DELETE' : 'PUT',
    })
  } catch (e: any) {
    toast.error(e?.message || '操作失败')
  }
}

async function pickReplyFiles(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  input.value = ''
  for (const file of files) {
    if (replyAttachments.value.length >= 5) { toast.error('每条回复最多 5 张截图'); break }
    if (file.size > 10 * 1024 * 1024) { toast.error(`「${file.name}」超过 10MB`); continue }
    uploading.value = true
    try {
      const data = new FormData()
      data.append('file', file)
      const uploaded = await apiUpload<{ id: number }>('/tickets/attachments', data, auth.accessToken)
      replyAttachments.value.push({ id: uploaded.id, name: file.name })
    } catch (e: any) {
      toast.error(e?.message || '截图上传失败')
    } finally {
      uploading.value = false
    }
  }
}

function removeReplyAttachment(id: number) {
  replyAttachments.value = replyAttachments.value.filter(item => item.id !== id)
  void auth.authedRequest(`/tickets/attachments/${id}`, { method: 'DELETE' }).catch(() => {})
}

async function submitReply() {
  replyError.value = ''
  if (!replyContent.value.trim() && !replyAttachments.value.length) {
    replyError.value = '请填写回复内容或添加截图'
    return
  }
  if (submitting.value) return
  submitting.value = true
  try {
    await auth.authedRequest(`/tickets/${ticketId()}/messages`, {
      method: 'POST',
      body: JSON.stringify({
        content: replyContent.value,
        attachmentIds: replyAttachments.value.map(item => item.id),
        idempotencyKey: `app-reply-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`,
      }),
    })
    replyContent.value = ''
    replyAttachments.value = []
    toast.success('回复已发布')
    await load()
  } catch (e: any) {
    replyError.value = e?.message || '回复失败，内容已保留可重试'
  } finally {
    submitting.value = false
  }
}

onMounted(load)
onUnmounted(() => {
  for (const url of imageUrls.value.values()) URL.revokeObjectURL(url)
})
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>{{ detail?.ticketNo || '工单详情' }}</h1>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />

    <template v-else-if="detail">
      <section class="card">
        <div class="card-title-row">
          <h2 class="ticket-title">{{ detail.title }}</h2>
          <span class="status-pill" :class="{ done: detail.status === 'resolved' || detail.status === 'closed' }">
            {{ ticketStatusLabel(detail.status) }}
          </span>
        </div>
        <p class="card-detail">
          {{ ticketCategoryLabel(detail.category) }} · {{ ticketModuleLabel(detail.module) }} · {{ detail.authorName }} · {{ formatTime(detail.createdAt) }}
        </p>
        <p class="ticket-text">{{ detail.description }}</p>
        <template v-if="detail.steps">
          <h3 class="ticket-subhead">复现步骤</h3>
          <p class="ticket-text">{{ detail.steps }}</p>
        </template>
        <template v-if="detail.expectedResult">
          <h3 class="ticket-subhead">期望结果</h3>
          <p class="ticket-text">{{ detail.expectedResult }}</p>
        </template>
        <p v-if="detail.closeReason" class="card-detail">关闭原因：{{ ticketCloseReasonLabel(detail.closeReason) }}</p>
        <p v-if="detail.resolution" class="card-detail">处理结论：{{ detail.resolution }}</p>

        <div v-if="detail.attachments.length" class="attachment-gallery">
          <img
            v-for="item in detail.attachments"
            :key="item.id"
            :src="imageUrls.get(item.id)"
            :alt="item.name || '截图'"
            loading="lazy"
          />
        </div>

        <div class="ticket-actions" v-if="detail.viewer">
          <button class="ghost-button small" type="button" @click="toggleFollow">
            {{ detail.viewer.following ? '取消关注' : '关注' }}（{{ detail.followerCount }}）
          </button>
          <button
            class="ghost-button small"
            :class="{ 'same-issue-active': detail.viewer.reacted }"
            type="button"
            @click="toggleSameIssue"
          >我也遇到（{{ detail.reactionCount }}）</button>
        </div>
      </section>

      <section class="card">
        <h2>回复（{{ messages.length }}）</h2>
        <StateBlock v-if="!messages.length" kind="empty" title="暂无回复" />
        <ul v-else class="item-list">
          <li v-for="m in messages" :key="m.id" class="message-row">
            <div class="notice-head">
              <span class="notice-title">
                {{ m.actorName }}
                <span v-if="m.isAdmin" class="chip">官方</span>
              </span>
              <span class="notice-time">{{ formatTime(m.createdAt) }}</span>
            </div>
            <p class="ticket-text">{{ m.content }}</p>
            <div v-if="m.attachments.length" class="attachment-gallery">
              <img
                v-for="item in m.attachments"
                :key="item.id"
                :src="imageUrls.get(item.id)"
                :alt="item.name || '截图'"
                loading="lazy"
              />
            </div>
          </li>
        </ul>

        <div class="reply-box">
          <textarea v-model="replyContent" rows="3" placeholder="补充信息或回复进展…"></textarea>
          <div class="attachment-row">
            <span v-for="item in replyAttachments" :key="item.id" class="attachment-chip">
              {{ item.name }}
              <button type="button" aria-label="移除截图" @click="removeReplyAttachment(item.id)">×</button>
            </span>
            <label v-if="replyAttachments.length < 5" class="ghost-button small upload-button">
              {{ uploading ? '上传中…' : '添加截图' }}
              <input type="file" accept="image/*" multiple hidden :disabled="uploading" @change="pickReplyFiles" />
            </label>
          </div>
          <p v-if="replyError" class="form-error">{{ replyError }}</p>
          <button class="primary-button" type="button" :disabled="submitting || uploading" @click="submitReply">
            {{ submitting ? '发布中…' : '发布回复' }}
          </button>
        </div>
      </section>
    </template>
  </div>
</template>
