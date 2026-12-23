<script setup lang="ts">
withDefaults(defineProps<{ eyebrow?: string; title: string; description?: string; compact?: boolean }>(), { compact: false })
</script>

<template>
  <view :class="['court-banner', { compact }]">
    <view class="court-decoration" aria-hidden="true"><view class="court-net" /><view class="court-ball" /></view>
    <view class="court-copy">
      <text v-if="eyebrow" class="court-eyebrow">{{ eyebrow }}</text>
      <text class="court-title">{{ title }}</text>
      <text v-if="description" class="court-description">{{ description }}</text>
    </view>
  </view>
</template>

<style scoped>
.court-banner {
  position: relative; isolation: isolate; overflow: hidden; padding: 1.45rem 1.25rem;
  border-radius: 1.125rem; background: #143d33; color: #fff; min-height: 8.1rem;
  display: flex; align-items: center;
}
.court-banner.compact { min-height: 6.5rem; padding-block: 1.05rem; }
.court-copy { position: relative; z-index: 1; min-width: 0; width: 100%; overflow-wrap: anywhere; }
.court-eyebrow, .court-title, .court-description { display: block; }
.court-eyebrow { color: #c4e1d1; font-weight: 680; font-size: .875rem; line-height: 1.4; }
.court-title { font-size: 1.55rem; line-height: 1.25; font-weight: 800; margin: .32rem 0; }
.court-description { color: #e2eee7; font-size: .875rem; line-height: 1.55; max-width: 20rem; }
.court-decoration {
  position: absolute; z-index: 0; pointer-events: none; top: -1.3rem; right: -2.7rem;
  width: 10rem; height: 8.8rem; border: 1px solid rgba(255,255,255,.20); border-radius: .85rem;
  transform: rotate(-25deg); background: #1c493e;
}
.court-net { position: absolute; top: 48%; left: 0; right: 0; height: 1px; background: rgba(255,255,255,.18); }
.court-ball { position: absolute; bottom: 1.65rem; right: 4.2rem; width: .72rem; height: .72rem; background: #d5c58a; border-radius: 50%; }
.compact .court-decoration { opacity: .57; }
</style>
