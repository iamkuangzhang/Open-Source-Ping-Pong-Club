<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useLegacyBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useLegacyBoundary()
import AppSegmentOption from '../../components/AppSegmentOption.vue'
import { computed, onMounted, ref } from 'vue'
import AppHeader from '../../components/AppHeader.vue'
import AppIcon from '../../components/AppIcon.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import type { ApiError } from '../../services/api'
import { adminError, memberAdmin, roleName, type Member, type RoleCode } from '../../services/memberAdmin'
import { useAppStore } from '../../stores/app'
import { go } from '../../utils/ui'

const store = useAppStore()
const items = ref<Member[]>([])
const search = ref('')
const query = ref('')
const page = ref(1)
const hasMore = ref(false)
const canManage = ref(false)
const canRestore = ref(false)
const loading = ref(false)
const listError = ref('')
const unauthorized = ref(false)
const forbidden = ref(false)
const loaded = ref(false)
const inactive = ref(false)
const selected = ref<Member | null>(null)
const removing = ref(false)
const options = ref<RoleCode[]>([])
const original = ref<RoleCode>()
const draft = ref<RoleCode>()
const reason = ref('')
const editorLoading = ref(false)
const editorError = ref('')
const reloadRequired = ref(false)
const saving = ref(false)
const feedback = ref('')
let editorRequest = 0

const changed = computed(() => !!draft.value && draft.value !== original.value)
const handover = computed(() => changed.value && (draft.value === 'PRESIDENT' || draft.value === 'ADVISOR')
  ? `若已有${roleName[draft.value]}，原任者会自动改为副会长。` : '')

async function load(target = 1, filter = query.value) {
  if (loading.value) return
  loading.value = true
  listError.value = ''
  unauthorized.value = false
  forbidden.value = false
  query.value = filter
  page.value = target
  try {
    const data = await memberAdmin.members(filter, target, inactive.value)
    items.value = data.items
    hasMore.value = data.hasMore
    canManage.value = data.canManageRoles
    canRestore.value = data.canRestoreMembers
    loaded.value = true
  } catch (error) {
    items.value = []
    hasMore.value = false
    canManage.value = false
    canRestore.value = false
    unauthorized.value = (error as ApiError).statusCode === 401
    forbidden.value = (error as ApiError).statusCode === 403
    listError.value = (error as ApiError).code === 'ROUTE_NOT_FOUND'
      ? '当前服务尚未提供成员名单，请使用新版服务后重试。'
      : adminError(error, '无法读取成员名单，请检查网络后重试。')
  } finally {
    loading.value = false
  }
}

async function open(member: Member, keepReason = false) {
  const request = ++editorRequest
  removing.value = false
  selected.value = member
  feedback.value = ''
  editorError.value = ''
  reloadRequired.value = false
  editorLoading.value = true
  options.value = []
  original.value = draft.value = undefined
  if (!keepReason) reason.value = ''
  try {
    const data = await memberAdmin.roleOptions(member.userId)
    if (request !== editorRequest) return
    options.value = data.assignableRoles
    original.value = draft.value = data.roles[0]
  } catch (error) {
    if (request === editorRequest) {
      editorError.value = adminError(error, '暂时无法读取当前职务，请重试')
      reloadRequired.value = true
    }
  } finally {
    if (request === editorRequest) editorLoading.value = false
  }
}

function close() {
  editorRequest++
  selected.value = null
  removing.value = false
}

function openRemoval(member: Member) {
  selected.value = member
  removing.value = true
  feedback.value = ''
  editorError.value = ''
  reason.value = ''
}

async function removeMember() {
  if (!selected.value || !reason.value.trim() || saving.value) return
  const member = selected.value
  saving.value = true
  editorError.value = ''
  try {
    const restoring = inactive.value
    const { confirm } = await uni.showModal({ title: restoring ? '确认恢复成员资格？' : '确认移除正式成员？',
      content: restoring ? '仅恢复普通成员资格，保留原有积分和战绩，不自动恢复管理职务。'
        : `${member.displayName} 的成员身份码将失效，账号、战绩和积分流水会保留。`,
      confirmText: restoring ? '确认恢复' : '确认移除' })
    if (!confirm) return
    if (restoring) await memberAdmin.restore(member.userId, reason.value.trim())
    else await memberAdmin.remove(member.userId, reason.value.trim())
    close()
    feedback.value = `已${restoring ? '恢复' : '移除'}「${member.displayName}」的正式成员资格`
    await load(page.value)
  } catch (error) {
    editorError.value = adminError(error, '未能更新成员资格，请稍后重试')
  } finally {
    saving.value = false
  }
}

