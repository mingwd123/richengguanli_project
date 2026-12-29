import { useExecutionRetry } from '@web/utils/execution'
import { defineStore } from 'pinia'
import { ref } from 'vue'
import { connectCat } from '@web/utils/companion'
import { apiRequest } from '@web/api/http'
import {
  fetchRegistrationStatus,
  loginAccount,
  registerAccount,
  resetAccountPassword,
  sendEmailVerificationCode,
  type AuthTokens,
  type RegisterPayload,
} from '@web/api/auth'
import type { EmailCodeRequest, LoginForm, ResetPasswordForm } from '@web/types'
import { tokenStorage } from '@/platform/tokenStorage'
import { push } from '@/platform/push'

/** 同时只允许一个刷新流程运行，避免并发请求触发刷新风暴（计划 §8.1）。 */
let refreshInFlight: Promise<boolean> | null = null

export const useAuthStore = defineStore('mobile-auth', () => {
  /** Access Token 仅内存持有，App 重启后通过 Refresh Token 恢复。 */
  const accessToken = ref('')
  /** 启动会话恢复是否已完成（路由守卫等待该标志）。 */
  const ready = ref(false)
  const executionOwner = ref(0)
  useExecutionRetry(()=>executionOwner.value,authedRequest)

  async function applyTokens(tokens: AuthTokens) {
    accessToken.value = tokens.accessToken
    await tokenStorage.setRefreshToken(tokens.refreshToken)
  }

  async function login(payload: LoginForm) {
    executionOwner.value=0
    await applyTokens(await loginAccount(payload))
    await push.syncDeviceRegistration()
  }

  async function register(payload: RegisterPayload) {
    executionOwner.value=0
    await applyTokens(await registerAccount(payload))
    await push.syncDeviceRegistration()
  }

  function sendEmailCode(payload: EmailCodeRequest) {
    return sendEmailVerificationCode(payload)
  }

  function resetPassword(payload: Omit<ResetPasswordForm, 'confirmPassword'>) {
    return resetAccountPassword(payload)
  }

  async function refresh(): Promise<boolean> {
    if (refreshInFlight) return refreshInFlight
    refreshInFlight = (async () => {
      const stored = await tokenStorage.getRefreshToken()
      if (!stored) return false
      try {
        const tokens = await apiRequest<AuthTokens>('/auth/refresh-token', {
          method: 'POST',
          body: JSON.stringify({ refreshToken: stored }),
        })
        await applyTokens(tokens)
        return true
      } catch {
        await tokenStorage.clear()
        executionOwner.value=0
        accessToken.value = ''
        void connectCat(0,authedRequest)
        return false
      } finally {
        refreshInFlight = null
      }
    })()
    return refreshInFlight
  }

  /** App 启动时恢复会话；返回是否仍处于已登录状态。 */
  async function restore(): Promise<boolean> {
    const ok = await refresh()
    ready.value = true
    return ok
  }

  async function logout() {
    // 先注销推送设备，避免退出后继续收到本账号推送
    await push.unregisterDevice()
    executionOwner.value=0
    accessToken.value = ''
    void connectCat(0,authedRequest)
    await tokenStorage.clear()
  }

  /**
   * 需要鉴权的业务请求封装：401 时先单飞刷新再重试一次；
   * 刷新失败则清理会话，由路由守卫带回登录页。
   * 登录/注册等认证接口不经过本封装（凭据错误同样返回 401，不能触发刷新）。
   */
  async function authedRequest<T>(path: string, options: RequestInit = {}): Promise<T> {
    async function send(){
      const token=accessToken.value
      const result=await apiRequest<T>(path, options, token)
      if(path==='/user/profile' && token && token===accessToken.value)
        executionOwner.value=Number((result as {id:number}).id)
      return result
    }
    try {
      return await send()
    } catch (error: any) {
      if (error?.code !== 401) throw error
      if (!(await refresh())) throw error
      return send()
    }
  }

  return {
    accessToken,
    executionOwner,
    ready,
    login,
    register,
    sendEmailCode,
    fetchRegistrationStatus,
    resetPassword,
    refresh,
    restore,
    logout,
    authedRequest,
  }
})
