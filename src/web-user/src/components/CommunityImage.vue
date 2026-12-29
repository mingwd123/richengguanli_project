<script setup lang="ts">
import { onUnmounted, ref, watch } from 'vue'
import { apiDownload } from '../api/http'
import { useCommunityClient } from '../stores/communityClient'

const props = defineProps<{ id: number; revision: number; index?: number }>()
const app = useCommunityClient()
const src = ref('')
const failed = ref(false)
const expanded = ref(false)
const viewer=ref<HTMLButtonElement>()
watch(viewer, button=>button?.focus())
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
    const blob = await apiDownload('/community/posts/' + props.id + (props.index == null ? '/image' : '/photos/' + props.index), app.token)
    if (current === version) src.value = URL.createObjectURL(blob)
  } catch { if (current === version) failed.value = true }
}
watch(() => [props.id, props.revision, props.index, app.profile?.id], load, { immediate: true })
onUnmounted(() => { version++; release() })
</script>

<template>
  <button v-if="failed" type="button" @click="load">图片加载失败，点击重试</button>
  <template v-else-if="src">
    <button type="button" class="post-image" :aria-expanded="expanded" @click="expanded=true">
      <img :src="src" alt="帖子配图，点击查看完整尺寸" />
    </button>
    <Teleport to="body">
      <button v-if="expanded" ref="viewer" class="post-image zoom" type="button" aria-label="关闭大图" @click="expanded=false" @keydown.esc="expanded=false">
        <img :src="src" class="expanded" alt="帖子配图" />
      </button>
    </Teleport>
  </template>
</template>

<style scoped>
.post-image { justify-self:start; max-width:100%; padding:0; border:none; border-radius:12px; overflow:hidden }
.post-image img { display:block; max-height:320px; max-width:100%; object-fit:contain; cursor:zoom-in }
.post-image img.expanded { max-height:88vh; max-width:92vw; object-fit:contain; cursor:zoom-out }
.post-image.zoom { display:grid; place-items:center; padding:0; position:fixed; inset:0; width:100%; height:100%; z-index:5000; background:#051813de; border-radius:0 }
</style>
