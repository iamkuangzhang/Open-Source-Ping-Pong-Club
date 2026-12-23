<script setup lang="ts">
import { ref } from 'vue'
import { onHide, onLoad, onShow } from '@dcloudio/uni-app'
import EntryCheck from '../../components/EntryCheck.vue'
import { orgApi, orgError } from '../../services/organizations'
import { isJoined, directoryPath, entryReplace, loginPath, rememberOrganization } from '../../services/organizationEntry'
import { useAppStore } from '../../stores/app'

// Compatibility for links from the earlier organization workspace.
const store = useAppStore()
const id = ref('')
const error = ref('')
const tabs = ['competition','play','community','profile'] as const
let destination: typeof tabs[number] = 'competition'
let ticket = 0
onLoad(query => {
  id.value = typeof query?.id === 'string' ? query.id : ''
  destination = tabs.find(tab => query?.tab === tab) || 'competition'
})
onShow(() => { void load() })
onHide(() => { ticket++ })

async function load() {
  const step = ++ticket
  store.initApi()
  error.value = ''
  if (!store.signedIn) { entryReplace(loginPath); return }
  if (!id.value) { entryReplace(directoryPath); return }
  try {
    const org = await orgApi.detail(id.value)
    if (step !== ticket) return
    if (!isJoined(org)) { entryReplace(directoryPath); return }
    if (await rememberOrganization(org) && step === ticket) entryReplace('/pages/' + destination + '/index')
  } catch (failure) {
    if (step !== ticket) return
    if (!store.signedIn) entryReplace(loginPath)
    else error.value = orgError(failure)
  }
}
</script>

<template><EntryCheck :error="error" @retry="load" /></template>
