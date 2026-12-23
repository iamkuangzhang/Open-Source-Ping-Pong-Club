<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { currentOrganization, useCompetitionBoundary } from '../../services/organizationEntry'
const { legacyReady, legacyError, retryLegacy } = useCompetitionBoundary()
import AppSegmentOption from '../../components/AppSegmentOption.vue'
import { computed, reactive, ref, watch } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import AppHeader from '../../components/AppHeader.vue'
import BottomAction from '../../components/BottomAction.vue'
import ErrorState from '../../components/ErrorState.vue'
import LoadingState from '../../components/LoadingState.vue'
import BeijingDateTimeField from '../../components/BeijingDateTimeField.vue'
import { api, type ApiError } from '../../services/api'
import { adminError } from '../../services/memberAdmin'
import { useAppStore, type Competition } from '../../stores/app'
import { beijingDateTime, toBeijingInstant } from '../../utils/beijingTime'

const store = useAppStore()
const id = ref('')
const editing = computed(() => !!id.value)
const loading = ref(false)
const loadError = ref('')
const timeError = ref<{ field: 'end' | 'start'; message: string }>()
const versionConflict = ref(false)
const original = ref<(Competition & { registration_scope: string; registration_requires_review: boolean }) | null>(null)
const now = Date.now()
const registrationDefault = beijingDateTime(now + 5 * 60_000)
const form = reactive({ title: '', type: 'RATED', format: 'SINGLE_ELIMINATION', scope: 'PUBLIC', review: false,
  maxParticipants: 16, bestOf: 5, location: '', registrationDate: beijingDateTime(now + 86400000).date,
  registrationBeginDate: registrationDefault.date, registrationBeginTime: registrationDefault.time,
  registrationEndTime: '17:00', startDate: beijingDateTime(now + 2 * 86400000).date, startTime: '19:00', description: '' })
watch(() => [form.registrationBeginDate, form.registrationBeginTime, form.registrationDate, form.registrationEndTime,
  form.startDate, form.startTime], () => { timeError.value = undefined })
const types = [['RATED','积分赛'],['DAILY','日常赛'],['EXAM','考试']]
const formats = [['SINGLE_ELIMINATION','单淘汰'],['ROUND_ROBIN','小组循环']]
const scopes = [['PUBLIC','公开报名'],['MEMBERS_ONLY','仅正式成员']]
const legacy = computed(() => currentOrganization.value?.legacy === true)

async function load() {
  store.initApi()
  if (!id.value) return
  loading.value = true
  loadError.value = ''
  try {
    const d = await api.get<NonNullable<typeof original.value>>(`/admin/competitions/${id.value}`)
    if (!Number.isSafeInteger(d.version) || (d.version ?? -1) < 0) throw new Error('Missing competition version')
    original.value = d
    versionConflict.value = false
    store.error = ''
    Object.assign(form, { title:d.title, type:d.competition_type, format:d.format, scope:d.registration_scope,
      review:d.registration_requires_review, maxParticipants:d.max_participants, bestOf:d.best_of, location:d.location,
      registrationBeginDate:d.registration_start ? beijingDateTime(d.registration_start).date : form.registrationBeginDate,
      registrationBeginTime:d.registration_start ? beijingDateTime(d.registration_start).time : form.registrationBeginTime,
      registrationEndTime:d.registration_end ? beijingDateTime(d.registration_end).time : form.registrationEndTime,
      startTime:d.start_time ? beijingDateTime(d.start_time).time : form.startTime,
      registrationDate:d.registration_end ? beijingDateTime(d.registration_end).date : form.registrationDate,
      startDate:d.start_time ? beijingDateTime(d.start_time).date : form.startDate, description:d.description || '' })
  } catch (error) {
    loadError.value = adminError(error, '暂时无法读取赛事资料')
  } finally {
    loading.value = false
  }
}
onLoad(query => { id.value = String(query?.id || ''); store.error = ''; void load() })

async function submit() {
  if (store.loading || versionConflict.value) return
  if (!form.title.trim() || !form.location.trim()) return uni.showToast({title:'请填写名称和地点',icon:'none'})
  timeError.value = undefined
  const registrationEnd = toBeijingInstant(form.registrationDate, form.registrationEndTime)
  const startTime = toBeijingInstant(form.startDate, form.startTime)
  const registrationStart = toBeijingInstant(form.registrationBeginDate, form.registrationBeginTime)
  if (!registrationStart || !registrationEnd || !startTime) {
    return uni.showToast({ title: '请检查各日期和时间是否完整', icon: 'none' })
  }
  if (registrationEnd.getTime() <= Date.now() || registrationEnd <= registrationStart) {
    timeError.value = { field: 'end', message: registrationEnd.getTime() <= Date.now()
      ? '报名截止时间需晚于现在。' : '报名截止时间需晚于报名开始时间。' }
    return
  }
  if (startTime < registrationEnd) {
    timeError.value = { field: 'start', message: '比赛开始时间不能早于报名截止时间。' }
    return
  }
  const payload = { title:form.title.trim(), description:form.description, type:form.type, format:form.format, scope:legacy.value ? form.scope : 'MEMBERS_ONLY',
    review:form.review, maxParticipants:Number(form.maxParticipants), bestOf:Number(form.bestOf), location:form.location.trim(),
    registrationStart:registrationStart.toISOString(), registrationEnd:registrationEnd.toISOString(), startTime:startTime.toISOString() }
  try {
    if (editing.value) {
      const version = original.value?.version
      if (version === undefined) return
      await store.updateCompetition(id.value, { ...payload, version })
      if (getCurrentPages().length > 1) uni.navigateBack()
      else uni.redirectTo({url:`/pages/competition/manage?id=${id.value}`})
    } else {
      const created = await store.createCompetition(payload)
      uni.redirectTo({url:`/pages/competition/manage?id=${created.id}`})
    }
  } catch (error) {
    versionConflict.value = ['COMPETITION_VERSION_CONFLICT', 'COMPETITION_VERSION_REQUIRED'].includes((error as ApiError).code || '')
    // Keep the form values so the organizer can copy or compare them before replacing the draft.
  }
}

