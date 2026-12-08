<template>
  <view class="bottom-wrap"><view class="bottom-inner"><slot /></view></view>
</template>

<style scoped>
.bottom-wrap {
  position: fixed;
  right: 0;
  bottom: 0;
  left: 0;
  z-index: 25;
  box-sizing: border-box;
  max-width: 30rem;
  margin: 0 auto;
  padding: .75rem 1rem calc(.75rem + env(safe-area-inset-bottom));
  background: #fff;
  border-top: 1px solid #e7e9e7;
}
.bottom-inner { display: flex; width: 100%; gap: .75rem; }
.bottom-inner :deep(.btn) { flex: 1; }
</style>
