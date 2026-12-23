<script setup lang="ts">
import AppIcon from './AppIcon.vue'
import { activateOnKey } from '../utils/ui'

defineProps<{ title: string; icon: string; detail?: string; separated?: boolean }>()
const emit = defineEmits<{ select: [] }>()
const select = () => emit('select')
</script>

<template>
  <button class="profile-row" :class="{ separated }" role="button" tabindex="0"
    @click="select" @keydown="activateOnKey($event, select)">
    <AppIcon :name="icon" />
    <view class="profile-row-copy">
      <text class="profile-row-title">{{ title }}</text>
      <text v-if="detail" class="profile-row-detail">{{ detail }}</text>
    </view>
    <AppIcon name="chevron-right" size="sm" />
  </button>
</template>

<style scoped>
.profile-row { display: flex; box-sizing: border-box; width: 100%; min-height: 3.375rem; align-items: center;
  gap: .75rem; margin: 0; padding: .65rem 0; color: #18201d; background: transparent; border: 0;
  border-radius: 0; text-align: left; line-height: 1.4; }
.profile-row::after { border: 0; }
.profile-row.separated { border-top: 1px solid #e7eae8; }
.profile-row:focus-visible { outline: 2px solid #28604d; outline-offset: -2px; }
.profile-row:active { background: #f3f6f4; }
.profile-row-copy { flex: 1; min-width: 0; }
.profile-row-title { display: block; overflow-wrap: anywhere; font-size: .9375rem; font-weight: 650; }
.profile-row-detail { display: block; margin-top: .2rem; overflow-wrap: anywhere; color: #58645e; font-size: .875rem; font-weight: 400; }
</style>
