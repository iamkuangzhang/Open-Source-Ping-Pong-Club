import App from './App.vue'
import { createSSRApp } from 'vue'
import { createPinia } from 'pinia'
import { installOrganizationEntry } from './services/organizationEntry'

export function createApp() {
  const app = createSSRApp(App)
  app.use(createPinia())
  installOrganizationEntry()
  return { app }
}
