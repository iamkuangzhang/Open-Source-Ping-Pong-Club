<script setup lang="ts">
import { computed } from 'vue'
import type { Match } from '../stores/app'
import { matchLabel, matchSide } from '../utils/matchDisplay'
import StatusBadge from './StatusBadge.vue'
import { activateOnKey } from '../utils/ui'
const props = defineProps<{ item: Match; label?: string; canReport?: boolean }>()
const emit = defineEmits<{ open: [] }>()
const players = computed(() => [matchSide(props.item, 'a'), matchSide(props.item, 'b')])
const open = () => emit('open')
</script>

<template>
  <view class="match" role="button" tabindex="0" @click="open" @keydown="activateOnKey($event, open)">
    <view class="match-head">
      <text>{{ label || `第 ${item.round_number} 轮 · ${item.match_number}号场` }}</text>
      <StatusBadge :status="canReport ? 'RUNNING' : item.status" :label="canReport ? '填写比分' : matchLabel(item)" />
    </view>
    <view v-for="(player, index) in players" :key="index" class="player">
      <text class="name" :class="{ winner: player.winner }">{{ player.name }}</text><text class="games">{{ player.score }}</text>
    </view>
  </view>
</template>

<style scoped>
.match{margin-bottom:.75rem;padding:.875rem 1rem;background:#fff;border:1px solid #e7e9e7;border-radius:.875rem}
.match:focus-visible{outline:2px solid #28604d;outline-offset:2px}
.match-head{display:flex;align-items:center;justify-content:space-between;margin-bottom:.7rem;color:#7b837f;font-size:.75rem}
.player{display:flex;min-height:2rem;align-items:center;justify-content:space-between;gap:.5rem;font-size:.9rem}
.name{min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.winner{font-weight:800}
.games{flex-shrink:0;font-size:1rem;font-weight:800}
</style>
