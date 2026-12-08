import { ref } from 'vue'
import { onHide, onShow, onUnload } from '@dcloudio/uni-app'

// Use one clock per page, not a timer for every event card.
export function usePageClock() {
  const now = ref(Date.now())
  let timer: ReturnType<typeof setInterval> | undefined
  function stop() {
    if (timer !== undefined) clearInterval(timer)
    timer = undefined
  }
  onShow(() => {
    stop()
    now.value = Date.now()
    timer = setInterval(() => { now.value = Date.now() }, 1000)
  })
  onHide(stop)
  onUnload(stop)
  return now
}
