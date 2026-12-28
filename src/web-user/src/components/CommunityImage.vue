<script setup lang="ts">
import { onUnmounted, ref, watch } from 'vue'
import { apiDownload } from '../api/http'
import { useCommunityClient } from '../stores/communityClient'

const props = defineProps<{ id: number; revision: number }>()
const app = useCommunityClient()
const src = ref('')
const failed = ref(false)
const expanded = ref(false)
let version = 0
function release() {
  if (src.value) URL.revokeObjectURL(src.value)
  src.value = ''
}
async function load() {
  const current = ++version
  release()
  failed.value = false
  try {
    const blob = await apiDownload('/community/posts/' + props.id + '/image', app.token)
    if (current === version) src.value = URL.createObjectURL(blob)
  } catch { if (current === version) failed.value = true }
}
watch(() => [props.id, props.revision], load, { immediate: true })
onUnmounted(() => { version++; release() })
</script>

<template>
  <button v-if="failed" type="button" @click="load">图片加载失败，点击重试</button>
  <button v-else-if="src" type="button" class="post-image" :aria-expanded="expanded" @click="expanded = !expanded">
    <img :src="src" :class="{ expanded }" alt="帖子配图，点击切换完整尺寸" />
  </button>
</template>

<style scoped>
.post-image { justify-self:start; max-width:100%; padding:0; border:none; border-radius:12px; overflow:hidden }
.post-image img { display:block; max-height:320px; max-width:100%; object-fit:contain; cursor:zoom-in }
.post-image img.expanded { max-height:none; cursor:zoom-out }
</style>