function roleSelection(event: { detail: { value: string } }) {
  const choice = options.value.find(role => role === event.detail.value)
  if (choice) draft.value = choice
}

async function save() {
  if (!selected.value || !original.value || !draft.value || !reason.value.trim() || !changed.value || saving.value || reloadRequired.value) return
  const member = selected.value
  const next = draft.value
  const previous = original.value
  saving.value = true
  editorError.value = ''
  try {
    const { confirm } = await uni.showModal({
      title: `确认调整「${member.displayName}」的职务？`,
      content: [`${roleName[previous]} → ${roleName[next]}`, handover.value].filter(Boolean).join('\n'),
      confirmText: '确认保存'
    })
    if (!confirm) return
    await memberAdmin.updateRoles(member.userId, [next], [previous], reason.value.trim())
    close()
    feedback.value = `「${member.displayName}」已调整为${roleName[next]}`
    await Promise.allSettled([load(page.value), store.loadAccess()])
  } catch (error) {
    editorError.value = adminError(error, '保存未完成，填写内容已保留，请重试')
    reloadRequired.value = [401, 403, 404, 409].includes((error as ApiError).statusCode ?? 0)
  } finally {
    saving.value = false
  }
}

onMounted(() => { store.initApi(); void load() })
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader :title="canManage ? '成员与职务' : '成员名单'" backable />
    <view v-if="feedback" class="notice notice-success">{{ feedback }}</view>
    <template v-if="selected">
      <button class="btn btn-text list-return" :disabled="saving" @click="close"><AppIcon name="back" size="sm" />返回成员名单</button>
      <view v-if="removing" class="member-panel edit-panel">
        <text class="section-title">{{ inactive ? '恢复' : '移除' }} {{ selected.displayName }}</text>
        <text class="fixed-roles">{{ inactive ? '只恢复普通成员资格，保留原有战绩和积分。' : '仅取消正式成员资格，不删除账号、战绩或积分流水。' }}</text>
        <view class="field"><text class="field-label">{{ inactive ? '恢复' : '移除' }}原因（必填）</text><textarea v-model="reason" class="textarea" :maxlength="500" :disabled="saving" placeholder-class="form-placeholder" :placeholder="inactive ? '说明恢复成员资格的原因' : '说明移除成员资格的原因'" /></view>
        <view v-if="editorError" class="notice notice-error">{{ editorError }}</view>
        <button class="btn btn-secondary btn-block save-roles" :disabled="saving || !reason.trim()" @click="removeMember">{{ inactive ? '恢复正式成员' : '移除正式成员' }}</button>
      </view>
      <LoadingState v-else-if="editorLoading" text="正在读取成员职务" />
      <template v-else>
        <view v-if="editorError && reloadRequired">
          <ErrorState title="需要重新读取成员职务" :description="editorError" @retry="open(selected, true)" />
        </view>
        <view v-if="options.length" class="member-panel edit-panel">
          <text class="section-title">{{ selected.displayName }}</text>
          <text class="row-meta member-number">{{ selected.memberNumber }}</text>
          <text v-if="original" class="fixed-roles">当前职务：{{ roleName[original] }}</text>
          <text class="field-label">新职务</text>
          <text class="row-meta">请选择一项。调整职务不会影响成员资格及历史积分。</text>
          <radio-group @change="roleSelection">
            <label v-for="option in options" :key="option" class="role-option">
              <radio :value="option" :checked="draft === option" :disabled="saving || reloadRequired" color="#173f35" />
              <text>{{ roleName[option] }}</text>
            </label>
          </radio-group>
          <view class="field">
            <text class="field-label">调整原因（必填）</text>
            <textarea v-model="reason" class="textarea" :maxlength="500" :disabled="saving || reloadRequired" placeholder-class="form-placeholder" placeholder="例如：负责本学期赛事组织" />
          </view>
          <text v-if="handover" class="change-summary">{{ handover }}</text>
          <view v-if="editorError && !reloadRequired" class="notice notice-error">{{ editorError }}</view>
          <button class="btn btn-primary btn-block save-roles" :disabled="saving || reloadRequired || !changed || !reason.trim()" @click="save">保存职务</button>
        </view>
        <EmptyState v-else-if="!editorError" title="当前账号不能调整此成员的职务" />
      </template>
    </template>
    <template v-else>
      <view v-if="canRestore" class="segment" role="group" aria-label="成员资格状态">
        <AppSegmentOption label="在册" :active="!inactive" :disabled="loading" @select="inactive = false; load(1)" />
        <AppSegmentOption label="已失效" :active="inactive" :disabled="loading" @select="inactive = true; load(1)" />
      </view>
      <view v-if="loaded && !forbidden && !unauthorized" class="member-search">
        <input v-model="search" class="input" confirm-type="search" :maxlength="80" placeholder-class="form-placeholder" placeholder="姓名、昵称或成员编号"
          aria-label="搜索正式成员" @confirm="load(1, search.trim())" />
        <button class="btn btn-secondary" :disabled="loading" @click="load(1, search.trim())">搜索</button>
      </view>
      <LoadingState v-if="loading" variant="list" text="正在加载成员名单" />
      <ErrorState v-else-if="listError" title="无法加载成员名单" :description="listError"
        :retry="unauthorized ? '去登录' : !forbidden" @retry="unauthorized ? go('/pages/auth/login') : load(page)" />
      <EmptyState v-else-if="!items.length" :title="query ? '没有匹配的成员' : inactive ? '暂无已失效成员' : '暂无正式成员'"
        :description="query ? '请尝试其他姓名、昵称或成员编号' : '审核通过的成员会显示在这里'" />
      <view v-else class="member-panel member-list">
        <view v-for="item in items" :key="item.userId" class="member-row">
          <view class="member-copy">
            <text class="row-title">{{ item.displayName }}</text>
            <text class="row-meta member-number">{{ item.memberNumber }}</text>
            <view class="role-labels"><text v-for="role in item.roles" :key="role" class="role-label">{{ roleName[role] }}</text></view>
          </view>
          <view class="member-actions">
            <button v-if="inactive && canRestore" class="btn btn-secondary edit-button" @click="openRemoval(item)">恢复资格</button>
            <button v-if="!inactive && item.canEditRole" class="btn btn-secondary edit-button" @click="open(item)">调整职务<AppIcon name="chevron-right" size="sm" /></button>
            <button v-if="!inactive && item.roles.length === 1 && item.roles[0] === 'MEMBER'" class="btn btn-text danger-text edit-button" @click="openRemoval(item)">移除成员</button>
          </view>
        </view>
      </view>
      <view v-if="!loading && !listError && (page > 1 || hasMore)" class="member-pages">
        <button class="btn btn-secondary" :disabled="page < 2" @click="load(page - 1)">上一页</button>
        <text>第 {{ page }} 页</text>
        <button class="btn btn-secondary" :disabled="!hasMore" @click="load(page + 1)">下一页</button>
      </view>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.member-search, .member-row, .member-pages { display: flex; align-items: center; gap: .65rem; }
