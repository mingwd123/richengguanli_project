import { createApp } from 'vue'
import { createPinia } from 'pinia'
import App from './App.vue'
import router from './router'
import './styles.css'
import { useAuthStore } from '@/stores/auth'
import { useUnreadStore } from '@/stores/unread'
import { useThemeStore } from '@/stores/theme'
import { initializeDeepLinks } from '@/platform/deepLink'
import { initializeLifecycle } from '@/platform/lifecycle'
import { push } from '@/platform/push'

const app = createApp(App).use(createPinia()).use(router)
app.mount('#app')

const auth = useAuthStore()
const unread = useUnreadStore()
useThemeStore().initialize()

/** 深链/通知点击统一导航：未登录时带 redirect 回跳。 */
function navigateTo(route: string) {
  if (!auth.accessToken) {
    router.push({ path: '/login', query: { redirect: route } })
    return
  }
  router.push(route)
}

// 深链（冷启动 + 运行中）
initializeDeepLinks(navigateTo)

// 前后台切换与网络恢复：刷新未读角标并尝试恢复会话
initializeLifecycle({
  onResume: () => { unread.refresh() },
  onOnline: () => { unread.refresh() },
})

// 推送：权限请求、设备登记、通知点击跳转、收到推送刷新角标
push.initialize({
  onNavigate: navigateTo,
  onReceived: () => { unread.refresh() },
  // 设备登记：POST 注册/刷新，DELETE 注销；服务端按 token 唯一归属到当前账号
  registerDevice: (token, platform) => auth.authedRequest('/push/devices', {
    method: 'POST',
    body: JSON.stringify({ platform, token }),
  }),
  unregisterDevice: token => auth.authedRequest('/push/devices', {
    method: 'DELETE',
    body: JSON.stringify({ token }),
  }),
})
