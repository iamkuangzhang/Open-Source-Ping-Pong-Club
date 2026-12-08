<script setup lang="ts">
import { computed } from 'vue'
import type { Competition } from '../stores/app'
import AppIcon from './AppIcon.vue'
import StatusBadge from './StatusBadge.vue'
import { activateOnKey, competitionType, formatDate, registrationStage } from '../utils/ui'

const props = defineProps<{ item: Competition; now: number; count?: number; joined?: boolean; management?: boolean }>()
const emit = defineEmits<{ open: []; join: []; leave: [] }>()
const open = () => emit('open')

const active = computed(() => ['ARRANGING', 'READY', 'RUNNING', 'RESULT_CONFIRMING'].includes(props.item.status))
const detailLabel = computed(() => props.item.status === 'FINISHED' ? '查看结果' : active.value ? '查看赛况' : '查看详情')
const registration = computed(() => registrationStage(props.item, props.now))
const registrationLabel = computed(() => {
  if (props.item.status !== 'REGISTRATION' || registration.value === 'open') return undefined
  return registration.value === 'upcoming' ? '即将报名' : '报名已截止'
})
const claimed = computed(() => props.count ?? props.item.participant_count)
const actionLabel = computed(() => props.management ? '管理赛事' : registration.value === 'open' ? '报名详情' : detailLabel.value)
</script>

<template>
  <view :class="['competition-card', `status-${item.status.toLowerCase()}`]" @click="open">
    <view class="card-top">
      <text class="type-label" :class="{ rated: (item.competition_type || item.type) === 'RATED' }">{{ competitionType(item.competition_type || item.type) }}</text>
      <StatusBadge :status="item.status === 'REGISTRATION' && registration !== 'open' ? 'READY' : item.status" :label="registrationLabel" />
    </view>
    <text class="competition-title">{{ item.title }}</text>
    <view class="meta-line"><AppIcon name="calendar" size="sm" muted /><text>{{ formatDate(item.start_time) }}</text></view>
    <view class="meta-line"><AppIcon name="location" size="sm" muted /><text>{{ item.location || '地点待定' }} · {{ item.best_of ? `${item.best_of}局制` : (item.format === 'ROUND_ROBIN' ? '小组循环' : '单淘汰') }}</text></view>
    <view class="card-bottom">
      <view class="participant-count"><AppIcon name="people" size="sm" muted /><text>{{ claimed === undefined ? `最多 ${item.max_participants || '—'} 人` : `已报名 ${claimed} / ${item.max_participants || '—'} 人` }}</text></view>
      <button :class="['btn', registration === 'open' && !management ? 'btn-secondary' : 'btn-text', 'registration-action']"
        role="button" tabindex="0" @click.stop="open" @keydown="activateOnKey($event, open)"
      >{{ actionLabel }}<AppIcon v-if="management || registration !== 'open'" name="chevron-right" size="sm" /></button>
    </view>
  </view>
</template>

<style scoped lang="scss">
.competition-card { position: relative; padding: .9375rem; background: #fff; border: 1px solid #e2e7e3; border-radius: .875rem; }
.competition-card::before { content: ""; position: absolute; top: .9rem; bottom: .9rem; left: 0; width: 2px; border-radius: 0 2px 2px 0; background: transparent; }
.competition-card.status-registration::before { background: #c9a742; }
.competition-card.status-running::before, .competition-card.status-ready::before { background: #3e7c63; }
.card-top, .card-bottom { display: flex; align-items: center; justify-content: space-between; gap: .75rem; }
.type-label { color: #456059; font-size: .75rem; font-weight: 700; }
.type-label.rated { color: #8a6a12; }
.competition-title { display: block; margin: .6rem 0 .5rem; color: #18201d; font-size: 1rem; font-weight: 700; line-height: 1.4; overflow-wrap: anywhere; }
.meta-line { display: flex; min-width: 0; align-items: center; gap: .4rem; margin-top: .28rem; color: #66706b; font-size: .8125rem; line-height: 1.5; }
.meta-line text { min-width: 0; overflow-wrap: anywhere; }
.card-bottom { margin-top: .78rem; padding-top: .72rem; border-top: 1px solid #edf0ee; }
.participant-count { display: flex; min-width: 0; align-items: center; gap: .3rem; color: #56615c; font-size: .8125rem; font-weight: 600; }
.registration-action { min-height: 2.75rem; flex: 0 0 auto; gap: .15rem; padding: 0 .65rem; font-size: .875rem; }
.registration-action.btn-text { padding-right: 0; }
</style>
