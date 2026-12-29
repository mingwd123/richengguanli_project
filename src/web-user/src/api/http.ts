const API_BASE = import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:8080/api/v1'

declare global {
  interface Window {
    __DAYLIANE_HTTP_FETCH__?: typeof fetch
  }
}

export type OfflineMutationRequest = { method: string; path: string; body?: string }
type OfflineMutationHandler = (mutation: OfflineMutationRequest) => boolean
type ReachabilityListener = (reachable: boolean) => void

// 桌面端离线支持（阶段 7）注入的钩子；web 端不注册，行为与之前完全一致。
let offlineMutationHandler: OfflineMutationHandler | null = null
let reachabilityListener: ReachabilityListener | null = null

export function setOfflineMutationHandler(handler: OfflineMutationHandler | null) {
  offlineMutationHandler = handler
}

export function setReachabilityListener(listener: ReachabilityListener | null) {
  reachabilityListener = listener
}

export async function apiRequest<T = any>(path: string, options: RequestInit = {}, token = ''): Promise<T> {
  const headers: Record<string, string> = { 'Content-Type': 'application/json', ...(options.headers as Record<string, string> || {}) }
  const multipart = options.body instanceof FormData
  if (multipart) delete headers['Content-Type']
  if (token) headers.Authorization = `Bearer ${token}`
  const transport = window.__DAYLIANE_HTTP_FETCH__ || window.fetch.bind(window)
  let response: Response
  try {
    response = await transport(`${API_BASE}${path}`, { ...options, headers })
  } catch {
    reachabilityListener?.(false)
    const method = (options.method || 'GET').toUpperCase()
    if (multipart) throw new Error('附件需要联网保存，请检查网络后重试')
    if (method !== 'GET' && !path.startsWith('/execution/')) {
      const queued = offlineMutationHandler?.({
        method,
        path,
        body: typeof options.body === 'string' ? options.body : undefined,
      })
      if (queued) {
        const error: any = new Error('当前离线，修改已保存到草稿队列，联网后自动同步')
        error.code = 'OFFLINE_QUEUED'
        throw error
      }
    }
    const error: any = new Error('无法连接到后端，请先启动后端服务（127.0.0.1:8080）')
    error.code = 'NETWORK_UNAVAILABLE'
    throw error
  }
  reachabilityListener?.(true)
  if (response.ok && response.headers?.get('content-type')?.startsWith('application/octet-stream')) {
    return await response.blob() as T
  }
  const body = await response.json().catch(() => ({ code: response.status, message: '请求失败' }))
  if (body.code !== 0) {
    const error: any = new Error(body.message || '请求失败')
    error.code = body.code
    error.data = body.data
    throw error
  }
  return body.data as T
}

/** multipart 上传：不能手工设置 Content-Type，否则浏览器无法生成 boundary。 */
export async function apiUpload<T = any>(path: string, form: FormData, token = ''): Promise<T> {
  const headers: Record<string, string> = {}
  if (token) headers.Authorization = `Bearer ${token}`
  const transport = window.__DAYLIANE_HTTP_FETCH__ || window.fetch.bind(window)
  let response: Response
  try {
    response = await transport(`${API_BASE}${path}`, { method: 'POST', body: form, headers })
  } catch {
    const error: any = new Error('无法连接到后端，请先启动后端服务（127.0.0.1:8080）')
    error.code = 'NETWORK_UNAVAILABLE'
    throw error
  }
  const body = await response.json().catch(() => ({ code: response.status, message: '上传失败' }))
  if (body.code !== 0) {
    const error: any = new Error(body.message || '上传失败')
    error.code = body.code
    throw error
  }
  return body.data as T
}

export async function apiDownload(path: string, token = ''): Promise<Blob> {
  const headers: Record<string, string> = {}
  if (token) headers.Authorization = `Bearer ${token}`
  const transport = window.__DAYLIANE_HTTP_FETCH__ || window.fetch.bind(window)
  let response: Response
  try {
    response = await transport(`${API_BASE}${path}`, { headers })
  } catch {
    throw new Error('无法连接到后端，请先启动后端服务（127.0.0.1:8080）')
  }
  if (!response.ok) {
    const body = await response.json().catch(() => ({ message: '下载失败' }))
    throw new Error(body.message || '下载失败')
  }
  return response.blob()
}
