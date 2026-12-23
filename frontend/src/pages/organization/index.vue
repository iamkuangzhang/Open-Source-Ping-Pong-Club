<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import AppSegmentOption from '../../components/AppSegmentOption.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { useAppStore } from '../../stores/app'
import { activateOnKey, go } from '../../utils/ui'
import { currentOrganization, directoryPath, enterOrganization, entryPath, entryReplace, isJoined, loginPath } from '../../services/organizationEntry'
import { orgApi, orgError, organizationKinds, organizationStatus, type Organization } from '../../services/organizations'
import { contactsPath } from '../../services/contactCodes'
const store = useAppStore()
const tab = ref<'mine' | 'find'>('find')
const keyword = ref('')
const searched = ref('')
const submittedSearch = ref(false)
const items = ref<Organization[]>([])
const affiliations = ref<Organization[]>([])
const hasOrg = computed(() => affiliations.value.some(isJoined))
const joinMode = ref(false)
const showWelcome = computed(() => ready.value && !membershipError.value && !hasOrg.value && !joinMode.value)
const isCurrent = (org: Organization) => isJoined(org) && org.id === currentOrganization.value?.id
const visibleItems = computed(() => tab.value === 'find' ? items.value : [
  ...items.value.filter(isCurrent),
  ...items.value.filter(o => isJoined(o) && !isCurrent(o)),
  ...items.value.filter(o => !isJoined(o)),
])
const showsResults = computed(() => (hasOrg.value && !joinMode.value) || submittedSearch.value)
const ready = ref(false)
const membershipError = ref('')
const busy = ref(false)
const refreshingMemberships = ref(false)
const error = ref('')
const more = ref(false)
let page = 1
let sequence = 0
async function load(next = 1) {
  const version = ++sequence
  busy.value = true
  error.value = ''
  if (next === 1) { items.value = []; more.value = false }
  try {
    const result = tab.value === 'mine' ? { items: await orgApi.mine(), hasMore: false }
      : await orgApi.search(searched.value, next)
    if (version !== sequence) return
    items.value = next === 1 ? result.items : [...items.value, ...result.items]
    more.value = result.hasMore
    page = next
  } catch (e) { if (version === sequence) error.value = orgError(e) }
  finally { if (version === sequence) busy.value = false }
}
async function loadMemberships() {
  store.initApi()
  if (!store.signedIn) { entryReplace(loginPath); return }
  if (refreshingMemberships.value) return
  refreshingMemberships.value = true
  membershipError.value = ''
  try {
    const previouslyJoined = hasOrg.value
    affiliations.value = await orgApi.mine()
    if (joinMode.value || !hasOrg.value) tab.value = 'find'
    else if (!ready.value || !previouslyJoined) tab.value = 'mine'
  } catch (e) {
    if (!store.signedIn) entryReplace(loginPath)
    else membershipError.value = orgError(e)
    return
  } finally { ready.value = true; refreshingMemberships.value = false }
  if (tab.value === 'mine') {
    ++sequence
    items.value = affiliations.value; more.value = false; busy.value = false; error.value = ''
  } else if (showsResults.value) void load()
}
onLoad(query => { joinMode.value = query?.mode === 'join' })
onShow(() => { void loadMemberships() })
function changeTab(value: 'mine' | 'find') {
  if (tab.value === value) return
  tab.value = value
  void load()
}
function search(value: string) { searched.value = value.trim(); submittedSearch.value = true; void load() }
function submitSearch(event: { detail: { value: { keyword?: string } } }) {
  search(event.detail.value.keyword ?? '')
}
function confirmSearch(event: { detail: { value: string } }) {
  search(event.detail.value)
}
function backToAccount() {
  entryReplace(entryPath)
}
function backFromJoin() {
  if (getCurrentPages().length > 1) uni.navigateBack()
  else entryReplace(directoryPath)
}
async function signOut() { void store.logout(); entryReplace(loginPath) }
function openOrganization(org: Organization) {
  if (isJoined(org)) enterOrganization(org)
  else go('/pages/organization/detail', { id: org.id })
}
</script>

