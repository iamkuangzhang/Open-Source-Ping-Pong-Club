<script setup lang="ts">
import { isCalendarDate, isClockTime } from '../utils/beijingTime'
// #ifdef H5
import H5DateInput from './H5DateInput'
// #endif

defineProps<{ label: string; date: string; time: string; disabled?: boolean; error?: string }>()
const emit = defineEmits<{ 'update:date': [value: string]; 'update:time': [value: string] }>()

// #ifndef H5
function pickDate(event: { detail: { value: unknown } }) {
  const value = event.detail.value
  emit('update:date', isCalendarDate(value) ? value : '')
}
// #endif

function pickTime(event: { detail: { value: unknown } }) {
  const value = event.detail.value
  emit('update:time', isClockTime(value) ? value : '')
}
</script>

<template>
  <view class="date-time-field">
    <text class="field-label">{{ label }}（北京时间）</text>
    <view class="grid-two">
      <!-- #ifdef H5 -->
      <H5DateInput class="select-field native-date-picker" :label="`${label}日期`"
        :value="date" :disabled="disabled" @select="emit('update:date', $event)" />
      <!-- #endif -->
      <!-- #ifndef H5 -->
      <picker class="date-picker" mode="date" fields="day" :value="date" :disabled="disabled" @change="pickDate">
        <view class="select-field" :aria-label="`${label}日期`">{{ date || '请选择日期' }}</view>
      </picker>
      <!-- #endif -->
      <picker class="time-picker" mode="time" :value="time" :disabled="disabled" @change="pickTime">
        <view class="select-field" :aria-label="`${label}时刻`">{{ time || '请选择时间' }}</view>
      </picker>
    </view>
    <text v-if="!date || !time || error" class="date-time-error" role="alert">{{ !date ? '请选择完整、有效的日期。' : !time ? '请选择有效的时间。' : error }}</text>
  </view>
</template>

<style scoped>
.native-date-picker { min-width: 0; font: inherit; }
.native-date-picker:focus-visible { outline: 2px solid #28604d; outline-offset: 1px; }
.date-time-error { display: block; margin-top: .4rem; color: #a53c36; font-size: .875rem; line-height: 1.5; }
</style>
