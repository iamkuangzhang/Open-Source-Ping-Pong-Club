<script setup lang="ts">
import { onLaunch } from '@dcloudio/uni-app'
import { useAppStore } from './stores/app'
import './styles/main.scss'

// A bookmarked page may make authenticated requests before any tab has mounted.
const store = useAppStore()
onLaunch(() => store.initApi())
</script>

<style lang="scss">
page { background: #f5f6f4; }
</style>
