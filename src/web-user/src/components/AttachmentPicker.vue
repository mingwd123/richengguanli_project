<script setup lang="ts">
import { ref, watch, onUnmounted } from 'vue'
import { FileText, Paperclip, UploadCloud, X } from 'lucide-vue-next'
import { fileError, fileSize, formats } from '../utils/attachments'

const files = defineModel<File[]>({required:true})
const props = defineProps<{disabled:boolean; recurring:boolean}>()
const input = ref<HTMLInputElement>()
const dragging = ref(false)
const error = ref('')
const thumbs = new Map<File,string>()
watch(files, list => {
  for (const [file,url] of thumbs) {
    if (!list.includes(file)) { URL.revokeObjectURL(url); thumbs.delete(file) }
  }
  for (const file of list) {
    if (!thumbs.has(file) && /[.](png|jpe?g|webp)$/i.test(file.name)) thumbs.set(file,URL.createObjectURL(file))
  }
}, {immediate:true})
onUnmounted(() => thumbs.forEach(url => URL.revokeObjectURL(url)))

function paste(event: ClipboardEvent) {
  const files = event.clipboardData?.files
  if (files?.length && !props.disabled) {
    event.preventDefault()
    add(files)
  }
}

function add(list?: FileList | null) {
  dragging.value = false
  if (props.disabled || !list?.length) return
  const next = [...files.value]
  const errors: string[] = []
  for (const file of Array.from(list)) {
    const reason = fileError(file,next)
    if (reason) errors.push(file.name + ' · ' + reason)
    else next.push(file)
  }
  files.value = next
  error.value = errors.join('，')
  if (input.value) input.value.value = ''
}
</script>

<template>
  <section class="attachments" aria-label="附件与图片" @paste="paste">
    <header><Paperclip :size="16"/><strong>附件与图片</strong><small>可选</small><span>{{ files.length }} / 5</span></header>
    <input ref="input" hidden type="file" multiple :accept="formats.map(ext=>'.'+ext).join(',')" @change="add(input?.files)"/>
    <button class="drop" type="button" :disabled="disabled" :class="{dragging}" @click="input?.click()"
      @dragover.prevent="dragging=true" @dragleave="dragging=false" @drop.prevent="add($event.dataTransfer?.files)">
      <UploadCloud :size="24"/>
      <span><b>选择文件</b> 或拖放到这里 · 聚焦后可粘贴截图</span>
      <small>JPG、PNG、WebP、PDF、Office、TXT、MD、CSV · 单个 5 MB，合计 10 MB</small>
    </button>
    <p v-if="error" role="alert">{{ error }}</p>
    <div v-for="(file,i) in files" :key="i" class="file">
      <img v-if="thumbs.has(file)" :src="thumbs.get(file)" alt="图片预览"/>
      <FileText v-else :size="22"/>
      <span :title="file.name">{{ file.name }}</span><small>{{ fileSize(file.size) }}</small>
      <button type="button" :disabled="disabled" :aria-label="'移除 '+file.name" @click="files=files.filter(f=>f!==file);error=''"><X :size="16"/></button>
    </div>
    <small v-if="files.length">保存后可在日程详情查看和下载。{{ recurring ? '同一重复系列共用附件。' : '' }}</small>
  </section>
</template>

<style scoped>
.attachments {display:grid;gap:10px;grid-template-columns:minmax(0,1fr);font-size:13px;color:var(--muted-strong)}
header,.file {display:flex;gap:8px;align-items:center}
header span {margin-left:auto}
small,header span {font-size:12px;color:var(--muted);font-weight:400}
.drop {display:flex;align-items:center;flex-direction:column;justify-content:center;gap:6px;padding:16px;border:1px dashed var(--border-strong);border-radius:12px;background:var(--surface-soft);color:inherit;font-size:14px;font-weight:400;line-height:1.5;white-space:normal}
.drop>* {pointer-events:none}
.drop.dragging,.drop:hover {background:var(--primary-soft);border-color:var(--primary)}
svg,.drop b {color:var(--primary)}
.file {padding:6px 10px;border-radius:10px;border:1px solid var(--border-soft)}
.file span {flex:1;text-overflow:ellipsis;overflow:hidden;white-space:nowrap}
.file img {width:40px;height:40px;object-fit:cover;border-radius:6px}
.file button {display:grid;place-items:center;width:34px;padding:0;border:0;background:none}
p {margin:0;color:var(--danger);overflow-wrap:anywhere}
</style>
