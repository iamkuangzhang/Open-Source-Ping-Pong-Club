<script setup lang="ts">
import { onLoad } from '@dcloudio/uni-app'
import { switchRoot } from '../../utils/ui'

onLoad(query => {
  const id = String(query?.id || '')
  if (!id) return switchRoot('/pages/community/index')
  uni.redirectTo({
    url: `/pages/forum/detail?id=${encodeURIComponent(id)}`,
    fail: () => switchRoot('/pages/community/index')
  })
})
</script>

<template>
  <view class="app-shell no-tabs" aria-live="polite">正在打开帖子</view>
</template>
