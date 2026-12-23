<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { onLoad, onShow } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import CourtBanner from '../../components/CourtBanner.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import { api, type ApiError } from '../../services/api'
import { orgApi, orgError, orgPath, organizationKinds, organizationRoles, organizationStatus,
  type Organization, type OrgProfile, type OrgProvince, type OrgMember, type OrgApplication, type OrgTransfer } from '../../services/organizations'
import { useAppStore } from '../../stores/app'
import { formatDate, go, reloadH5Route } from '../../utils/ui'
import { enterOrganization, entryReplace, loginPath, workspacePath } from '../../services/organizationEntry'

const store = useAppStore()
const id = ref('')
const org = ref<Organization>()
const members = ref<OrgMember[]>([])
const requests = ref<OrgApplication[]>([])
const transfer = ref<OrgTransfer | null>(null)
const loadError = ref('')
const error = ref('')
const success = ref('')
const loading = ref(false)
const saving = ref(false)
const editing = ref(false)
const inWorkspace = ref(false)
const reason = ref('')
const realName = ref('')
let recoveredDraftId: string | null | undefined
let creationAttempt: { snapshot: string; key: string } | undefined
const form = reactive<OrgProfile>({ name: '', kind: 'CLUB', region: '', description: '' })
const regions = ref<OrgProvince[]>([])
const regionsStatus = ref<'idle' | 'loading' | 'ready' | 'error'>('idle')
const provinceChoice = ref(0)
const cityChoice = ref(0)
const regionError = ref('')
const province = computed(() => regions.value[provinceChoice.value - 1])
const city = computed(() => province.value?.cities[cityChoice.value - 1])
const provinceOptions = computed(() => ['请选择省份', ...regions.value.map(item => item.name)])
const cityOptions = computed(() => ['请选择城市', ...(province.value?.cities ?? [])])
const regionTitle = (first: string, second: string) => first === second ? first : `${first} · ${second}`
const types = Object.keys(organizationKinds) as OrgProfile['kind'][]
const president = computed(() => org.value?.role === 'PRESIDENT')
const manager = computed(() => president.value || org.value?.role === 'ADMIN')
const pageTitle = computed(() => !id.value ? '创建组织' : editing.value ? '编辑组织' : '组织详情')
let revision = 0
onLoad(query => { id.value = String(query?.id || ''); inWorkspace.value = query?.from === 'workspace' })
onShow(() => {
  store.initApi()
  if (!store.signedIn) { entryReplace(loginPath); return }
  if (id.value) void load()
  else if (regionsStatus.value === 'idle') void loadRegions()
})
async function load() {
  const version = ++revision
  loading.value = true
  loadError.value = ''
  members.value = []; requests.value = []; transfer.value = null
  try {
    const result = await orgApi.detail(id.value)
    if (version !== revision) return
    org.value = result
    if (!result.legacy && !result.role && result.application_status === 'CANCELLED'
      && result.my_application_id !== recoveredDraftId) {
      realName.value = result.my_application_real_name ?? ''
      reason.value = result.my_application_reason ?? ''
      recoveredDraftId = result.my_application_id
    }
    if (result.role) {
      const [people, incoming, waiting] = await Promise.all([
        orgApi.members(id.value), orgApi.transfer(id.value),
        manager.value ? orgApi.applications(id.value) : Promise.resolve([])
      ])
      if (version === revision) { members.value = people; transfer.value = incoming; requests.value = waiting }
    }
  } catch (e) {
    if (version === revision) { org.value = undefined; loadError.value = orgError(e) }
  } finally { if (version === revision) loading.value = false }
}
function edit() {
  if (!org.value) return
  const { name, kind, region, description } = org.value
  Object.assign(form, { name, kind, region, description })
  regionError.value = ''
  restoreRegion(region)
  if (regionsStatus.value !== 'ready') void loadRegions()
  error.value = ''; success.value = ''; editing.value = true
}
function restoreRegion(value: string) {
  provinceChoice.value = 0
  cityChoice.value = 0
  for (const [index, item] of regions.value.entries()) {
    const selected = item.cities.findIndex(name => regionTitle(item.name, name) === value)
    if (selected >= 0) { provinceChoice.value = index + 1; cityChoice.value = selected + 1; return }
  }
}
async function loadRegions() {
  if (regionsStatus.value === 'loading') return
  regionsStatus.value = 'loading'
  try {
    regions.value = await orgApi.regions()
    restoreRegion(form.region)
    regionsStatus.value = 'ready'
  } catch {
    regionsStatus.value = 'error'
  }
}
function chooseProvince(value: string | number) {
  const next = Number(value)
  if (provinceChoice.value === next) return
  provinceChoice.value = next
  cityChoice.value = province.value?.cities.length === 1 ? 1 : 0
  updateRegion()
}
function chooseCity(value: string | number) {
  cityChoice.value = Number(value)
  updateRegion()
}
// #ifdef H5
const chooseWebProvince = (event: Event) => chooseProvince((event.target as HTMLSelectElement).value)
const chooseWebCity = (event: Event) => chooseCity((event.target as HTMLSelectElement).value)
// #endif
function updateRegion() {
  form.region = province.value && city.value ? regionTitle(province.value.name, city.value) : ''
  regionError.value = ''
}
async function act(action: () => Promise<unknown>, message: string, refresh = true) {
  if (saving.value) return
  saving.value = true; error.value = ''; success.value = ''
  try {
    await action()
    success.value = message
    if (refresh) await load()
  } catch (e) {
    error.value = orgError(e)
    // Another administrator can decide or change access while this page is open.
    const status = (e as ApiError)?.statusCode
    if (id.value && (status === 409 || status === 403)) await load()
  }
  finally { saving.value = false }
}
function save() {
  error.value = ''
  regionError.value = ''
  if (form.name.trim().length < 2) { error.value = '请填写至少两个字的组织名称。'; return }
  const unchanged = Boolean(id.value) && form.region === org.value?.region
  if (!unchanged && !form.region) {
    regionError.value = regionsStatus.value !== 'ready' ? '请在地区列表加载后选择。'
      : !province.value ? '请先选择省份。' : '请选择城市。'
    return
  }
  const payload = { ...form, name: form.name.trim() }
  if (id.value) {
    void act(async () => { await api.put(orgPath(id.value), payload); editing.value = false }, '组织资料已保存。')
  } else {
    const snapshot = JSON.stringify(payload)
    if (creationAttempt?.snapshot !== snapshot) {
      // Identify a retry of this submission, not a new organization with the same name.
      const segment = () => Math.floor(Math.random() * 36 ** 8).toString(36).padStart(8, '0')
      creationAttempt = { snapshot, key: `${Date.now().toString(36)}-${segment()}-${segment()}` }
    }
    const creationKey = creationAttempt.key
    void act(async () => {
      const entry = await api.post<{id:string}>(orgPath(), { ...payload, creationKey })
      id.value = entry.id
      // The workspace verifies the newly created membership and owns its retry state.
      entryReplace(workspacePath(entry.id, 'competition'))
    }, '组织已创建，你是会长。', false)
  }
}
function chooseKind(event: { detail: { value: string | number } }) {
  const found = types[Number(event.detail.value)]
  if (found) form.kind = found
}
function apply() {
  if (!realName.value.trim()) { error.value = '请输入真实姓名。'; return }
  void act(() => api.post(orgPath(id.value) + '/applications', { realName: realName.value.trim(), reason: reason.value.trim() }), '已提交申请，等待审核。')
}
function withdrawApplication() {
  const request = org.value?.my_application_id
  if (saving.value || !request || org.value?.application_status !== 'PENDING') return
  ask('撤回入会申请？', '撤回后，管理人员将不再审核这份申请。你可以修改后重新提交。',
    () => void act(() => api.post(orgPath(id.value) + '/applications/' + request + '/withdraw'), '已撤回申请，可以修改后重新提交。'))
}
function ask(title: string, content: string, action: () => void) {
  uni.showModal({ title, content, success: ({ confirm }) => { if (confirm) action() } })
}
function review(item: OrgApplication, approve: boolean) {
  ask(approve ? '通过申请？' : '拒绝申请？', approve ? '通过后，对方可查看本组织成员。' : '拒绝后，对方可以重新申请。',
    () => void act(() => api.post(orgPath(id.value) + '/applications/' + item.id + '/decision', { approve }), '申请已处理。'))
}
function memberActions(member: OrgMember) {
  const path = orgPath(id.value) + '/members/' + member.user_id
  const label = member.role === 'ADMIN' ? '取消管理员' : '设为管理员'
  const actions: { label: string; run: () => void }[] = []
  if (president.value) {
    actions.push({ label, run: () => ask(label + '？', '将调整「' + member.nickname + '」的组织权限。',
      () => void act(() => api.put(path + '/role', { role: member.role === 'ADMIN' ? 'MEMBER' : 'ADMIN' }), '职务已调整。')) })
    if (!transfer.value) actions.push({ label: '移交会长', run: () => ask('移交会长？', '对方接受后将成为会长，你将转为管理员。',
      () => void act(() => api.post(orgPath(id.value) + '/transfer', { userId: member.user_id }), '邀请已发出，等待对方确认。')) })
  }
  if (member.role === 'MEMBER') actions.push({ label: '移除成员', run: () => ask('移除成员？', '对方将不再能访问本组织的内部内容。',
    () => void act(() => api.delete(path), '已移除成员。')) })
  if (actions.length) uni.showActionSheet({ itemList: actions.map(x => x.label),
    success: ({ tapIndex }) => actions[tapIndex]?.run() })
}
function leave() {
  ask('退出组织？', '退出后将不能查看该组织的内部内容，历史记录会保留。',
    () => void act(() => api.delete(orgPath(id.value) + '/members/me'), '已退出组织。'))
}
function accept() {
  ask('接受会长移交？', '确认后，你将负责该组织的成员和管理权限。',
    () => void act(() => api.post(orgPath(id.value) + '/transfer/accept'), '已接任会长。'))
}
function withdraw() {
  void act(() => api.delete(orgPath(id.value) + '/transfer'), '已撤回移交邀请。')
}
function openLegacy() {
  if (org.value?.legacy_member) enterOrganization(org.value)
  else go('/pages/membership/apply')
}
function goBack() {
  if (saving.value) return
  if (editing.value) { editing.value = false; error.value = ''; return }
  const directory = '/pages/organization/index'
  if (getCurrentPages().length > 1) {
    uni.navigateBack({ fail: () => uni.redirectTo({ url: directory }) })
  } else {
    // A direct link or a browser refresh has no organization list on the page stack.
    // #ifdef H5
    reloadH5Route(directory)
    // #endif
    // #ifndef H5
    uni.redirectTo({ url: directory })
    // #endif
  }
}
</script>

