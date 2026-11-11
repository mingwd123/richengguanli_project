import { Capacitor } from '@capacitor/core'
import { PushNotifications, type PushNotificationSchema, type Token } from '@capacitor/push-notifications'
import { Preferences } from '@capacitor/preferences'

const PUSH_TOKEN_KEY = 'dayline_push_token'
const isNative = Capacitor.isNativePlatform()

export type PushPermissionState = 'granted' | 'denied' | 'prompt' | 'unavailable'
export type PushDevicePlatform = 'android' | 'ios'

const platform: PushDevicePlatform = Capacitor.getPlatform() === 'ios' ? 'ios' : 'android'

let initialized = false
let deviceToken = ''
let onNavigate: (route: string) => void = () => {}
let onReceived: () => void = () => {}
// 由 main.ts 注入，避免 platform 层直接依赖 Pinia 激活时序
let registerDeviceFn: (token: string, platform: PushDevicePlatform) => Promise<void> = async () => {}
let unregisterDeviceFn: (token: string) => Promise<void> = async () => {}

async function savedToken(): Promise<string> {
  if (isNative) return (await Preferences.get({ key: PUSH_TOKEN_KEY })).value || ''
  return localStorage.getItem(PUSH_TOKEN_KEY) || ''
}

async function saveToken(token: string) {
  if (isNative) await Preferences.set({ key: PUSH_TOKEN_KEY, value: token })
  else localStorage.setItem(PUSH_TOKEN_KEY, token)
}

function routeFromNotification(notification: PushNotificationSchema): string {
  const target = notification.data?.targetRoute
  return typeof target === 'string' && target.startsWith('/') ? target : '/notifications'
}

export async function pushPermissionState(): Promise<PushPermissionState> {
  if (!isNative) return 'unavailable'
  const result = await PushNotifications.checkPermissions()
  return result.receive as PushPermissionState
}

export const push = {
  /**
   * 初始化推送：请求权限、注册 APNs/FCM、监听 Token 与通知点击。
   * Token 拿到后调用 main.ts 注入的登记函数（POST /api/v1/push/devices），
   * 失败时静默忽略，不阻塞登录链路。
   */
  async initialize(options: {
    onNavigate: (route: string) => void
    onReceived: () => void
    registerDevice: (token: string, platform: PushDevicePlatform) => Promise<void>
    unregisterDevice: (token: string) => Promise<void>
  }) {
    if (!isNative || initialized) return
    initialized = true
    onNavigate = options.onNavigate
    onReceived = options.onReceived
    registerDeviceFn = options.registerDevice
    unregisterDeviceFn = options.unregisterDevice

    let permission = await PushNotifications.checkPermissions()
    if (permission.receive === 'prompt') {
      permission = await PushNotifications.requestPermissions()
    }
    if (permission.receive !== 'granted') return

    await PushNotifications.addListener('registration', async (token: Token) => {
      deviceToken = token.value
      await saveToken(token.value)
      // 推送 Token 更新：重新向服务端登记
      await registerDeviceFn(token.value, platform).catch(() => {})
    })
    await PushNotifications.addListener('registrationError', () => {})
    await PushNotifications.addListener('pushNotificationReceived', () => onReceived())
    await PushNotifications.addListener('pushNotificationActionPerformed', action => {
      onNavigate(routeFromNotification(action.notification))
    })
    await PushNotifications.register()

    // 已持有 Token（升级/重装后 listeners 不一定立刻回调）时补登记一次
    deviceToken = deviceToken || await savedToken()
    if (deviceToken) await registerDeviceFn(deviceToken, platform).catch(() => {})
  },

  /** 登录成功后补登记（例如首次启动时未登录）。 */
  async syncDeviceRegistration() {
    if (!isNative) return
    deviceToken = deviceToken || await savedToken()
    if (deviceToken) await registerDeviceFn(deviceToken, platform).catch(() => {})
  },

  /** 退出登录前调用：注销服务端设备记录并清理本地 Token。 */
  async unregisterDevice() {
    const token = deviceToken || await savedToken()
    if (token) await unregisterDeviceFn(token).catch(() => {})
    deviceToken = ''
    await saveToken('')
  },
}
