import { computed, readonly, ref, watch } from 'vue'
import { onHide, onShow } from '@dcloudio/uni-app'
import { api, apiConfig, type ApiError } from './api'
import { orgApi, orgError, type Organization } from './organizations'
import { useAppStore } from '../stores/app'
import { reloadH5Route } from '../utils/ui'

export const entryPath = '/pages/entry/index'
export const loginPath = '/pages/auth/login'
export const directoryPath = '/pages/organization/index'
const active = ref<Organization>()
const scopeStatus = ref<'checking' | 'ready' | 'failed'>('checking')
const scopeError = ref('')
let inFlight: { session: number; promise: Promise<Organization | undefined> } | undefined
let settledSession = -1
let identity: { session: number; key: Promise<string> } | undefined

export const currentOrganization = readonly(active)
export const workspacePath = (id: string, tab = 'profile') => '/pages/organization/workspace?id=' + encodeURIComponent(id) + '&tab=' + tab
export const competitionHomePath = '/pages/competition/index'
export const isJoined = (org: Organization) => org.legacy ? org.legacy_member : Boolean(org.role)

export function entryReplace(path: string) {
  // Clear the previous workspace stack when entering or leaving an organization.
  // #ifdef H5
  reloadH5Route(path)
  // #endif
  // #ifndef H5
  uni.reLaunch({ url: path })
  // #endif
}

function select(org?: Organization) {
  if (active.value?.id !== org?.id) {
    apiConfig.organizationRevision++
    // Native reLaunch recreates pages, not Pinia. Clear content from the organization
    // just left so a lazy tab cannot display the previous organization's cached list.
    if (active.value) useAppStore().clearOrganizationState()
  }
  active.value = org
}

function preferenceKey() {
  const session = apiConfig.sessionRevision
  if (identity?.session === session) return identity.key
  const key = api.get<{ id: string }>('/users/me').then(user => 'lastOrganizationId:' + user.id)
    .catch(error => { if (identity?.key === key) identity = undefined; throw error })
  identity = { session, key }
  return key
}

export async function enterOrganization(org: Organization) {
  if (!isJoined(org)) return
  if (!await rememberOrganization(org)) return
  entryReplace(competitionHomePath)
}

export async function rememberOrganization(org: Organization) {
  const session = apiConfig.sessionRevision
  let key: string | undefined
  try { key = await preferenceKey() } catch { /* A preference failure must not block verified membership. */ }
  if (session !== apiConfig.sessionRevision || !apiConfig.accessToken) return false
  if (key) uni.setStorageSync(key, org.id)
  select(org)
  return true
}

export async function resolveOrganization(force = false) {
  const session = apiConfig.sessionRevision
  if (!apiConfig.accessToken) { select(); return undefined }
  if (inFlight?.session === session) return inFlight.promise
  if (!force && settledSession === session && scopeStatus.value === 'ready') return active.value
  scopeStatus.value = 'checking'
  scopeError.value = ''
  const promise = (async () => {
    try {
      const [organizations, key] = await Promise.all([orgApi.mine(), preferenceKey().catch(() => undefined)])
      const joined = organizations.filter(isJoined)
      if (session !== apiConfig.sessionRevision) return undefined
      const preferred = key ? uni.getStorageSync(key) : undefined
      const found = joined.find(o => o.id === preferred) ?? (joined.length === 1 ? joined[0] : undefined)
      select(found)
      if (found && key) uni.setStorageSync(key, found.id)
      settledSession = session
      scopeStatus.value = 'ready'
      return found
    } catch (e) {
      if (session === apiConfig.sessionRevision) {
        select()
        scopeError.value = orgError(e)
        scopeStatus.value = 'failed'
      }
      throw e
    }
  })().finally(() => { if (inFlight?.promise === promise) inFlight = undefined })
  inFlight = { session, promise }
  return promise
}

export function installOrganizationEntry() {
  apiConfig.resolveMemberAccessPath = async () => {
    const scope = await resolveOrganization()
    return scope && !scope.legacy ? '/competitions/access' : '/membership/me/access'
  }
  apiConfig.resolveOrganization = async (path) => {
    const org = await resolveOrganization()
    const migrated = /^\/(?:admin\/)?(?:competitions|competition-entries|matches|ratings|notifications|announcements|play-posts|meetups|market-posts|marketplace|forum)(?:\/|$)/.test(path)
      || /^\/public\/(?:avatars|market-images|member-verifications)\//.test(path)
      || ['/users/me/activity/competitions','/users/me/activity/upcoming-matches','/users/me/activity/play',
        '/users/me/activity/posts','/files/images','/membership/me/qr'].includes(path)
    if (!org || (!org.legacy && !migrated)) throw Object.assign(new Error('此功能尚未在当前组织开放'), { code: 'ORGANIZATION_ACCESS_REQUIRED', statusCode: 403 })
    return org.id
  }
}

export function useEntry() {
  const store = useAppStore()
  async function start() {
    store.initApi()
    if (!store.signedIn) { entryReplace(loginPath); return }
    try {
      const org = await resolveOrganization(true)
      entryReplace(!store.signedIn ? loginPath : org ? competitionHomePath : directoryPath)
    } catch(e) {
      if ((e as ApiError).statusCode === 401 || !store.signedIn) entryReplace(loginPath)
    }
  }
  onShow(() => { void start() })
  return { entryError: scopeError, retryEntry: start }
}

export function useLegacyBoundary(allowOrganization = false) {
  const store = useAppStore()
  const confirmed = ref(false)
  const visible = ref(false)
  const error = ref('')
  let ticket = 0
  async function check() {
    const step = ++ticket
    store.initApi()
    confirmed.value = false
    error.value = ''
    if (!store.signedIn) { entryReplace(loginPath); return }
    try {
      const org = await resolveOrganization(true)
      if (step !== ticket) return
      if (!org || (!allowOrganization && !org.legacy)) entryReplace(org ? '/pages/profile/index' : directoryPath)
      else confirmed.value = true
    } catch(e) {
      if (step !== ticket) return
      if ((e as ApiError).statusCode === 401 || !store.signedIn) entryReplace(loginPath)
      else error.value = orgError(e)
    }
  }
  // Register before the page's own onShow callbacks; those requests share this check.
  onShow(() => { visible.value = true; void check() })
  onHide(() => { visible.value = false; ticket++; confirmed.value = false })
  watch(() => store.signedIn, signed => { if (visible.value && !signed) entryReplace(loginPath) })
  const legacyReady = computed(() => confirmed.value && store.signedIn && Boolean(active.value && (allowOrganization || active.value.legacy)))
  return { legacyReady, legacyError: error, retryLegacy: check }
}

export function useCompetitionBoundary() { return useLegacyBoundary(true) }
export function useOrganizationBoundary() { return useLegacyBoundary(true) }
