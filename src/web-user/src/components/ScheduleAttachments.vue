<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { Download, Image as Picture, FileText, Paperclip, X } from 'lucide-vue-next'
import { useAppStore } from '../stores/app'
import { fileSize } from '../utils/attachments'

type Info = {id:number; name:string; size:number; mime:string}
const props = defineProps<{scheduleId:number}>()
const store = useAppStore()
const path = '/schedules/' + props.scheduleId + '/attachments'
const items = ref<Info[]>([])
const busy = ref<number>()
const failed = ref(false)
const preview = ref<HTMLDialogElement>()
const image = ref('')
const caption = ref('')
let disposed = false
function clear() {
  if (image.value) URL.revokeObjectURL(image.value)
  image.value = ''
}
async function load() {
  failed.value = false
  try { items.value = await store.request<Info[]>(path) }
  catch { failed.value = true }
}
async function open(file:Info, show=false) {
  if (busy.value != null) return
  busy.value = file.id
  try {
    const data = await store.request<Blob>(path + '/' + file.id)
    if (disposed) return
    if (show) {
      clear()
      caption.value = file.name
      image.value = URL.createObjectURL(data.slice(0,data.size,file.mime))
      preview.value?.showModal()
    } else {
      const link = document.createElement('a')
      link.href = URL.createObjectURL(data)
      link.download = file.name
      link.click()
      window.setTimeout(() => URL.revokeObjectURL(link.href),30000)
    }
  } catch (e) { store.notify(e instanceof Error ? e.message : '附件加载失败') }
  finally { busy.value = undefined }
}
onMounted(load)
onUnmounted(() => { disposed = true; clear() })
</script>

<template>
  <section v-if="failed || items.length" class="resources">
    <h3><Paperclip :size="16"/>附件与图片</h3>
    <button v-if="failed" type="button" @click="load">附件加载失败，点击重试</button>
    <div v-for="file in items" :key="file.id" class="resource">
      <FileText v-if="!file.mime.startsWith('image/')" :size="18"/>
      <Picture v-else :size="18"/>
      <span>{{ file.name }} <small>{{ fileSize(file.size) }}</small></span>
      <button v-if="file.mime.startsWith('image/')" type="button" :disabled="busy!=null" @click="open(file,true)">预览</button>
      <button type="button" :disabled="busy!=null" @click="open(file)"><Download :size="15"/>下载</button>
    </div>
    <dialog ref="preview" @close="clear" @click.self="preview?.close()">
      <header>{{ caption }}<button type="button" aria-label="关闭预览" @click="preview?.close()"><X :size="18"/></button></header>
      <img v-if="image" :src="image" :alt="caption"/>
    </dialog>
  </section>
</template>

<style scoped>
.resources {margin:18px 0;padding:14px;border-radius:12px;background:var(--surface-muted);border:1px solid var(--border-soft)}
.resource,h3,button,header {display:flex;align-items:center;gap:8px}
h3 {margin:0 0 8px;font-size:15px}
.resource {padding:6px 0;font-size:14px;flex-wrap:wrap}
.resource span {flex:1;min-width:80px;overflow-wrap:anywhere}
.resource small {color:var(--muted);white-space:nowrap}
.resource button {font-size:13px;padding:6px 10px;color:var(--primary)}
dialog {max-width:92vw;max-height:90vh;background:var(--surface);color:var(--text);border:none;border-radius:16px}
dialog::backdrop {background:#10212699}
header {justify-content:space-between;overflow-wrap:anywhere}
img {display:block;margin:10px auto;max-width:100%;max-height:74vh;object-fit:contain}
</style>
