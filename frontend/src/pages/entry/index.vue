<script setup lang="ts">
import EntryCheck from '../../components/EntryCheck.vue'
import { useEntry } from '../../services/organizationEntry'
const { entryError, retryEntry } = useEntry()
</script>
<template>
  <EntryCheck :error="entryError" @retry="retryEntry" />
</template>
