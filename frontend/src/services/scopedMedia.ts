import { ref, watch } from 'vue'
import { scopedMedia } from './api'

export function useScopedMedia(source: () => string | undefined) {
  const url = ref('')
  watch(source, (path, _previous, invalidate) => {
    url.value = ''
    let current = true
    invalidate(() => { current = false })
    if (path) void scopedMedia(path).then(result => { if (current) url.value = result }).catch(() => undefined)
  }, { immediate: true })
  return url
}
