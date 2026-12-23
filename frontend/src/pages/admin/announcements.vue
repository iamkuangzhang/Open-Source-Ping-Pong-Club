<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useOrganizationBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useOrganizationBoundary()
import AppSegmentOption from '../../components/AppSegmentOption.vue'
import { onMounted, reactive, ref } from 'vue'
import AppHeader from '../../components/AppHeader.vue'
import EmptyState from '../../components/EmptyState.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import { api } from '../../services/api'
import { adminError } from '../../services/memberAdmin'
import { useAppStore, type Post } from '../../stores/app'
import { formatDate } from '../../utils/ui'

const store = useAppStore()
const items = ref<Post[]>([])
const loading = ref(true)
const busy = ref(false)
const listError = ref('')
const actionError = ref('')
const notice = ref('')
const editing = ref(false)
const current = ref<Post | null>(null)
const form = reactive({ title:'',content:'',visibility:'PUBLIC' })

async function load() {
  loading.value = true
  listError.value = ''
  try { items.value = await api.get<Post[]>('/admin/announcements') }
  catch (error) { listError.value = adminError(error,'暂时无法加载公告') }
  finally { loading.value = false }
}
onMounted(() => { store.initApi(); void load() })

function edit(post?: Post) {
  current.value = post || null
  Object.assign(form,{ title:post?.title || '',content:post?.content || '',visibility:post?.visibility || 'PUBLIC' })
  notice.value = ''
  actionError.value = ''
  editing.value = true
}

async function perform(action: 'save' | 'pin' | 'delete') {
  if (busy.value) return
  if (action === 'save' && (!form.title.trim() || !form.content.trim())) { actionError.value = '请填写标题和正文'; return }
  busy.value = true
  actionError.value = ''
  const post = current.value
  try {
    if (action === 'delete' && post) {
      const { confirm } = await uni.showModal({ title:'删除这条公告？',content:'删除后，公告不再对读者显示。',confirmText:'确认删除' })
      if (!confirm) return
      await api.delete(`/admin/announcements/${post.id}`)
      notice.value = '公告已删除'
    } else if (action === 'pin' && post) {
      await api.put(`/admin/announcements/${post.id}/pin`,{pinned:!post.pinned_at})
      notice.value = post.pinned_at ? '已取消置顶' : '公告已置顶'
    } else {
      const payload = {title:form.title.trim(),content:form.content.trim(),visibility:form.visibility,expiresAt:post?.expires_at}
      if (post) await api.put(`/admin/announcements/${post.id}`,payload)
      else await api.post('/admin/announcements',payload)
      notice.value = post ? '公告已保存' : '公告已发布'
    }
    editing.value = false
    await Promise.allSettled([load(),store.loadAnnouncements()])
  } catch (error) {
    actionError.value = adminError(error,'操作未完成，请稍后重试')
  } finally { busy.value = false }
}
</script>

<template>
  <view v-if="legacyReady" class="app-shell no-tabs">
    <AppHeader title="公告管理" backable />
    <view v-if="notice" class="notice notice-success">{{ notice }}</view>
    <template v-if="editing">
      <button class="btn btn-secondary back-list" :disabled="busy" @click="editing = false">返回公告列表</button>
      <view class="surface editable">
        <text class="section-title">{{ current ? '编辑公告' : '发布公告' }}</text>
        <view class="field"><text class="field-label">标题</text><input aria-label="公告标题" v-model="form.title" class="input" :maxlength="160" placeholder-class="form-placeholder" placeholder="例如：周末场地调整通知" /></view>
        <view class="field"><text class="field-label">正文</text><textarea aria-label="公告正文" v-model="form.content" class="textarea" :maxlength="5000" placeholder-class="form-placeholder" placeholder="写明时间、地点和需要球友注意的事项" /></view>
        <view class="field">
          <text class="field-label">可见范围</text>
          <view class="segment" role="group" aria-label="公告可见范围">
            <AppSegmentOption label="公开" :active="form.visibility === 'PUBLIC'" @select="form.visibility = 'PUBLIC'" />
            <AppSegmentOption label="仅成员" :active="form.visibility === 'MEMBERS_ONLY'" @select="form.visibility = 'MEMBERS_ONLY'" />
          </view>
        </view>
        <view v-if="actionError" class="notice notice-error">{{ actionError }}</view>
        <button class="btn btn-primary btn-block" :disabled="busy" @click="perform('save')">{{ current ? '保存修改' : '发布公告' }}</button>
      </view>
      <view v-if="current" class="row-actions">
        <button class="btn btn-secondary" :disabled="busy" @click="perform('pin')">{{ current.pinned_at ? '取消置顶' : '置顶公告' }}</button>
        <button class="btn btn-secondary" :disabled="busy" @click="perform('delete')">删除公告</button>
      </view>
    </template>
    <template v-else>
      <LoadingState v-if="loading" variant="list" text="正在加载公告" />
      <ErrorState v-else-if="listError" title="无法加载公告" :description="listError" @retry="load" />
      <template v-else>
        <button class="btn btn-primary back-list" @click="edit()">新建公告</button>
        <EmptyState v-if="!items.length" title="暂无公告" />
        <view v-else class="surface">
          <button v-for="item in items" :key="item.id" class="post-row" @click="edit(item)">
            <text class="row-title">{{ item.title }}</text>
            <text class="row-meta">{{ item.pinned_at ? '置顶 · ' : '' }}{{ item.visibility === 'MEMBERS_ONLY' ? '仅成员' : '公开' }} · {{ formatDate(item.created_at, false) }}</text>
          </button>
        </view>
      </template>
    </template>
  </view>
  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>

<style scoped>
.surface { padding: 0 1rem; border: 1px solid #e2e7e3; border-radius: .875rem; background: #fff; }
.editable { padding: 1rem; }
.editable .field { margin: .75rem 0; }
.post-row { display: block; width: 100%; min-height: 3.5rem; margin: 0; padding: .6rem 0; color: inherit; background: transparent; text-align: left; line-height: 1.5; overflow-wrap: anywhere; }
.post-row + .post-row { border-top: 1px solid #e7eae8; }
.post-row::after { border: 0; }
.back-list { margin: 0 0 .875rem; }
.row-actions { display: flex; flex-wrap: wrap; gap: .75rem; margin-top: .875rem; }
</style>