async function reloadLatest() {
  const { confirm } = await uni.showModal({
    title: '读取最新赛事资料？',
    content: '会用最新资料替换当前未保存的编辑。建议先记下你填写的内容。',
    confirmText: '读取最新',
  })
  if (confirm) await load()
}
</script>
<template><view v-if="legacyReady" class="app-shell no-tabs form-page"><AppHeader :title="editing?'编辑比赛':'创建比赛'" backable/><LoadingState v-if="loading" text="正在读取赛事草稿" /><ErrorState v-else-if="loadError" title="无法打开赛事" :description="loadError" @retry="load" /><template v-else><view class="field"><text class="field-label">比赛名称</text><input v-model="form.title" aria-label="比赛名称" class="input" placeholder-class="form-placeholder" placeholder="例如：2026 秋季积分赛"/></view><view class="field"><text class="field-label">比赛性质</text>
  <view class="segment" role="group" aria-label="比赛性质">
    <AppSegmentOption v-for="item in types" :key="item[0]" :label="item[1]"
      :active="form.type === item[0]" @select="form.type = item[0]" />
  </view>
</view><view class="field"><text class="field-label">赛制（V1 固定单打）</text>
  <view class="segment" role="group" aria-label="赛制">
    <AppSegmentOption v-for="item in formats" :key="item[0]" :label="item[1]"
      :active="form.format === item[0]" @select="form.format = item[0]" />
  </view>
</view><view class="grid-two"><view class="field"><text class="field-label">报名范围</text>
  <view v-if="legacy" class="segment" role="group" aria-label="报名范围">
    <AppSegmentOption v-for="option in scopes" :key="option[0]" :label="option[1]"
      :active="form.scope === option[0]" @select="form.scope = option[0]" />
  </view>
  <text v-else class="row-meta">仅本组织成员</text>
</view><view class="field"><text class="field-label">需要审核报名</text><switch :checked="form.review" color="#173f35" @change="form.review=$event.detail.value" /></view><view class="field"><text class="field-label">人数上限</text><input v-model.number="form.maxParticipants" class="input" type="number" placeholder-class="form-placeholder" placeholder="例如：16" /></view><view class="field"><text class="field-label">局制</text><picker :range="[3,5,7]" @change="form.bestOf=[3,5,7][Number($event.detail.value)]"><view class="select-field">{{ form.bestOf }} 局</view></picker></view></view><view class="field"><text class="field-label">地点</text><input v-model="form.location" aria-label="地点" class="input" placeholder-class="form-placeholder" placeholder="例如：体育馆三楼"/></view>
  <BeijingDateTimeField class="field" label="报名开始" v-model:date="form.registrationBeginDate" v-model:time="form.registrationBeginTime"
    :disabled="store.loading" />

  <BeijingDateTimeField class="field" label="报名截止" v-model:date="form.registrationDate" v-model:time="form.registrationEndTime"
    :disabled="store.loading" :error="timeError?.field === 'end' ? timeError.message : undefined" />

  <BeijingDateTimeField class="field" label="比赛开始" v-model:date="form.startDate" v-model:time="form.startTime"
    :disabled="store.loading" :error="timeError?.field === 'start' ? timeError.message : undefined" />
<view class="field"><text class="field-label">比赛说明</text><textarea v-model="form.description" class="textarea" placeholder-class="form-placeholder" placeholder="赛程安排、注意事项等"/></view><ErrorState v-if="versionConflict" title="赛事已被更新" description="本次填写尚未保存，重读前可先记下内容。" retry="读取最新" @retry="reloadLatest" /><view v-else-if="store.error" class="notice notice-error">{{ store.error }}</view><BottomAction><button class="btn btn-primary btn-block" :disabled="store.loading || versionConflict" @click="submit">{{ store.loading?'保存中…':editing?'保存修改':'保存草稿' }}</button></BottomAction></template></view>  <EntryCheck v-else :error="legacyError" @retry="retryLegacy" />
</template>
<style scoped>.form-page{padding-bottom:6rem}.field{margin-top:1rem}.grid-two .field{min-width:0}</style>
