import { createApp } from 'vue'
import { createPinia } from 'pinia'
import { fetch as tauriFetch } from '@tauri-apps/plugin-http'
import App from './App.vue'
import router from './router'
import { runningInTauri, writeAppLog } from './services/native'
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

  // 阶段 9：未捕获异常与未处理的 Promise 拒绝写入本地日志，崩溃后可回溯。
  window.addEventListener('error', (event) => {
    writeAppLog('error', `uncaught error: ${event.message} @ ${event.filename}:${event.lineno}:${event.colno}`)
  })
  window.addEventListener('unhandledrejection', (event) => {
    const reason = event.reason instanceof Error ? `${event.reason.name}: ${event.reason.message}` : String(event.reason)
    writeAppLog('error', `unhandled rejection: ${reason}`)
  })
}

createApp(App)
  .use(createPinia())
  .use(router)
  .mount('#app')
