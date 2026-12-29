import { hasInjectionContext, inject, type InjectionKey } from 'vue'
import { useAppStore } from './app'

export interface CommunityClient {
  readonly loggedIn: boolean
  readonly token: string
  readonly profile: { id: number } | null
  readonly schedulesPath?: string
  request<T>(path: string, options?: RequestInit): Promise<T>
  // Mobile loads the profile on entry and fetches schedules when the schedule page opens.
  loadProfile?(): Promise<void>
  loadAll?(): Promise<void>
  loadUnreadCount?(silent?:boolean): Promise<unknown>
  notify(message: string): void
}

export const communityClientKey: InjectionKey<CommunityClient> = Symbol('communityClient')

export function useCommunityClient(): CommunityClient {
  const client = hasInjectionContext() ? inject(communityClientKey, null) : null
  return client ?? useAppStore()
}