<template>
  <view v-if="store.signedIn" class="app-shell no-tabs org-page" data-root-view="/pages/organization/index">
    <view v-if="showWelcome" class="org-welcome">
      <view class="welcome-top">
        <view class="welcome-brand">
          <image src="/static/brand/brand-logo-mark-256.png" mode="aspectFit" class="welcome-logo" aria-hidden="true" />
          <text>开源乓协</text>
        </view>
        <button class="welcome-signout" @click="signOut">退出登录</button>
      </view>
      <view class="welcome-intro">
        <text class="welcome-title" role="heading" aria-level="1">找到你的球友</text>
        <text class="welcome-caption">从学校、公司或球友俱乐部开始。</text>
      </view>
      <view class="welcome-choices">
        <button class="welcome-choice choice-join" aria-label="加入组织" @click="go(directoryPath, { mode: 'join' })">
          <view class="choice-copy">
            <text class="choice-title">加入组织</text>
            <text class="choice-description">搜索已有组织，申请加入</text>
            <text v-if="affiliations.length" class="choice-status">也可查看入会进度</text>
          </view>
          <image src="/static/icons/organization-join.svg" mode="aspectFit" class="choice-art" aria-hidden="true" />
          <view class="choice-next" aria-hidden="true"><AppIcon name="chevron-right" size="sm" /></view>
        </button>
        <button class="welcome-choice choice-create" aria-label="创建组织" @click="go('/pages/organization/detail')">
          <view class="choice-copy">
            <text class="choice-title">创建组织</text>
            <text class="choice-description">免费创建，你将成为会长</text>
          </view>
          <image src="/static/icons/organization-create.svg" mode="aspectFit" class="choice-art" aria-hidden="true" />
          <view class="choice-next" aria-hidden="true"><AppIcon name="chevron-right" size="sm" /></view>
        </button>
      </view>
      <text class="welcome-notice">组织由用户创建，不代表相关学校、公司或俱乐部官方认证。</text>
      <navigator class="welcome-contact" :url="contactsPath" hover-class="none">手机与邮箱</navigator>
    </view>
    <template v-else>
    <AppHeader :title="joinMode ? '加入组织' : hasOrg ? '切换组织' : '组织入口'" :backable="joinMode || Boolean(currentOrganization)"
      :back-action="joinMode ? backFromJoin : backToAccount" :action="currentOrganization || joinMode ? undefined : '退出登录'" @action="signOut" />
    <LoadingState v-if="!ready" text="正在确认组织身份" />
    <ErrorState v-else-if="membershipError" title="暂时无法确认组织身份" :description="membershipError" @retry="loadMemberships" />
    <template v-else>
      <view v-if="hasOrg && !joinMode" class="segment" role="group" aria-label="组织列表">
        <AppSegmentOption label="我的组织" :active="tab === 'mine'" @select="changeTab('mine')" />
        <AppSegmentOption label="找组织" :active="tab === 'find'" @select="changeTab('find')" />
      </view>
      <view v-if="joinMode && affiliations.length" class="org-section">
        <view class="org-section-head org-empty">
          <text class="org-heading">{{ hasOrg ? '我的组织与申请' : '我的申请' }}</text>
          <button class="btn btn-text" :disabled="refreshingMemberships" @click="loadMemberships">{{ refreshingMemberships ? '正在刷新…' : '刷新进度' }}</button>
        </view>
        <view class="org-surface org-list">
          <button v-for="item in affiliations" :key="item.id" class="org-row btn" role="button" tabindex="0"
            @click="openOrganization(item)" @keydown="activateOnKey($event, () => openOrganization(item))">
            <view class="org-copy">
              <text class="org-name">{{ item.name }}</text>
              <text :class="['org-chip', { waiting: item.application_status === 'PENDING', rejected: item.application_status === 'REJECTED' }]">{{ organizationStatus(item) }}</text>
            </view>
            <AppIcon name="chevron-right" size="sm" />
          </button>
        </view>
      </view>
      <form v-if="tab === 'find'" class="org-section org-surface org-task" @submit="submitSearch">
        <view class="org-task-head">
          <view class="org-emblem"><AppIcon name="people" size="sm" /></view>
          <view class="org-copy"><text class="org-heading">搜索组织</text><text v-if="joinMode" class="org-note">找到组织后，打开详情提交入会申请。</text></view>
        </view>
        <view class="org-search">
          <input v-model="keyword" name="keyword" class="input" maxlength="80" aria-label="名称或地区" placeholder="搜索名称或地区" confirm-type="search" @confirm="confirmSearch" />
          <button class="btn btn-primary" form-type="submit">搜索</button>
        </view>
      </form>
      <view v-if="showsResults" class="org-section org-results">
        <view class="org-section-head org-empty">
          <text class="org-heading">{{ tab === 'find' ? (searched ? '搜索结果' : '组织目录') : '已加入与入会申请' }}</text>
          <text v-if="tab === 'find' && searched" class="org-result-term">{{ searched }}</text>
        </view>
        <LoadingState v-if="busy && !items.length" text="正在读取组织" />
        <ErrorState v-else-if="error && !items.length" title="暂时无法读取组织" :description="error" @retry="load()" />
        <EmptyState v-else-if="!items.length" :title="tab === 'mine' ? '还没有组织' : '没有找到组织'"
          :description="tab === 'mine' ? '搜索并申请加入，或免费创建一个组织。' : '试试更短的名称，或按地区重新搜索。'" />
        <view v-else class="org-surface org-list">
          <button v-for="item in visibleItems" :key="item.id" :class="['org-row btn', { 'current-org': isCurrent(item) }]"
            role="button" tabindex="0" @click="openOrganization(item)" @keydown="activateOnKey($event, () => openOrganization(item))">
            <view class="org-emblem"><AppIcon :name="item.kind === 'CLUB' ? 'play' : 'people'" size="sm" /></view>
            <view class="org-copy">
              <text class="org-name">{{ item.name }}</text>
              <text class="org-note">{{ organizationKinds[item.kind] }}{{ item.region ? ' · ' + item.region : '' }}</text>
              <view class="org-badges">
                <text v-if="isCurrent(item)" class="org-chip current">当前组织</text>
                <text v-if="organizationStatus(item)" :class="['org-chip', { waiting: item.application_status === 'PENDING', rejected: item.application_status === 'REJECTED' }]">{{ organizationStatus(item) }}</text>
              </view>
            </view>
            <AppIcon name="chevron-right" size="sm" />
          </button>
        </view>
        <text v-if="error && items.length" class="notice notice-error" role="alert">{{ error }}</text>
        <button v-if="more" class="btn btn-secondary btn-block org-section" :disabled="busy" @click="load(page + 1)">{{ busy ? '正在加载…' : '查看更多' }}</button>
      </view>
      <button v-if="hasOrg && !joinMode" class="btn btn-secondary btn-block org-section" @click="go('/pages/organization/detail')">免费创建组织</button>
    </template>
    </template>
  </view>
