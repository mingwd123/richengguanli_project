import { defineStore } from 'pinia'
import { ref } from 'vue'
import { useAuthStore } from '@/stores/auth'

/** 通知未读角标：全局共享，供底部导航、推送回调和生命周期刷新使用。 */
export const useUnreadStore = defineStore('mobile-unread', () => {
  const count = ref(0)

  async function refresh() {
    const auth = useAuthStore()
    if (!auth.accessToken) { count.value = 0; return }
    try {
      const data = await auth.authedRequest<{ count: number }>('/notifications/unread-count')
      count.value = data.count
    } catch {
      // 角标刷新失败不阻塞页面
    }
  }

  function clear() {
    count.value = 0
  }

  return { count, refresh, clear }
})
