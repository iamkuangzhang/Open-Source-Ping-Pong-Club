<script setup lang="ts">
import LoadingState from './LoadingState.vue'
import ErrorState from './ErrorState.vue'
defineProps<{ error?: string }>()
defineEmits<{ retry: [] }>()
</script>
<template>
  <view class="app-shell no-tabs">
    <ErrorState v-if="error" title="暂时无法确认组织身份" :description="error" @retry="$emit('retry')" />
    <LoadingState v-else text="正在确认登录与组织身份" variant="inline" />
  </view>
</template>
