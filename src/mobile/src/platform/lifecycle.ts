import { App } from '@capacitor/app'
import { Capacitor } from '@capacitor/core'
import { Network } from '@capacitor/network'

/** 前后台切换与网络恢复：回前台 / 网络恢复时触发数据刷新回调。 */
export async function initializeLifecycle(options: { onResume: () => void; onOnline: () => void }) {
  if (!Capacitor.isNativePlatform()) return
  await App.addListener('appStateChange', ({ isActive }) => {
    if (isActive) options.onResume()
  })
  await Network.addListener('networkStatusChange', status => {
    if (status.connected) options.onOnline()
  })
}
