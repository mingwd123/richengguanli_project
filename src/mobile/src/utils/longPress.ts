import { onBeforeUnmount, ref } from 'vue'

const LONG_PRESS_MS = 500

/** 长按手势：移动端替代桌面右键菜单；移动/滚动超过阈值即取消。 */
export function useLongPress(handler: () => void) {
  const pressing = ref(false)
  let timer: ReturnType<typeof setTimeout> | null = null
  let startX = 0
  let startY = 0

  function cancel() {
    if (timer) clearTimeout(timer)
    timer = null
    pressing.value = false
  }

  function onTouchStart(event: TouchEvent) {
    const touch = event.touches[0]
    startX = touch.clientX
    startY = touch.clientY
    pressing.value = true
    timer = setTimeout(() => {
      timer = null
      pressing.value = false
      handler()
    }, LONG_PRESS_MS)
  }

  function onTouchMove(event: TouchEvent) {
    if (!timer) return
    const touch = event.touches[0]
    if (Math.abs(touch.clientX - startX) > 10 || Math.abs(touch.clientY - startY) > 10) cancel()
  }

  onBeforeUnmount(cancel)
  return { pressing, onTouchStart, onTouchMove, onTouchEnd: cancel, onTouchCancel: cancel }
}