.member-search { margin-bottom: .875rem; }
.member-search .input { flex: 1; min-width: 0; font-size: .875rem; }
.member-search .btn { flex-shrink: 0; margin: 0; }
.member-panel { padding: 0 1rem; background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.member-row { justify-content: space-between; padding: .875rem 0; }
.member-row + .member-row { border-top: 1px solid #e7eae8; }
.member-copy { min-width: 0; flex: 1; overflow-wrap: anywhere; }
.member-number { display: block; font-variant-numeric: tabular-nums; }
.role-labels { display: flex; flex-wrap: wrap; gap: .35rem; margin-top: .4rem; }
.role-label { padding: .15rem .45rem; border-radius: .3rem; color: #365148; background: #eef3f0; font-size: .875rem; line-height: 1.45; }
.edit-button { flex-shrink: 0; gap: .25rem; margin: 0; padding: 0 .55rem; font-size: .875rem; }
.member-actions { display: flex; flex-shrink: 0; flex-direction: column; align-items: flex-end; gap: .45rem; }
.member-pages { justify-content: space-between; margin-top: 1rem; font-size: .875rem; }
.list-return { gap: .25rem; margin: 0 0 .625rem; padding-left: 0; }
.edit-panel { padding: 1rem; }
.edit-panel .section-title, .fixed-roles { display: block; overflow-wrap: anywhere; }
.fixed-roles { margin: .7rem 0; color: #52605a; font-size: .875rem; }
.role-option { display: flex; min-height: 3rem; align-items: center; gap: .6rem; border-bottom: 1px solid #e7eae8; font-size: 1rem; }
.edit-panel .field { margin-top: 1rem; }
.edit-panel .textarea { min-height: 5rem; }
.change-summary { display: flex; flex-direction: column; gap: .35rem; margin-top: .875rem; color: #365148; font-size: .875rem; }
.save-roles { margin-top: 1rem; }
.member-search .input, .edit-button, .save-roles, .list-return, .member-pages .btn { min-height: 2.75rem; }
</style>
