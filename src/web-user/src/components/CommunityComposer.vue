<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ImagePlus, Plus, Trash2 } from 'lucide-vue-next'
import CommunitySchedulePicker from './CommunitySchedulePicker.vue'
import { kinds, categories, useCommunityStore, type PlanItem, type CommunityPost } from '../stores/community'
import CommunityImage from './CommunityImage.vue'
import { useCommunityClient } from '../stores/communityClient'

const emit = defineEmits<{ cancel: []; published: [] }>()
const community = useCommunityStore()
const props = defineProps<{ post?: CommunityPost; draftKey: string; topic?:string; fromSchedule?:boolean }>()
const app = useCommunityClient()
const initial = props.post
const form = reactive({ kind:initial?.kind || (props.fromSchedule?'计划':'动态'), tags:initial?.topics?.join(' ') || props.topic || '', title: initial?.title || '', content: initial?.content || '', category: initial?.category || '', items: [] as PlanItem[] })
const saving = ref(false)
const error = ref('')
const images = ref<string[]>()
const reading = ref(false)
const draftStatus = ref('')
const preview = ref(false)
const draftKey = props.draftKey
if (!initial && draftKey) {
  try {
    const raw = localStorage.getItem(draftKey)
    if (raw) {
      const data = JSON.parse(raw)
      if (Array.isArray(data.items)) {
        Object.assign(form, { title: data.title, content: data.content, category: data.category, items: data.items, kind:data.kind || (data.items.length?'计划':'动态'), tags:data.tags||'' })
        draftStatus.value = '已恢复本机草稿'
      }
    }
  } catch { draftStatus.value = '无法读取本机草稿' }
}
watch(form, () => {
  if (initial || !draftKey) return
  try {
    localStorage.setItem(draftKey, JSON.stringify(form))
    draftStatus.value = '文字与计划已自动保存在本机，图片需重新选择'
  } catch { draftStatus.value = '本机保存失败，请在离开前备份内容' }
})
function discard() {
  if (draftKey) {
    try { localStorage.removeItem(draftKey) } catch { error.value = '无法删除本机草稿'; return }
  }
  emit('cancel')
}
function readPhoto(file:File) {
  return new Promise<string>((resolve,reject)=>{
    const reader=new FileReader()
    reader.onload=()=>resolve(String(reader.result))
    reader.onerror=()=>reject(new Error('无法读取图片'))
    reader.readAsDataURL(file)
  })
}
async function chooseImage(event:Event) {
  const input=event.target as HTMLInputElement
  const files=Array.from(input.files||[])
  input.value=''
  if(!files.length || reading.value) return
  error.value=''
  const photos=images.value||[]
  if(photos.length+files.length>9 || files.some(f=>!['image/jpeg','image/png'].includes(f.type)||f.size>3*1024*1024)) {
    error.value='最多 9 张 JPG 或 PNG 图片，单张最大 3 MB'
    return
  }
  reading.value=true
  try {
    const next=[...photos,...await Promise.all(files.map(readPhoto))]
    if(next.reduce((n,p)=>n+p.split(',')[1].length,0)>12*1024*1024) error.value='图片合计超过 9 MB，请减少图片或压缩后重试'
    else images.value=next
  } catch {error.value='读取图片失败'}
  finally {reading.value=false}
}
function move(i:number,delta:number) {
  const list=images.value
  if(list) list.splice(i+delta,0,...list.splice(i,1))
}
const topics=computed(()=>Array.from(new Set(form.tags.split(/[#,，\s]+/).filter(Boolean))))
function incorporate(rows:PlanItem[]) {
  form.kind='计划'
  form.items.push(...rows)
}
function validate() {
  error.value=''
  if(topics.value.length>3||topics.value.some(t=>t.length>24||!/^[\p{L}\p{N}_-]+$/u.test(t)))
    error.value='最多 3 个话题，每个限 24 字，仅支持文字、数字、下划线和短横线'
  else if(!initial && form.kind==='计划'&&!form.items.length) error.value='请先从日程选择或手动添加计划事项'
  else if(form.items.some(it=>!it.title?.trim()||!it.time||!it.minutes||Number(it.time.slice(0,2))*60+Number(it.time.slice(3))+it.minutes>=1440))
    error.value='请为每项安排填写公开标题，并检查结束时间是否在当天内'
  return !error.value
}
const prompts:Record<string,string>={
  '动态':'有什么想分享的新鲜事？','计划':'这份计划适合谁？使用时要注意什么？',
  '打卡':'今天坚持了什么？写下进展和下一个小目标。','复盘':'哪些安排很顺利？明天想调整什么？',
  '经验':'遇到了什么问题？哪些做法真的有帮助？','问答':'描述你的困难和尝试过的方法，可以采纳有帮助的回答。',
  '猫猫日记':'今天和猫猫一起度过了怎样的一天？'
}
const summarizing=ref(false)
async function recap(){
  summarizing.value=true
  error.value=''
  try {
    const {fatigue:f}=await app.request<{fatigue?:{trackingEnabled:boolean;completedCount:number;pendingCount:number}}>('/home/today')
    if(!f?.trackingEnabled){error.value='今日统计未开启，可以手动填写复盘。';return}
    const line='今天完成了 '+f.completedCount+' 项个人工作，还有 '+f.pendingCount+' 项待处理。'
    if(!form.content.includes(line))form.content=[form.content,line].filter(Boolean).join('\n')
    form.title ||= '我的今日复盘'
    form.category ||= '生活日常'
  }catch(e){error.value=e instanceof Error?e.message:'读取今日统计失败'}
  finally{summarizing.value=false}
}
function togglePreview() {
  if(preview.value || validate()) preview.value=!preview.value
}

function add() {
  form.kind='计划'
  form.items.push({ title: '', day: form.items[form.items.length - 1]?.day || 1, time: '19:30', minutes: 30, level: 3 })
}
async function publish() {
  if (saving.value || reading.value || !validate()) return
  if(!preview.value) { preview.value=true; return }
  error.value = ''
  saving.value = true
  try {
    const payload = { title: form.title, content: form.content, category: form.category, kind:form.kind, topics:topics.value, images:images.value?.map(p=>p.split(',')[1]) }
    if (initial) await community.posts('/' + initial.id, 'PUT', { ...payload, revision: initial.revision })
    else {
      await community.posts('', 'POST', { ...payload, items: form.items })
      try { if (draftKey) localStorage.removeItem(draftKey) } catch { app.notify('发布成功，本机草稿未清除') }
    }
    if (images.value?.length) app.notify('正文和计划已发布，配图通过审核后公开')
    emit('published')
  } catch (e) {
    error.value = e instanceof Error ? e.message : '发布失败'
  } finally { saving.value = false }
}
</script>

<template>
  <form class="community-card composer" @submit.prevent="publish">
    <div class="row"><h2>{{ initial ? '编辑帖子' : '发布到社区' }}</h2><span class="tag">所有登录用户可见</span></div>
    <p class="hint">请检查正文和计划，避免填写联系方式、团队信息或私人日程。其他人可独立保存计划副本。</p>
    <fieldset :disabled="saving || summarizing">
      <template v-if="!preview">
      <div class="kinds" aria-label="帖子类型">
        <button v-for="k in kinds" :key="k" type="button" :aria-pressed="form.kind===k"
          :disabled="(form.items.length||initial?.items.length)?k!=='计划':!!initial&&k==='计划'"
          @click="form.kind=k">{{k}}</button>
      </div>
      <div class="row" v-if="form.kind==='复盘'">
        <button type="button" @click="recap" :disabled="summarizing">填入今日汇总</button>
        <small>只填入完成和待处理数量，可在发布前修改。</small>
      </div>
      <input v-model.trim="form.title" maxlength="80" required placeholder="标题" aria-label="标题" />
      <select v-model="form.category" required aria-label="分类">
        <option value="" disabled>选择分类</option><option v-for="c in categories" :key="c">{{ c }}</option>
      </select>
      <input v-model="form.tags" maxlength="80" placeholder="#话题  最多 3 个，用空格分隔" aria-label="话题" />
      <textarea v-model.trim="form.content" required maxlength="5000" rows="5" aria-label="正文" :placeholder="prompts[form.kind]" />
      </template>
      <template v-else>
        <strong class="hint">发布预览 · {{form.kind}} / {{form.category}}</strong>
        <h2>{{form.title}}</h2>
        <span v-if="topics.length" class="hint">{{topics.map(t=>'#'+t).join('　')}}</span>
        <p style="white-space:pre-wrap">{{ form.content }}</p>
        <p v-for="(item, i) in (initial?.items || form.items)" :key="i">第 {{ item.day }} 天 {{ item.time }}　{{ item.title }} · {{ item.minutes }} 分钟 · 疲劳 {{ item.level }} 级</p>
      </template>
      <div v-if="images?.length" class="photo-grid">
        <div v-for="(photo,i) in images" :key="i">
          <img :src="photo" :alt="'配图 '+(i+1)" />
          <div v-if="!preview" class="photo-actions">
            <button type="button" :disabled="!i" aria-label="前移" @click="move(i,-1)">←</button>
            <button type="button" :disabled="i===images.length-1" aria-label="后移" @click="move(i,1)">→</button>
            <button type="button" aria-label="删除图片" @click="images.splice(i,1)">×</button>
          </div>
        </div>
      </div>
      <CommunityImage v-else-if="initial?.hasImage && !images" :id="initial.id" :revision="initial.revision" />
      <div v-if="!preview" class="row">
        <label class="image-button"><ImagePlus :size="16" /> {{initial?.hasImage&&!images?'替换整组配图':'添加图片'}}（{{images?.length??initial?.imageCount??0}}/9）
          <input type="file" multiple :disabled="reading" accept="image/png,image/jpeg" @change="chooseImage" />
        </label>
        <button v-if="images?.length || (initial?.hasImage && !images)" type="button" @click="images=[]">移除全部图片</button>
        <small class="hint">JPG / PNG，单张 3 MB，合计 9 MB。整组审核后公开。</small>
      </div>
      <p v-if="initial?.items.length && !preview" class="hint">原计划的 {{ initial.items.length }} 项安排保持不变。需要修改计划时请另发新帖。</p>
      <template v-if="!initial && !preview">
      <CommunitySchedulePicker :remaining="28-form.items.length" :start-open="!!fromSchedule" @add="incorporate"/>
      <div v-for="(item, i) in form.items" :key="i" class="plan-row">
        <input v-model.trim="item.title" class="item-title" maxlength="80" placeholder="公开标题（请勿填写隐私）" aria-label="计划事项" required />
        <label>天数<select v-model.number="item.day"><option v-for="d in 7" :key="d" :value="d">第 {{ d }} 天</option></select></label>
        <label>开始<input v-model="item.time" type="time" required /></label>
        <label>分钟<input v-model.number="item.minutes" type="number" min="1" max="1439" required /></label>
        <label>疲劳度<select v-model.number="item.level"><option v-for="n in 5" :key="n" :value="n">{{ n }} 级</option></select></label>
        <button type="button" aria-label="移除事项" @click="form.items.splice(i, 1)"><Trash2 :size="16" /></button>
      </div>
      <div class="row">
        <button type="button" :disabled="form.items.length >= 28" @click="add"><Plus :size="15" /> 添加计划事项</button>
        <span class="hint">可选，最多 7 天 28 项，每项需在当天结束</span>
      </div>
      </template>
      <small v-if="draftStatus">{{ draftStatus }}</small>
      <p v-if="error" role="alert">{{ error }}</p>
      <div class="row end">
        <button v-if="!initial && draftStatus" type="button" class="plain-button" @click="discard">舍弃草稿</button>
        <button type="button" @click="emit('cancel')">{{ !initial && draftStatus ? '返回列表' : '取消' }}</button>
        <button v-if="preview" type="button" @click="togglePreview">继续编辑</button>
        <button class="primary" type="submit" :disabled="reading || summarizing || !form.title || !form.content || !form.category">{{ saving ? '提交中…' : !preview ? '预览' : initial ? '保存修改' : '确认发布' }}</button>
      </div>
    </fieldset>
  </form>
</template>

<style scoped>
.composer { max-width:820px; margin:auto }
.kinds {display:flex; gap:6px; flex-wrap:wrap}
.kinds button {font-size:14px; border-radius:20px}
.kinds button[aria-pressed=true] {background:var(--primary-soft);color:var(--primary);border-color:currentColor}
.photo-grid {display:grid;grid-template-columns:repeat(auto-fit,minmax(min(120px,100%),1fr));gap:10px}
.photo-grid img {width:100%;aspect-ratio:1;max-height:280px;object-fit:contain;background:var(--surface-muted);border-radius:12px}
.photo-actions {display:flex;justify-content:center;gap:4px}
.photo-actions button {padding:4px 8px;min-width:30px}
.composer fieldset>input,.composer fieldset>select,.composer textarea {width:100%; min-width:0}
.composer fieldset { grid-template-columns:minmax(0,1fr) }
.image-button { position:relative; display:flex; gap:6px; align-items:center; color:var(--primary); cursor:pointer; padding:8px }
.image-button input { position:absolute; inset:0; opacity:0; cursor:pointer }
.image-button:focus-within { outline:2px solid var(--primary) }
fieldset { display:grid; gap:12px; margin:0; padding:0; border:0; min-width:0 }
.item-title { flex:1 1 160px }
input[type=number] { width:88px }
</style>
