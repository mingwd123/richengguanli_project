import { defineStore } from 'pinia'
import { ref } from 'vue'
import { useCommunityClient } from './communityClient'

export interface PlanItem { title: string; day: number; time: string; minutes: number; level: number }
export interface CommunityPost {
  id: number; title: string; content: string; category: string; author: string; createdAt: string
  mine: boolean; items: PlanItem[]; likes: number; liked: boolean; saved: boolean; comments: number; revision: number; hasImage: boolean; featured: boolean
  imageState?: 'pending' | 'approved' | 'rejected' | null
  imageNote?: string | null
}
export interface Discussion { id: number; author: string; content: string; createdAt: string; mine: boolean; replyTo: number | null; replyAuthor: string | null }
export interface Page<T> { items: T[]; more: boolean }
export const categories = ['学习备考', '工作效率', '生活日常', '运动健身', '习惯养成', '时间管理', '疲劳与休息', '经验交流', '求助问答', '其他']

export const useCommunityStore = defineStore('community', () => {
  const app = useCommunityClient()
  const enabled = ref(false)
  const loading = ref(false)
  const error = ref('')
  let sequence = 0

  async function refresh() {
    const current = ++sequence
    loading.value = true
    error.value = ''
    try {
      const result = app.loggedIn && await app.request<{enabled: boolean}>('/community/settings')
      if (current === sequence) enabled.value = !!result && result.enabled === true
    } catch (e) {
      if (current === sequence) {
        enabled.value = false
        error.value = e instanceof Error ? e.message : '无法获取社区状态'
      }
    } finally {
      if (current === sequence) loading.value = false
    }
  }

  async function posts<T>(path = '', method = 'GET', payload?: unknown) {
    try {
      return await app.request<T>('/community/posts' + path, { method, body: JSON.stringify(payload) })
    } catch (e) {
      if (e instanceof Error && 'code' in e && e.code === 503) void refresh()
      throw e
    }
  }
  return { enabled, loading, error, refresh, posts }
})
