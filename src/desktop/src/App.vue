<script setup lang="ts">
import { onMounted } from 'vue'
import DesktopTitleBar from './components/DesktopTitleBar.vue'
import DesktopPreferences from './components/DesktopPreferences.vue'
import { useDesktopShell } from './stores/desktopShell'

const shell = useDesktopShell()
// 悬浮迷你待办是独立窗口：裸渲染，不初始化主窗口壳（避免窗口尺寸/自启等操作误伤小窗）
const isFloatingWindow = ['#/mini-todos','#/cat-pet'].includes(window.location.hash)

onMounted(() => {
  if (isFloatingWindow) return
  shell.initialize()
})
</script>

<template>
  <router-view v-if="isFloatingWindow" />
  <div v-else class="desktop-root">
    <DesktopTitleBar />
    <div class="desktop-viewport">
      <router-view />
    </div>
    <DesktopPreferences />
  </div>
</template>
