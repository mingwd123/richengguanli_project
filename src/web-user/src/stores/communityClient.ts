import { hasInjectionContext, inject, type InjectionKey } from 'vue'
import { useAppStore } from './app'

export interface CommunityClient {
  readonly loggedIn: boolean
  readonly token: string
  readonly profile: { id: number } | null
  readonly schedulesPath?: string
  request<T>(path: string, options?: RequestInit): Promise<T>
  loadAll(): Promise<void>
  notify(message: string): void
}

export const communityClientKey: InjectionKey<CommunityClient> = Symbol('communityClient')

export function useCommunityClient(): CommunityClient {
  const client = hasInjectionContext() ? inject(communityClientKey, null) : null
  return client ?? useAppStore()
}
