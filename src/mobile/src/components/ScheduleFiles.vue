<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { fileError, fileSize, formats } from '@web/utils/attachments'

type Info = {id:number;name:string;mime:string;size:number}
const props = defineProps<{id?:number; recurring?:boolean; disabled?:boolean; readonly?:boolean}>()
const emit = defineEmits<{busy:[value:boolean]}>()
const pending = defineModel<File[]>({default:()=>[]})
const auth = useAuthStore()
const items = ref<Info[]>([])
const count = computed(()=>pending.value.length+items.value.length)
const busy = ref(false)
const failed = ref(false)
const note = ref('')
const camera = ref<HTMLInputElement>()
const gallery = ref<HTMLInputElement>()
const file = ref<HTMLInputElement>()
const picker = ref<HTMLDialogElement>()
const viewer = ref<HTMLDialogElement>()
const active = ref<Info>()
const preview = ref('')
const scale = ref(1)
let disposed = false
const path = '/schedules/'+props.id+'/attachments'
const images = computed(()=>items.value.filter(i=>i.mime.startsWith('image/')))
const thumbnails = new Map<File,string>()
watch(pending, list=>{
  for (const [key,url] of thumbnails) if (!list.includes(key)) { URL.revokeObjectURL(url); thumbnails.delete(key) }
  for (const f of list) if (!thumbnails.has(f) && /\.(png|jpe?g|webp)$/i.test(f.name)) thumbnails.set(f,URL.createObjectURL(f))
},{immediate:true,flush:'sync'})
function clear(){
  if(preview.value) URL.revokeObjectURL(preview.value)
  preview.value=''
  scale.value=1
}
onUnmounted(()=>{disposed=true;clear();thumbnails.forEach(url=>URL.revokeObjectURL(url))})
function lock(value:boolean) { busy.value=value; emit('busy',value) }
async function load(){
  if(!props.id)return
  lock(true)
  try {
    items.value=await auth.authedRequest<Info[]>(path)
    failed.value=false
  } catch {failed.value=true}
  finally {lock(false)}
}
onMounted(load)
async function upload(f:File){
  if(busy.value || !props.id)return
  const data=new FormData()
  data.append('files',f)
  lock(true)
  note.value=''
  try {
    items.value=await auth.authedRequest<Info[]>(path,{method:'POST',body:data})
    pending.value=pending.value.filter(x=>x!==f)
  } catch(e:any) {note.value=e.message||'上传失败，可单独重试'}
  finally{lock(false)}
}
async function select(input?:HTMLInputElement){
  const picked=Array.from(input?.files||[])
  if(input)input.value=''
  if(busy.value||props.disabled)return
  note.value=''
  const errors:string[]=[]
  const accepted:File[]=[]
  for(const f of picked){
    const message=fileError(f,[...items.value,...pending.value])
    if(message) errors.push(f.name+' · '+message)
    else {pending.value=[...pending.value,f]; accepted.push(f)}
  }
  if(props.id) for(const f of accepted){
    if(disposed)break
    await upload(f)
    if(note.value) errors.push(f.name+' · '+note.value)
  }
  note.value=errors.join('；')
}
async function remove(item:Info){
  if(busy.value || !confirm('确定删除'+(props.recurring?'整个重复系列的':'')+'附件「'+item.name+'」？'))return
  lock(true)
  note.value=''
  try{
    await auth.authedRequest(path+'/'+item.id,{method:'DELETE'})
    items.value=items.value.filter(i=>i.id!==item.id)
  }catch(e:any){note.value=e.message||'删除失败'}
  finally{lock(false)}
}
async function open(item:Info,download=false){
  if(busy.value)return
  lock(true)
  note.value=''
  try{
    const data=await auth.authedRequest<Blob>(path+'/'+item.id)
    if(disposed)return
    if(download){
      const a=document.createElement('a')
      a.href=URL.createObjectURL(data)
      a.download=item.name
      a.click()
      window.setTimeout(()=>URL.revokeObjectURL(a.href),30000)
    }else{
      clear()
      active.value=item
      preview.value=URL.createObjectURL(data.slice(0,data.size,item.mime))
      if(!viewer.value?.open)viewer.value?.showModal()
    }
  }catch(e:any){note.value=e.message||'读取失败，请重试'}
  finally{lock(false)}
}
function step(dir:number){
  const list=images.value
  const index=list.findIndex(i=>i.id===active.value?.id)
  if(index>=0&&list.length>1)void open(list[(index+dir+list.length)%list.length])
}
let first=0,top=0,distance=0,base=1
const gap=(e:TouchEvent)=>Math.hypot(e.touches[1].clientX-e.touches[0].clientX,e.touches[1].clientY-e.touches[0].clientY)
function begin(e:TouchEvent){
  first=e.touches[0].clientX;top=e.touches[0].clientY
  distance=e.touches.length===2?gap(e):0
  base=scale.value
}
function zoom(e:TouchEvent){
  if(e.touches.length===2&&distance){
    e.preventDefault()
    scale.value=Math.min(4,Math.max(1,base*gap(e)/distance))
  }
}
function end(e:TouchEvent){
  const dx=e.changedTouches[0].clientX-first
  if(!distance&&scale.value===1&&Math.abs(dx)>50&&Math.abs(dx)>Math.abs(e.changedTouches[0].clientY-top))step(dx<0?1:-1)
}
</script>

