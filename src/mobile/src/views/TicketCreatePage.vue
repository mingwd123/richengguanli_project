<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import { apiUpload } from '@web/api/http'
import {
  TICKET_CATEGORY_LABELS,
  TICKET_MODULE_LABELS,
  type TicketCategory,
  type TicketDetail,
  type TicketModule,
} from '@web/utils/ticketLabels'

const router = useRouter()
const auth = useAuthStore()
const toast = useToast()

const form = ref({
  title: '',
  category: 'bug' as TicketCategory,
  module: 'schedule' as TicketModule,
  description: '',
  steps: '',
  expectedResult: '',
})
const attachments = ref<Array<{ id: number; name: string }>>([])
const uploading = ref(false)
const submitting = ref(false)
const formError = ref('')

const categoryOptions = Object.entries(TICKET_CATEGORY_LABELS) as Array<[TicketCategory, string]>
const moduleOptions = Object.entries(TICKET_MODULE_LABELS) as Array<[TicketModule, string]>

async function pickFiles(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  input.value = ''
  for (const file of files) {
    if (attachments.value.length >= 5) { toast.error('最多上传 5 张截图'); break }
    if (file.size > 10 * 1024 * 1024) { toast.error(`「${file.name}」超过 10MB`); continue }
    uploading.value = true
    try {
      const data = new FormData()
      data.append('file', file)
      const uploaded = await apiUpload<{ id: number }>('/tickets/attachments', data, auth.accessToken)
      attachments.value.push({ id: uploaded.id, name: file.name })
    } catch (e: any) {
      toast.error(e?.message || '截图上传失败')
    } finally {
      uploading.value = false
    }
  }
}

function removeAttachment(id: number) {
  attachments.value = attachments.value.filter(item => item.id !== id)
  void auth.authedRequest(`/tickets/attachments/${id}`, { method: 'DELETE' }).catch(() => {})
}

async function submit() {
  formError.value = ''
  if (form.value.title.trim().length < 5) { formError.value = '标题至少 5 个字'; return }
  if (form.value.description.trim().length < 10) { formError.value = '问题描述至少 10 个字'; return }
  if (submitting.value) return
  submitting.value = true
  try {
    const created = await auth.authedRequest<TicketDetail>('/tickets', {
      method: 'POST',
      body: JSON.stringify({
        title: form.value.title.trim(),
        category: form.value.category,
        module: form.value.module,
        description: form.value.description.trim(),
        steps: form.value.steps.trim() || null,
        expectedResult: form.value.expectedResult.trim() || null,
        pagePath: null,
        attachmentIds: attachments.value.map(item => item.id),
        idempotencyKey: `app-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`,
      }),
    })
    toast.success('工单已提交，进展会通过通知更新')
    router.replace(`/tickets/${created.id}`)
  } catch (e: any) {
    formError.value = e?.message || '提交失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>新建工单</h1>
    </header>

    <section class="card form-card">
      <label class="field">
        <span>标题</span>
        <input v-model="form.title" type="text" maxlength="120" placeholder="一句话概括问题" />
      </label>

      <div class="field-row">
        <label class="field">
          <span>类型</span>
          <select v-model="form.category">
            <option v-for="[value, label] in categoryOptions" :key="value" :value="value">{{ label }}</option>
          </select>
        </label>
        <label class="field">
          <span>所属模块</span>
          <select v-model="form.module">
            <option v-for="[value, label] in moduleOptions" :key="value" :value="value">{{ label }}</option>
          </select>
        </label>
      </div>

      <label class="field">
        <span>问题描述</span>
        <textarea v-model="form.description" rows="4" placeholder="发生了什么？在什么操作后出现？"></textarea>
      </label>
      <label class="field">
        <span>复现步骤（可选）</span>
        <textarea v-model="form.steps" rows="3" placeholder="1. … 2. …"></textarea>
      </label>
      <label class="field">
        <span>期望结果（可选）</span>
        <textarea v-model="form.expectedResult" rows="2"></textarea>
      </label>

      <div class="field">
        <span>截图（可选，最多 5 张，单张 ≤10MB）</span>
        <div class="attachment-row">
          <span v-for="item in attachments" :key="item.id" class="attachment-chip">
            {{ item.name }}
            <button type="button" aria-label="移除截图" @click="removeAttachment(item.id)">×</button>
          </span>
          <label v-if="attachments.length < 5" class="ghost-button small upload-button">
            {{ uploading ? '上传中…' : '添加截图' }}
            <input type="file" accept="image/*" multiple hidden :disabled="uploading" @change="pickFiles" />
          </label>
        </div>
      </div>

      <p v-if="formError" class="form-error">{{ formError }}</p>
      <button class="primary-button" type="button" :disabled="submitting || uploading" @click="submit">
        {{ submitting ? '提交中…' : '提交工单' }}
      </button>
    </section>
  </div>
</template>
