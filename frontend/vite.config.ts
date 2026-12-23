import { defineConfig, type Plugin } from 'vite'
import uni from '@dcloudio/vite-plugin-uni'

function h5SlotFlagCompatibility(): Plugin {
  return {
    name: 'pingpong:h5-slot-flag-compatibility',
    enforce: 'pre',
    transform(source, id) {
      if (!id.replace(/\\/g, '/').split('?')[0].endsWith('/@dcloudio/uni-h5-vue/dist/vue.runtime.esm.js')) return
      // This runtime marks the compiled slot flag read-only in initSlots, but
      // updateSlots later copies a new flag into the same object with Object.assign.
      // Keep it non-enumerable as before, while allowing that normal update.
      const definition = 'def(children, "_", type);'
      if (!source.includes(definition) || !source.includes('extend(slots, children);')) return
      return {
        code: source.replace(definition, 'Object.defineProperty(children, "_", { configurable: true, writable: true, value: type });'),
        map: null,
      }
    },
  }
}

export default defineConfig({
  plugins: [h5SlotFlagCompatibility(), uni()],
  css: {
    preprocessorOptions: {
      scss: { api: 'modern-compiler', silenceDeprecations: ['legacy-js-api'] }
    }
  },
  server: {
    proxy: {
      '/api': {
        target: process.env.PINGPONG_H5_PROXY_TARGET || 'http://127.0.0.1:8080',
        changeOrigin: true
      }
    }
  }
})