<template>
  <section class="files card">
    <header><strong>附件与图片</strong><small>{{count}} / 5</small>
      <button v-if="!readonly" type="button" :disabled="failed||busy||disabled||count>=5" @click="picker?.showModal()">＋ 添加</button>
    </header>
    <button v-if="failed" type="button" @click="load">附件读取失败，点击重试</button>
    <small v-else-if="!readonly">单个不超过 5 MB，共 10 MB。{{id?'附件变动立即保存。':''}}{{recurring?'整个重复系列共用。':''}}</small>
    <small v-else-if="!count&&!busy">暂无附件</small>
    <div v-for="item in items" :key="item.id" class="line">
      <span>{{item.name}}<small>{{fileSize(item.size)}}</small></span>
      <button v-if="item.mime.startsWith('image/')||item.mime==='application/pdf'" type="button" :disabled="busy" @click="open(item)">预览</button>
      <button type="button" :disabled="busy" @click="open(item,true)">下载</button>
      <button v-if="!readonly" type="button" class="remove" :disabled="busy||disabled" @click="remove(item)">删除</button>
    </div>
    <div v-for="(f,i) in pending" :key="i" class="line">
      <img v-if="thumbnails.has(f)" :src="thumbnails.get(f)" alt="" />
      <span>{{f.name}}<small>{{fileSize(f.size)}} · {{id?'未上传':'随日程保存'}}</small></span>
      <button v-if="id" type="button" :disabled="busy||disabled" @click="upload(f)">重试</button>
      <button type="button" :disabled="busy||disabled" class="remove" @click="pending=pending.filter(x=>x!==f);note=''">移除</button>
    </div>
    <small v-if="busy" role="status">正在处理附件…</small>
    <small v-if="note" role="alert">{{note}}</small>
    <input ref="camera" type="file" accept="image/*" capture="environment" hidden @change="select(camera)">
    <input ref="gallery" type="file" multiple accept="image/jpeg,image/png,image/webp" hidden @change="select(gallery)">
    <input ref="file" type="file" multiple :accept="formats.map(f=>'.'+f).join(',')" hidden @change="select(file)">
    <dialog ref="picker" aria-label="添加附件">
      <button type="button" @click="picker?.close();camera?.click()">拍照上传</button>
      <button type="button" @click="picker?.close();gallery?.click()">从相册选择</button>
      <button type="button" @click="picker?.close();file?.click()">从文件中选择</button>
      <small>JPG、PNG、WebP、PDF、Office、TXT、MD、CSV</small>
      <button type="button" @click="picker?.close()">取消</button>
    </dialog>
    <dialog ref="viewer" class="viewer" aria-label="附件预览" @close="clear">
      <header><span>{{active?.name}}</span><button type="button" @click="viewer?.close()">关闭</button></header>
      <template v-if="active && preview">
        <iframe v-if="active.mime==='application/pdf'" :src="preview" title="PDF 预览"/>
        <div v-else class="picture" @touchstart.passive="begin" @touchmove="zoom" @touchend="end">
          <img :src="preview" :alt="active.name" :style="{width:scale*100+'%',height:scale*100+'%'}" />
        </div>
        <footer>
          <template v-if="active.mime.startsWith('image/')">
            <button v-if="images.length>1" type="button" @click="step(-1)">上一张</button>
            <button type="button" @click="scale=scale===1?2:1">{{scale===1?'放大':'还原'}}</button>
            <button v-if="images.length>1" type="button" @click="step(1)">下一张</button>
          </template>
          <small v-else>无法预览时可下载查看</small>
          <button type="button" @click="open(active,true)">下载</button>
        </footer>
        <small v-if="note">{{note}}</small>
      </template>
    </dialog>
  </section>
</template>
<style scoped>
.files {display:grid;gap:6px;min-width:0;border-radius:18px}
header,.line,footer {display:flex;align-items:center;gap:8px}
header strong,.line span,.viewer span {flex:1;min-width:0;overflow-wrap:anywhere}
button {padding:0 4px;border:none;background:none;color:var(--brand-strong);min-height:40px;font-size:14px;font-weight:600}
header button {background:var(--mist);border-radius:12px;padding:0 12px}
small {display:block;color:var(--text-secondary);line-height:1.55;font-size:12px;overflow-wrap:anywhere}
.line {padding-top:8px;border-top:1px solid var(--border);font-size:14px}
.line img {height:42px;width:42px;object-fit:cover;border-radius:10px}
.remove,[role=alert] {color:var(--danger)}
dialog {background:var(--card);color:var(--text);border:0;border-radius:24px 24px 0 0;padding:12px 16px calc(14px + var(--safe-bottom));inset:auto 0 0;margin:0 auto;width:min(100%,540px);max-width:none;text-align:center}
dialog::backdrop {background:#10252485}
dialog>button {display:block;width:100%;min-height:52px;font-size:16px}
.viewer {height:100dvh;width:100%;max-height:none;border-radius:0;overflow:hidden;padding-top:calc(12px + var(--safe-top))}
.viewer[open] {display:flex;flex-direction:column;gap:12px}
.picture,iframe {min-height:0;flex:1;width:100%;border:0;overflow:auto;touch-action:pan-x pan-y}
.picture img {display:block;max-width:none;object-fit:contain}
footer {justify-content:space-around}
</style>
