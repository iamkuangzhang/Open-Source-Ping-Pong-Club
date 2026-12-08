<script setup lang="ts">
defineProps<{
  label: string
  active: boolean
  disabled?: boolean
}>()

defineEmits<{ select: [] }>()
</script>

<template>
  <!-- #ifdef H5 -->
  <!-- Native control: avoid uni-button's H5 slot update when the selection changes. -->
  <component :is="'button'" type="button" class="segment-item" :class="{ active }"
    :aria-pressed="active" :disabled="disabled" @click="$emit('select')">{{ label }}</component>
  <!-- #endif -->
  <!-- #ifndef H5 -->
  <button class="segment-item" :class="{ active }" :aria-pressed="active" :disabled="disabled"
    @click="$emit('select')">{{ label }}</button>
  <!-- #endif -->
</template>
