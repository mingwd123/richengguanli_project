import { ref } from 'vue'

export type ToastKind = 'info' | 'success' | 'error'
export interface ToastItem {
  id: number
  message: string
  kind: ToastKind
}

const toasts = ref<ToastItem[]>([])
let seq = 0

export function useToast() {
  function dismiss(id: number) {
    toasts.value = toasts.value.filter(t => t.id !== id)
  }

  function show(message: string, kind: ToastKind = 'info', duration = 2400) {
    if (!message) return
    const id = ++seq
    toasts.value.push({ id, message, kind })
    setTimeout(() => dismiss(id), duration)
  }

  return {
    toasts,
    show,
    dismiss,
    success: (message: string) => show(message, 'success'),
    error: (message: string) => show(message, 'error', 3600),
  }
}
