import { Capacitor } from '@capacitor/core'
import { Preferences } from '@capacitor/preferences'

const REFRESH_TOKEN_KEY = 'dayline_refresh_token'
const isNative = Capacitor.isNativePlatform()

/**
 * Token 安全存储抽象（计划 §8.1）：
 * - Access Token 只放内存（Pinia store），不落盘；
 * - Refresh Token 原生端放 Capacitor Preferences（iOS Keychain / Android Keystore 加密的 SharedPreferences），
 *   浏览器开发环境回退 localStorage；
 * - 页面和业务组件只允许通过本模块读写 Token，不直接操作原生存储或 localStorage。
 */
export const tokenStorage = {
  async getRefreshToken(): Promise<string> {
    if (isNative) return (await Preferences.get({ key: REFRESH_TOKEN_KEY })).value || ''
    return localStorage.getItem(REFRESH_TOKEN_KEY) || ''
  },

  async setRefreshToken(refreshToken: string): Promise<void> {
    if (isNative) await Preferences.set({ key: REFRESH_TOKEN_KEY, value: refreshToken })
    else localStorage.setItem(REFRESH_TOKEN_KEY, refreshToken)
  },

  async clear(): Promise<void> {
    if (isNative) await Preferences.remove({ key: REFRESH_TOKEN_KEY })
    else localStorage.removeItem(REFRESH_TOKEN_KEY)
  },
}