<template>
  <view v-if="store.signedIn" class="app-shell no-tabs org-page">
    <AppHeader :title="pageTitle" :subtitle="!id ? '设置公开资料，让球友能找到你。' : undefined" backable :back-action="goBack" />
    <text v-if="error" class="notice notice-error" role="alert">{{ error }}</text>
    <text v-if="success" class="notice notice-success" role="status">{{ success }}</text>
    <template v-if="!id || editing">
      <view class="org-surface org-section">
        <view class="field"><text class="field-label">组织名称</text><input v-model="form.name" class="input" maxlength="80" aria-label="组织名称" placeholder="例如：周末乒乓球俱乐部" /></view>
        <view class="field"><text class="field-label">组织类型</text>
          <picker :range="types.map(type => organizationKinds[type])" :value="types.indexOf(form.kind)" @change="chooseKind">
            <view class="input org-picker"><text>{{ organizationKinds[form.kind] }}</text><AppIcon name="chevron-right" /></view>
          </picker>
        </view>
        <view class="field region-field">
          <text class="field-label">所在地区 <text class="region-required">必选</text></text>
          <view class="region-fields">
            <view class="region-column">
            <text class="region-small-label">省份</text>
            <!-- #ifdef H5 -->
            <select :class="['input', 'region-select', { 'region-placeholder': !province }]" aria-label="选择省份" aria-required="true"
              :value="provinceChoice" :disabled="regionsStatus !== 'ready'" @change="chooseWebProvince">
              <option v-for="(label, index) in provinceOptions" :key="label" :value="index">{{ label }}</option>
            </select>
            <!-- #endif -->
            <!-- #ifndef H5 -->
            <picker class="region-picker" :range="provinceOptions" :value="provinceChoice" :disabled="regionsStatus !== 'ready'" @change="chooseProvince($event.detail.value)">
              <view :class="['input', 'org-picker', { 'region-placeholder': !province }]" aria-label="选择省份">
                <text class="region-label">{{ province?.name ?? '请选择省份' }}</text><AppIcon name="chevron-right" size="sm" />
              </view>
            </picker>
            <!-- #endif -->
            </view>
            <view class="region-column">
            <text class="region-small-label">城市</text>
            <!-- #ifdef H5 -->
            <select :class="['input', 'region-select', { 'region-placeholder': !city, 'region-unavailable': !province }]"
              aria-label="选择城市" aria-required="true" :value="cityChoice" :disabled="!province || province.cities.length === 1" @change="chooseWebCity">
              <option v-for="(label, index) in cityOptions" :key="label" :value="index">{{ index === 0 && !province ? '请先选择省份' : label }}</option>
            </select>
            <!-- #endif -->
            <!-- #ifndef H5 -->
            <picker class="region-picker" :range="cityOptions" :value="cityChoice" :disabled="!province || province.cities.length === 1" @change="chooseCity($event.detail.value)">
              <view :class="['input', 'org-picker', { 'region-placeholder': !city, 'region-unavailable': !province }]" aria-label="选择城市">
                <text class="region-label">{{ city ?? (province ? '请选择城市' : '请先选择省份') }}</text><AppIcon v-if="province?.cities.length !== 1" name="chevron-right" size="sm" />
              </view>
            </picker>
            <!-- #endif -->
            </view>
          </view>
          <text v-if="regionError" class="region-feedback" role="alert">{{ regionError }}</text>
          <view v-if="regionsStatus === 'error'" class="region-recovery">
            <text class="form-hint">地区列表暂时无法加载。</text><button class="btn btn-text" @click="loadRegions">重试</button>
          </view>
          <text v-else-if="regionsStatus === 'loading'" class="form-hint">正在加载地区…</text>
          <text v-else-if="editing && !province && form.region" class="form-hint">原地区：{{ form.region }}。不修改可保留。</text>
          <text v-else-if="!regionError" class="form-hint">{{ form.region ? '所选地区：' + form.region : '只需选到城市，方便附近的球友找到组织。' }}</text>
        </view>
        <view class="field"><text class="field-label">简介（选填）</text><textarea v-model="form.description" class="textarea" maxlength="500" aria-label="简介" placeholder="说明平时在哪里打球、欢迎哪些球友加入" /></view>
        <button class="btn btn-primary btn-block" :disabled="saving" @click="save">{{ saving ? '正在保存…' : editing ? '保存资料' : '免费创建组织' }}</button>
        <button v-if="editing" class="btn btn-text btn-block" @click="editing = false">取消编辑</button>
      </view>
    </template>
    <LoadingState v-else-if="loading" text="正在读取组织" />
    <ErrorState v-else-if="loadError" title="暂时无法读取组织" :description="loadError" @retry="load" />
    <template v-else-if="org">
      <CourtBanner compact :title="org.name" :eyebrow="organizationKinds[org.kind] + (org.region ? ' · ' + org.region : '')"
        :description="organizationStatus(org) || undefined" />
      <view v-if="org.legacy || (org.role && (!inWorkspace || president))" class="org-section org-actions org-detail-actions">
        <template v-if="org.legacy">
          <button class="btn btn-primary btn-block" @click="openLegacy">{{ org.legacy_member ? '进入原有组织' : '前往入会申请' }}</button>
        </template>
        <template v-else>
          <button v-if="!inWorkspace" class="btn btn-primary" @click="enterOrganization(org)">进入组织</button>
          <button v-if="president" :class="['btn', inWorkspace ? 'btn-text' : 'btn-secondary']" @click="edit">
            <AppIcon v-if="inWorkspace" name="settings" size="sm" />编辑资料
          </button>
        </template>
      </view>
      <view v-if="!org.role && org.description" class="org-surface org-section">
        <text class="org-heading">组织介绍</text>
        <text class="org-description">{{ org.description }}</text>
      </view>

      <view v-if="!org.legacy && !org.role" class="org-surface org-section">
        <text class="org-heading">加入组织</text>
        <view v-if="org.application_status === 'PENDING'" class="org-pending" role="status">
          <text class="org-name">等待审核</text>
          <text class="org-note">申请已提交，等待会长或管理员审核。</text>
          <text v-if="org.my_application_real_name" class="org-note">提交姓名：{{ org.my_application_real_name }}</text>
          <text v-if="org.my_application_reason" class="org-note">申请说明：{{ org.my_application_reason }}</text>
          <view class="org-actions">
            <button class="btn btn-text" :disabled="loading || saving" @click="load">查看审核结果</button>
            <button v-if="org.my_application_id" class="btn btn-text" :disabled="saving" @click="withdrawApplication">撤回申请</button>
          </view>
        </view>
        <template v-else>
          <text v-if="org.application_status === 'REJECTED'" class="org-note">上次申请未通过，你可以重新申请。</text>
          <text v-else-if="org.application_status === 'CANCELLED' && !success" class="org-note">上次申请已撤回，你可以修改后重新提交。</text>
          <view class="field org-section"><text class="field-label">真实姓名</text>
            <input v-model="realName" class="input" maxlength="40" aria-label="真实姓名" placeholder="请输入真实姓名" />
            <text class="form-hint">仅负责审核的管理人员可查看。</text>
          </view>
          <view class="field org-section"><text class="field-label">申请说明（选填）</text>
            <textarea v-model="reason" class="textarea" maxlength="500" aria-label="申请说明" placeholder="简单介绍一下自己" />
          </view>
          <button class="btn btn-primary btn-block" :disabled="saving" @click="apply">提交入会申请</button>
        </template>
      </view>

      <template v-if="org.role">
        <view v-if="transfer" class="org-surface org-section">
          <text class="org-heading">会长移交</text>
          <text class="org-note">{{ president ? '等待「' + transfer.recipient_nickname + '」确认。' : '会长邀请你接任。' }}</text>
          <view class="org-actions">
            <button class="btn btn-secondary" :disabled="saving" @click="president ? withdraw() : accept()">{{ president ? '撤回邀请' : '接受移交' }}</button>
          </view>
        </view>
        <view v-if="manager" class="org-section">
          <view class="org-section-head org-empty">
            <text class="org-heading">入会申请（{{ requests.length }}）</text>
            <text v-if="requests.length" class="org-chip waiting">待处理</text>
          </view>
          <view class="org-surface">
            <text v-if="!requests.length" class="org-note">暂无待处理申请。</text>
            <view v-for="item in requests" :key="item.id" class="org-item">
              <view class="org-summary">
                <text class="org-name">{{ item.nickname }}</text>
                <text class="org-note">{{ formatDate(item.created_at, false) }}</text>
              </view>
              <text class="org-note">真实姓名：{{ item.real_name || '旧申请未填写' }}</text>
              <text class="org-note">{{ item.reason || '未填写申请说明' }}</text>
              <view class="org-actions">
                <button class="btn btn-primary" :disabled="saving" @click="review(item, true)">通过</button>
                <button class="btn btn-text" :disabled="saving" @click="review(item, false)">拒绝</button>
              </view>
            </view>
          </view>
        </view>
        <view class="org-section">
          <text class="org-heading org-empty">组织成员（{{ members.length }}）</text>
          <view class="org-surface">
            <view v-for="member in members" :key="member.user_id" class="org-summary org-item">
              <view class="org-copy">
                <text class="org-name">{{ member.nickname }}</text>
                <text class="org-chip">{{ organizationRoles[member.role] }}</text>
              </view>
              <button v-if="member.role !== 'PRESIDENT' && (president || (manager && member.role === 'MEMBER'))" class="btn btn-text"
                :aria-label="'管理 ' + member.nickname" :disabled="saving" @click="memberActions(member)">管理</button>
            </view>
          </view>
        </view>
        <view v-if="org.description" class="org-surface org-section">
          <text class="org-heading">组织介绍</text>
          <text class="org-description">{{ org.description }}</text>
        </view>
        <button v-if="!president" class="btn btn-text btn-block org-section org-leave" :disabled="saving" @click="leave">退出组织</button>
      </template>
    </template>
  </view>
</template>

<style scoped lang="scss">
@use '../../styles/organizations';

.region-fields { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 8.5rem), 1fr)); gap: .55rem; }
.region-column { min-width: 0; }
.region-small-label { display: block; margin-bottom: .25rem; color: #53695e; font-size: .875rem; line-height: 1.35; }
.region-picker { display: block; min-width: 0; }
.region-picker .org-picker { height: auto; width: 100%; padding: .55rem .65rem; gap: .25rem; }
.region-select { height: auto; width: 100%; min-width: 0; padding: .55rem .6rem; color: inherit; }
.region-select:disabled { appearance: none; color: #53695e; opacity: 1; }
.region-select:focus-visible { outline: 2px solid #287963; outline-offset: 2px; }
.region-label { min-width: 0; line-height: 1.35; }
.region-placeholder { color: #53695e; }
.region-unavailable { background: #f3f6f3; }
.region-required { margin-left: .35rem; color: #5a6c62; font-size: .75rem; font-weight: 600; }
.region-feedback { display: block; margin-top: .35rem; color: #963d36; font-size: .875rem; line-height: 1.45; }
.region-recovery { display: flex; align-items: center; gap: .5rem; }
</style>