</template>

<style scoped lang="scss">
@use '../../styles/organizations';

.org-welcome { padding-top: env(safe-area-inset-top); }
.welcome-top { display: flex; align-items: center; justify-content: space-between; gap: .75rem; min-height: 4.15rem; }
.welcome-brand { display: flex; align-items: center; gap: .5rem; font-size: .94rem; font-weight: 800; color: #173f35; }
.welcome-logo { width: 2rem; height: 2rem; }
.welcome-signout { min-height: 2.75rem; margin: 0; padding: 0 .35rem; background: transparent; color: #43584e; font-size: .875rem; font-weight: 600; line-height: 2.75rem; }
.welcome-intro { padding-block: 1rem 1.35rem; }
.welcome-title { display: block; color: #152b22; font-size: 1.9rem; font-weight: 850; line-height: 1.2; }
.welcome-caption { display: block; margin-top: .55rem; color: #425a4f; font-size: .94rem; line-height: 1.55; }
.welcome-choices { display: flex; flex-direction: column; gap: .85rem; }
.welcome-choice {
  position: relative; isolation: isolate; display: flex; align-items: center; width: 100%; min-height: 9.35rem;
  padding: 1.1rem 1rem; border: 0; margin: 0; border-radius: 1.15rem; overflow: hidden;
  text-align: left; line-height: 1.4; white-space: normal;
}
.choice-join { background: #104839; color: #fff; }
.choice-create { background: #ffdc83; color: #382911; }
.choice-copy { position: relative; z-index: 1; min-width: 0; width: 66%; }
.choice-title { display: block; font-size: 1.5rem; font-weight: 850; line-height: 1.25; }
.choice-description, .choice-status { display: block; font-size: .875rem; font-weight: 500; line-height: 1.45; }
.choice-description { margin-top: .42rem; color: #e3f4e8; }
.choice-create .choice-description { color: #583c17; }
.choice-status { margin-top: .35rem; color: #e5f1ac; }
.choice-art { position: absolute; z-index: 0; right: 0; top: 0; width: 39%; height: 100%; pointer-events: none; }
.choice-next { position: absolute; z-index: 1; right: .78rem; bottom: .72rem; display: flex; align-items: center; justify-content: center; width: 1.85rem; height: 1.85rem; border-radius: 50%; background: #ecf5d3; pointer-events: none; }
.choice-create .choice-next { background: #fff2cd; }
.welcome-choice:active { filter: brightness(.93); }
.welcome-choice:focus-visible, .welcome-signout:focus-visible { outline: 2px solid #21674d; outline-offset: 3px; }
.welcome-notice { display: block; margin-top: 1.15rem; color: #51635a; font-size: .875rem; line-height: 1.55; }
.welcome-contact { display: inline-flex; align-items: center; min-height: 2.75rem; margin-top: .2rem; color: #285b4e; font-size: .875rem; font-weight: 650; }
</style>
