import { defineStore } from 'pinia'
import { watch } from 'vue'
import { useAuthStore } from './auth'

export type CatReaction = 'pet' | 'write' | 'wave' | 'celebrate'
type Event = { kind: 'write' | 'wave'; time: number; target?: string }

// Actions happen on other routes. Consume only the latest success on returning home.
export const useCatStore = defineStore('mobile-cat', () => {
  let pending: Event | undefined
  const auth = useAuthStore()
  watch(() => auth.accessToken, token => {
    if (!token) pending = undefined
  }, { flush: 'sync' })

  function note(target?: string) {
    pending = { kind: target ? 'wave' : 'write', target, time: Date.now() }
  }
  function consume(rows: {done: boolean; to: string}[]): CatReaction | undefined {
    const event = pending
    pending = undefined
    if (!event || Date.now() - event.time > 120000) return
    if (event.kind === 'wave' && rows.some(r => r.to === event.target) && rows.every(r => r.done)) {
      return 'celebrate'
    }
    return event.kind
  }
  return { note, consume }
})
