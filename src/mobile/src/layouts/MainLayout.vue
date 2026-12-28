<script setup lang="ts">
import { computed, ref, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useUnreadStore } from '@/stores/unread'

import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const community = ref(false)
watch(() => auth.accessToken, async (token, _, onCleanup) => {
  let active = true
  onCleanup(() => { active = false })
  community.value = false
  if (!token) return
  const settings = await auth.authedRequest<{enabled:boolean}>('/community/settings').catch(() => null)
  if (active) community.value = !!settings?.enabled
}, { immediate: true })

const route = useRoute()
const unread = useUnreadStore()

onMounted(unread.refresh)
watch(() => route.fullPath, unread.refresh)

const tabs = computed(() => [
  {
    to: '/', label: '今天', exact: true,
    icon: 'M4 11.2 12 4l8 7.2M6 9.8V20h12V9.8',
  },
  {
    to: '/schedule', label: '日程',
    icon: 'M5 5h14v15H5zM5 9h14M9 3v4M15 3v4',
  },
  {
    to: '/tasks', label: '任务',
    icon: 'M5 5h14v14H5zM8.5 12.5l2.5 2.5 4.5-5',
  },
  community.value ? {
    to: '/community', label: '社区',
    icon: 'M3 5h14v10H9l-5 4v-4H3zM20 9h1v12l-4-3h-5M7 10h6',
  } : {
    to: '/notifications', label: '通知',
    icon: 'M6 9a6 6 0 0 1 12 0c0 5 2 6 2 6H4s2-1 2-6M10 19a2.2 2.2 0 0 0 4 0',
  },
  {
    to: '/mine', label: '我的',
    icon: 'M12 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7zM5 20c1-3.5 3.8-5 7-5s6 1.5 7 5',
  },
])
</script>

<template>
  <div class="shell">
    <main class="shell-content">
      <router-view v-slot="{ Component }">
        <transition name="page" mode="out-in">
          <component :is="Component" />
        </transition>
      </router-view>
    </main>
    <nav class="tabbar" aria-label="主导航">
      <router-link
        v-for="tab in tabs"
        :key="tab.to"
        class="tab-item"
        :to="tab.to"
        :class="{ active: tab.exact ? route.path === tab.to : route.path.startsWith(tab.to) }"
      >
        <span class="tab-icon-wrap">
          <svg class="tab-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path :d="tab.icon" />
          </svg>
          <span v-if="tab.to === '/notifications' && unread.count > 0" class="tab-badge">{{ unread.count > 99 ? '99+' : unread.count }}</span>
        </span>
        <span class="tab-label">{{ tab.label }}</span>
      </router-link>
    </nav>
  </div>
</template>
