import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'

export default defineConfig({
  base: process.env.VITE_BASE_PATH || '/',
  plugins: [vue()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
    },
  },
  server: {
    fs: { allow: [path.resolve(__dirname), path.resolve(__dirname, '../web-user/src/ui-foundations.css'),path.resolve(__dirname, '../web-user/image')] },
    port: 5174,
    host: true,
  },
})
