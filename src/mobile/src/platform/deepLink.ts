import { App } from '@capacitor/app'
import { Capacitor } from '@capacitor/core'

/** 解析 dayline:// 深链，例如 dayline://tickets/12 → /tickets/12。 */
export function parseDeepLink(url: string): string {
  if (!url.startsWith('dayline://')) return ''
  const rest = url.slice('dayline://'.length).replace(/^\/+/, '')
  if (!rest) return ''
  const path = `/${rest}`
  // 仅允许站内绝对路径，拒绝任何外跳形式
  return path.startsWith('//') ? '' : path
}

/** 监听深链：冷启动 getLaunchUrl + 运行中 appUrlOpen。 */
export async function initializeDeepLinks(navigate: (route: string) => void) {
  if (!Capacitor.isNativePlatform()) return
  await App.addListener('appUrlOpen', ({ url }) => {
    const route = parseDeepLink(url)
    if (route) navigate(route)
  })
  const launch = await App.getLaunchUrl().catch(() => null)
  if (launch?.url) {
    const route = parseDeepLink(launch.url)
    if (route) navigate(route)
  }
}
