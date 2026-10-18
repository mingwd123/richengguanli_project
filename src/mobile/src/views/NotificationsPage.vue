<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import type { Notification, PageResult } from '@web/types'
import { formatTime } from '@web/utils/helpers'

const auth = useAuthStore()
const toast = useToast()
const loading = ref(true)
const error = ref('')
const items = ref<Notification[]>([])
const marking = ref(false)

async function load() {
  loading.value = true
  error.value = ''
  try {
    const res = await auth.authedRequest<PageResult<Notification>>('/notifications?page=1&size=50&sort=created_desc')
    items.value = res.list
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
    toast.success('已全部标记为已读')
  } catch (e: any) {
    toast.error(e?.message || '操作失败')
  } finally {
    marking.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <header class="page-header">
      <div>
        <h1>通知</h1>
        <p class="page-subtitle">站内通知</p>
      </div>
      <button
        v-if="items.some(n => !n.isRead)"
        class="ghost-button small"
        type="button"
        :disabled="marking"
        @click="markAllRead"
      >全部已读</button>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />
    <StateBlock v-else-if="!items.length" kind="empty" title="暂无通知" />

    <ul v-else class="card item-list">
      <li v-for="n in items" :key="n.id" class="notice-row" :class="{ unread: !n.isRead }">
        <div class="notice-head">
          <span class="notice-title">{{ n.title }}</span>
          <span class="notice-time">{{ formatTime(n.createdAt) }}</span>
        </div>
        <p class="notice-content">{{ n.content }}</p>
      </li>
    </ul>
  </div>
</template>
