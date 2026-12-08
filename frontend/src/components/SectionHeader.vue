<script setup lang="ts">
import AppIcon from './AppIcon.vue'
import { activateOnKey } from '../utils/ui'
defineProps<{ title: string; subtitle?: string; action?: string; primary?: boolean }>()
const emit = defineEmits<{ action: [] }>()
const runAction = () => emit('action')
</script>

<template>
  <view class="section-head">
    <view class="section-copy">
      <text class="section-title">{{ title }}</text>
      <text v-if="subtitle" class="section-subtitle">{{ subtitle }}</text>
    </view>
    <button v-if="action" :class="['section-action', primary ? 'section-action-primary' : 'section-action-link']"
      role="button" tabindex="0" :aria-label="action" @click="runAction" @keydown="activateOnKey($event, runAction)">
      <text>{{ action }}</text><AppIcon v-if="!primary" name="chevron-right" size="sm" />
    </button>
  </view>
</template>

<style scoped>
.section-head { display: flex; min-height: 2.75rem; align-items: center; justify-content: space-between; gap: .75rem; }
.section-copy { min-width: 0; flex: 1; }
.section-title { display: block; color: #18201d; font-size: 1.0625rem; font-weight: 700; line-height: 1.35; }
.section-subtitle { display: block; margin-top: .15rem; color: #66706b; font-size: .75rem; line-height: 1.4; }
.section-action { display: flex; min-height: 2.75rem; flex: 0 0 auto; align-items: center; justify-content: center; gap: .2rem; margin: 0; font-size: .875rem; font-weight: 700; line-height: 1.25; white-space: nowrap; }
.section-action::after { border: 0; }
.section-action-link { padding: 0 .0625rem 0 .5rem; color: #173f35; background: transparent; }
.section-action-primary { padding: 0 .875rem; color: #fff; background: #173f35; border-radius: .625rem; }
.section-action:focus-visible { outline: 2px solid #28604d; outline-offset: 2px; }
</style>
