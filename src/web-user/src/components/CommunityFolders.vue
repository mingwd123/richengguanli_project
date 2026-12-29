<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { FolderOpen, FolderPlus, Pencil, Trash2, Check } from 'lucide-vue-next'
import { useCommunityClient } from '../stores/communityClient'
import type { CommunityPost, Folder } from '../stores/community'

const props=defineProps<{post?:CommunityPost;selected?:number;folders?:Folder[]}>()
const emit=defineEmits<{select:[id:number|undefined];move:[id:number];close:[]}>()
const app=useCommunityClient()
const local=ref<Folder[]>([])
const list=computed(()=>props.post?local.value:props.folders??[])
const active=computed(()=>props.post?props.post.folderId??0:props.selected)
const chosen=computed(()=>list.value.find(f=>f.id===active.value))
const total=computed(()=>list.value.reduce((n,f)=>n+f.count,0))
const mode=ref<'create'|'rename'|'delete'|''>('')
const name=ref(''),error=ref('')
const busy=ref(false)
function edit(action:typeof mode.value){
  mode.value=action
  name.value=action==='rename'?chosen.value?.name??'':''
  error.value=''
}
async function run(action:()=>Promise<void>){
  if(busy.value)return
  busy.value=true
  error.value=''
  try{await action()}
  catch(e){error.value=e instanceof Error?e.message:'收藏夹操作失败'}
  finally{busy.value=false}
}
onMounted(()=>{
  if(props.post)void run(async()=>{local.value=await app.request<Folder[]>('/community/folders')})
})
async function choose(id?:number){
  if(props.post && id!==undefined){
    if(id!==active.value)await app.request('/community/posts/'+props.post.id+'/folder/'+id,{method:'PUT'})
    emit('move',id)
  }else emit('select',id)
  edit('')
}
function save(){
  return run(async()=>{
    if(mode.value==='delete'){
      await app.request('/community/folders/'+active.value,{method:'DELETE'})
      await choose(0)
    }else{
      const create=mode.value==='create'
      const id=await app.request<number>('/community/folders'+(create?'':'/'+active.value),{
        method:create?'POST':'PUT',body:JSON.stringify({name:name.value})
      })
      if(props.post)local.value.push({id,name:name.value,count:0})
      edit('')
      await choose(id)
    }
  })
}
</script>

<template>
  <section class="folder-panel" :aria-label="post?'移动收藏':'我的收藏夹'">
    <div class="row">
      <strong><FolderOpen :size="16"/>{{post?'移动到收藏夹':'我的收藏'}}</strong>
      <button v-if="post" class="plain-button publish" :disabled="busy" @click="emit('close')">完成</button>
      <small v-else class="publish">仅自己可见</small>
    </div>
    <div class="folder-chips">
      <button v-if="!post" :aria-pressed="active===undefined" :disabled="busy" @click="choose()">全部 {{total}}</button>
      <button v-for="f in list" :key="f.id" :aria-pressed="active===f.id" :disabled="busy" @click="run(()=>choose(f.id))">
        <Check v-if="active===f.id" :size="14"/>{{f.name}} {{f.count}}
      </button>
      <button :disabled="busy" @click="edit('create')"><FolderPlus :size="15"/>新建收藏夹</button>
    </div>
    <div v-if="!post&&chosen?.id&&!mode" class="row">
      <button class="plain-button" @click="edit('rename')"><Pencil :size="14"/>重命名</button>
      <button class="plain-button" @click="edit('delete')"><Trash2 :size="14"/>删除收藏夹</button>
    </div>
    <form v-if="mode" class="row" @submit.prevent="save">
      <p v-if="mode==='delete'">删除「{{chosen?.name}}」后，里面的帖子会移至「未分类」，不会取消收藏。</p>
      <input v-else v-model.trim="name" aria-label="收藏夹名称" placeholder="收藏夹名称，最多 24 字" maxlength="24" required/>
      <button type="button" :disabled="busy" @click="edit('')">取消</button>
      <button class="primary" :disabled="busy||(!name&&mode!=='delete')">{{mode==='delete'?'确认删除':post?'创建并移入':'保存'}}</button>
    </form>
    <small v-if="error" role="alert">{{error}}</small>
  </section>
</template>

<style scoped>
.folder-panel{display:grid;gap:12px;padding:14px;border-radius:14px;background:var(--surface-muted);grid-template-columns:minmax(0,1fr)}
.folder-panel strong,.folder-chips{display:flex;align-items:center;gap:7px;flex-wrap:wrap}
.folder-panel small{color:var(--muted-strong)}
.community .folder-panel button{font-size:13px;min-height:36px;padding:7px 10px;max-width:100%;white-space:normal;overflow-wrap:anywhere}
.community .folder-chips button{border-radius:18px}
.community .folder-chips [aria-pressed=true]{color:var(--primary);background:var(--primary-soft);border-color:var(--primary);font-weight:700}
.folder-panel input{flex:1 1 170px;min-width:0}
.folder-panel p{width:100%;margin:0;line-height:1.7}
@container(max-width:540px){
  .community .folder-panel form input{flex:1 0 100%;width:100%;box-sizing:border-box}
  .community .folder-panel form button{flex:1}
}
.folder-panel [role=alert]{color:var(--danger,#bd4040)}
</style>
