<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import type { SubscribeToken } from '@web/types'

const auth = useAuthStore()
const toast = useToast()
const loading = ref(true)
const error = ref('')
const resetting = ref(false)
const info = ref<SubscribeToken | null>(null)

const fullUrl = computed(() => {
  const path = info.value?.path
  if (!path) return ''
  return /^https?:\/\//i.test(path) ? path : `${location.origin}${path}`
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    info.value = await auth.authedRequest<SubscribeToken>('/schedules/subscribe-token')
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

async function copyLink() {
  if (!fullUrl.value) return
  try {
    await navigator.clipboard.writeText(fullUrl.value)
    toast.success('订阅链接已复制')
  } catch {
    toast.error('复制失败，请长按链接手动复制')
  }
}

async function resetToken() {
  if (resetting.value) return
  if (!window.confirm('重置后旧订阅链接将立即失效，需要在日历应用中重新订阅。确定重置吗？')) return
  resetting.value = true
  try {
    info.value = await auth.authedRequest<SubscribeToken>('/schedules/subscribe-token', { method: 'POST' })
    toast.success('订阅令牌已重置')
  } catch (e: any) {
    toast.error(e?.message || '重置失败')
  } finally {
    resetting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>日历订阅</h1>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />

    <template v-else>
      <section class="card">
        <h2>iCal 订阅链接</h2>
        <p class="card-detail">把链接添加到系统日历或其他支持 iCal 的应用，即可自动同步你的日程（含重复日程 RRULE/EXDATE）。</p>
        <div class="subscribe-row">
          <input class="subscribe-input" type="text" :value="fullUrl" readonly aria-label="订阅链接" />
        </div>
        <div class="subscribe-actions">
          <button class="primary-button" type="button" :disabled="!fullUrl" @click="copyLink">复制链接</button>
          <button class="ghost-button" type="button" :disabled="resetting" @click="resetToken">重置令牌</button>
        </div>
      </section>

      <section class="card">
        <h2>如何订阅</h2>
        <ul class="help-list">
          <li>Android：在日历应用中选择「添加订阅日历 / 通过 URL 添加」，粘贴链接。</li>
          <li>iOS：设置 → 日历 → 账户 → 添加账户 → 其他 → 添加已订阅的日历。</li>
          <li>链接包含私密令牌，请勿分享给他人；泄露后请点击「重置令牌」。</li>
        </ul>
      </section>
    </template>
  </div>
</template>
