import { onUnmounted, ref, watch } from 'vue'
import { api } from './api'

export const mobilePattern = /^(?:\+86)?1[3-9][0-9]{9}$/
export const emailPattern = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
export const contactsPath = '/pages/auth/contacts'
export type MaskedContacts = { phone: string | null; email: string | null; phoneVerified: boolean }

export function useContactCode(address: () => string, path: () => string, valid: () => boolean) {
  const code = ref('')
  const challengeId = ref('')
  const sending = ref(false)
  const seconds = ref(0)
  const codeError = ref('')
  let interval: ReturnType<typeof setInterval> | undefined
  let revision = 0
  watch([address, path], () => {
    revision++; challengeId.value = ''; code.value = ''; codeError.value = ''
  })
  onUnmounted(() => { revision++; if (interval) clearInterval(interval) })
  async function sendCode() {
    if (sending.value || seconds.value) return
    codeError.value = ''
    if (!valid()) { codeError.value = '请检查手机号或邮箱。'; return }
    sending.value = true
    const version = revision
    try {
      const result = await api.post<{ challengeId: string }>(path(), { address: address().trim() })
      if (version !== revision) return
      challengeId.value = result.challengeId
      code.value = ''
      const until = Date.now() + 60000
      seconds.value = 60
      interval = setInterval(() => {
        seconds.value = Math.max(0, Math.ceil((until - Date.now()) / 1000))
        if (!seconds.value && interval) { clearInterval(interval); interval = undefined }
      }, 1000)
    } catch (failure) {
      if (version === revision) codeError.value = (failure as Error).message || '暂时无法发送验证码。'
    } finally { sending.value = false }
  }
  return { code, challengeId, sending, seconds, codeError, sendCode }
}
