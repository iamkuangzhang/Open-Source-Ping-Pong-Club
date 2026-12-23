<script setup lang="ts">
import { ref, watch } from 'vue'
import AppIcon from './AppIcon.vue'
import { useScopedMedia } from '../services/scopedMedia'
const props = withDefaults(defineProps<{ source?: string; fit?: 'aspectFill' | 'aspectFit' }>(), { fit: 'aspectFill' })
const url = useScopedMedia(() => props.source)
const failed = ref(false)
watch(url, () => { failed.value = false })
</script>

<template>
  <view class="scoped-photo">
    <image v-if="url && !failed" class="photo" :src="url" :mode="fit" @error="failed = true" />
    <AppIcon v-else name="market" size="lg" muted />
  </view>
</template>

<style scoped>
.scoped-photo { display: flex; width: 100%; height: 100%; align-items: center; justify-content: center; }
.photo { display: block; width: 100%; height: 100%; }
</style>
