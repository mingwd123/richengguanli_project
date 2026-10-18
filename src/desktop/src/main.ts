import { createApp } from 'vue'
import { createPinia } from 'pinia'
import { fetch as tauriFetch } from '@tauri-apps/plugin-http'
import App from './App.vue'
import router from './router'
import { runningInTauri } from './services/native'
import { initializeOffline } from './services/offline'
import '@web/style.css'
import './desktop.css'

if (runningInTauri) {
  const nativeFetch = tauriFetch as typeof fetch
  const browserFetch = window.fetch.bind(window)
  window.__DAYLIANE_HTTP_FETCH__ = async (input, init) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url
    if (url.startsWith('http://127.0.0.1:8080') || url.startsWith('http://localhost:8080')) {
      try {
        return await browserFetch(input, init)
      } catch {
        return nativeFetch(input, init)
      }
    }
    return nativeFetch(input, init)
  }
  // 离线草稿/快照只在主窗口启用；悬浮小窗不注册，避免多 webview 写同一缓存文件。
  if (!window.location.hash.startsWith('#/mini-todos')) void initializeOffline()
}

createApp(App)
  .use(createPinia())
  .use(router)
  .mount('#app')
