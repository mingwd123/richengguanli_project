<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { ImagePlus, Plus, Trash2 } from 'lucide-vue-next'
import { categories, useCommunityStore, type PlanItem, type CommunityPost } from '../stores/community'
import CommunityImage from './CommunityImage.vue'
import { useCommunityClient } from '../stores/communityClient'

const emit = defineEmits<{ cancel: []; published: [] }>()
const community = useCommunityStore()
const props = defineProps<{ post?: CommunityPost; draftKey: string }>()
const app = useCommunityClient()
const initial = props.post
const form = reactive({ title: initial?.title || '', content: initial?.content || '', category: initial?.category || '', items: [] as PlanItem[] })
const saving = ref(false)
const error = ref('')
const image = ref<string>()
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
        Object.assign(form, { title: data.title, content: data.content, category: data.category, items: data.items })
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
function chooseImage(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  error.value = ''
  if (!['image/jpeg', 'image/png'].includes(file.type) || file.size > 3 * 1024 * 1024) {
    error.value = '请选择 3 MB 以内的 JPG 或 PNG 图片'
    return
  }
  reading.value = true
  const reader = new FileReader()
  reader.onload = () => { image.value = String(reader.result) }
  reader.onerror = () => { error.value = '无法读取图片' }
  reader.onloadend = () => { reading.value = false }
  reader.readAsDataURL(file)
}

function add() {
  form.items.push({ title: '', day: form.items[form.items.length - 1]?.day || 1, time: '19:30', minutes: 30, level: 3 })
}
async function publish() {
  if (saving.value || reading.value) return
  error.value = ''
  saving.value = true
  try {
    const payload = { title: form.title, content: form.content, category: form.category, image: image.value?.replace(/^data:[^,]+,/, '') }
    if (initial) await community.posts('/' + initial.id, 'PUT', { ...payload, revision: initial.revision })
    else {
      await community.posts('', 'POST', { ...payload, items: form.items })
      try { if (draftKey) localStorage.removeItem(draftKey) } catch { app.notify('发布成功，本机草稿未清除') }
    }
    if (image.value) app.notify('正文和计划已发布，配图通过审核后公开')
    emit('published')
  } catch (e) {
    error.value = e instanceof Error ? e.message : '发布失败'
  } finally { saving.value = false }
}
</script>

<template>
  <form class="community-card" @submit.prevent="publish">
    <div class="row"><h2>{{ initial ? '编辑帖子' : '发布到社区' }}</h2><span class="tag">所有登录用户可见</span></div>
    <p class="hint">请检查正文和计划，避免填写联系方式、团队信息或私人日程。其他人可独立保存计划副本。</p>
    <fieldset :disabled="saving">
      <template v-if="!preview">
      <input v-model.trim="form.title" maxlength="80" required placeholder="标题" aria-label="标题" />
      <select v-model="form.category" required aria-label="分类">
        <option value="" disabled>选择分类</option><option v-for="c in categories" :key="c">{{ c }}</option>
      </select>
      <textarea v-model.trim="form.content" required maxlength="5000" rows="5" aria-label="正文" placeholder="分享你的安排、经验或问题…" />
      </template>
      <template v-else>
        <h2>{{ form.title }} · {{ form.category }}</h2>
        <p style="white-space:pre-wrap">{{ form.content }}</p>
        <p v-for="(item, i) in (initial?.items || form.items)" :key="i">第 {{ item.day }} 天 {{ item.time }}　{{ item.title }} · {{ item.minutes }} 分钟 · 疲劳 {{ item.level }} 级</p>
      </template>
      <img v-if="image" :src="image" alt="待发布配图" class="image-preview" />
      <CommunityImage v-else-if="initial?.hasImage && image === undefined" :id="initial.id" :revision="initial.revision" />
      <div v-if="!preview" class="row">
        <label class="image-button"><ImagePlus :size="16" /> 选择图片<input type="file" :disabled="reading" accept="image/png,image/jpeg" @change="chooseImage" /></label>
        <button v-if="image || (initial?.hasImage && image === undefined)" type="button" @click="image = ''">移除图片</button>
        <small class="hint">新配图通过人工审核后公开。替换图片会立即移除旧图。</small>
        <small>一张 JPG 或 PNG，最大 3 MB</small>
      </div>
      <p v-if="initial?.items.length && !preview" class="hint">原计划的 {{ initial.items.length }} 项安排保持不变。需要修改计划时请另发新帖。</p>
      <template v-if="!initial && !preview">
      <div v-for="(item, i) in form.items" :key="i" class="plan-row">
        <input v-model.trim="item.title" class="item-title" maxlength="80" placeholder="计划事项" aria-label="计划事项" required />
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
        <button type="button" @click="preview = !preview">{{ preview ? '继续编辑' : '预览' }}</button>
        <button class="primary" type="submit" :disabled="reading || !form.title || !form.content || !form.category">{{ saving ? '提交中…' : initial ? '保存修改' : '确认发布' }}</button>
      </div>
    </fieldset>
  </form>
</template>

<style scoped>
.image-preview { max-width:100%; max-height:260px; border-radius:10px }
.image-button { position:relative; display:flex; gap:6px; align-items:center; color:var(--primary); cursor:pointer; padding:8px }
.image-button input { position:absolute; inset:0; opacity:0; cursor:pointer }
.image-button:focus-within { outline:2px solid var(--primary) }
fieldset { display:grid; gap:12px; margin:0; padding:0; border:0; min-width:0 }
.item-title { flex:1 1 160px }
input[type=number] { width:88px }
</style>
