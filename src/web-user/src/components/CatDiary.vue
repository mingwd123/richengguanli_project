<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {useRouter} from 'vue-router'
import {ChevronLeft,ChevronRight,Download,Share2,CalendarDays} from 'lucide-vue-next'
import {catProfile as cat,type CatRequest} from '../utils/companion'
import {diaryText,reflection,hasPending,revision,type Entry} from '../utils/catDiary'
import DaiCat from './DaiCat.vue'

const props=defineProps<{today:string;uid:number;request:CatRequest}>()
const emit=defineEmits<{leave:[]}>()
const router=useRouter()
const selected=ref(props.today)
const month=computed(()=>selected.value.slice(0,7))
const days=ref<Record<string,Entry>>({})
const entry=computed(()=>days.value[selected.value])
const first=computed(()=>new Date(month.value+'-01T00:00:00Z'))
const offset=computed(()=>(first.value.getUTCDay()+6)%7)
const count=computed(()=>new Date(Date.UTC(first.value.getUTCFullYear(),first.value.getUTCMonth()+1,0)).getUTCDate())
const key=(n:number)=>month.value+'-'+String(n).padStart(2,'0')
const full=ref(false)
const status=ref('')
const error=ref('')
const art=ref<HTMLElement>()
const retry=ref(0)
const week=computed(()=>Math.floor((Number(selected.value.slice(-2))+offset.value-1)/7))
function shift(delta:number){
  const d=new Date(first.value)
  d.setUTCMonth(d.getUTCMonth()+delta)
  selected.value=d.toISOString().slice(0,10)
  full.value=true
}
watch([month,revision,retry],async([m],_,cleanup)=>{
  let stale=false
  cleanup(()=>stale=true)
  days.value={}
  status.value='正在翻开日记…'
  try{
    const data=await props.request<Record<string,Entry>>('/companion/diary?month='+m)
    if(stale)return
    days.value=data
    status.value=''
  }catch(e:any){if(!stale)status.value=e.message||'日记暂时打不开'}
},{immediate:true})
watch(selected,()=>error.value='')
function share(){
  if(!entry.value)return
  try{
    const k='dayliane.community.draft.v1.'+props.uid
    if(localStorage.getItem(k)){error.value='已有社区草稿，处理后再分享，以免覆盖。';return}
    localStorage.setItem(k,JSON.stringify({title:selected.value+' · 我的陪伴日记',content:diaryText(entry.value),category:'生活日常',kind:'猫猫日记',tags:'猫猫日记',items:[]}))
    emit('leave')
    void router.push('/community?diary=1')
  }catch{error.value='无法保存社区草稿，请检查本机存储。'}
}
async function download(){
  const svg=art.value?.querySelector('svg')
  if(!svg||!entry.value)return
  const day=selected.value, data=entry.value
  try{
    const copy=svg.cloneNode(true) as SVGElement
    copy.setAttribute('width','200');copy.setAttribute('height','190')
    const img=new Image()
    img.src='data:image/svg+xml;charset=utf-8,'+encodeURIComponent(new XMLSerializer().serializeToString(copy))
    await img.decode()
    const canvas=document.createElement('canvas')
    canvas.width=960;canvas.height=580
    const c=canvas.getContext('2d')!
    c.fillStyle='#fff5e6';c.fillRect(0,0,960,580)
    c.fillStyle='#daf0e9';c.beginPath();c.arc(794,40,290,0,Math.PI*2);c.fill()
    c.drawImage(img,601,10,310,295)
    c.fillStyle='#187464';c.font='bold 33px sans-serif';c.fillText('Dayliane  /  陪伴日记',62,90)
    c.fillStyle='#243b38';c.font='bold 56px sans-serif';c.fillText(day,62,191)
    c.font='34px sans-serif';c.fillText(diaryText(data),62,348,840)
    c.font='29px sans-serif';c.fillText(reflection({...data,score:null}),62,445,840)
    c.fillText('—— '+cat.value.name,62,515,840)
    const a=document.createElement('a')
    a.download='Dayliane-'+day+'.png';a.href=canvas.toDataURL();a.click()
  }catch{error.value='纪念卡生成失败，请重试。'}
}
</script>

<template>
  <div class="journal">
    <div class="month">
      <button aria-label="上个月" :disabled="month==='2000-01'" @click="shift(-1)"><ChevronLeft :size="16"/></button>
      <button @click="full=!full"><CalendarDays :size="16"/>{{ month }} · {{ full?'收起':'月历' }}</button>
      <button aria-label="下个月" :disabled="month>=today.slice(0,7)" @click="shift(1)"><ChevronRight :size="16"/></button>
      <button @click="selected=today;full=false">今天</button>
    </div>
    <div class="dates">
      <small v-for="n in '一二三四五六日'" :key="n">{{ n }}</small>
      <template v-for="i in offset+count" :key="i">
        <template v-if="full||Math.floor((i-1)/7)===week">
          <span v-if="i<=offset"/>
          <button v-else :disabled="key(i-offset)>today" :aria-label="key(i-offset)" :aria-pressed="selected===key(i-offset)"
            :class="{marked:days[key(i-offset)]}" @click="selected=key(i-offset)">{{ i-offset }}</button>
        </template>
      </template>
    </div>
    <small v-if="hasPending">有计时记录等待同步，联网后重新打开小屋即可重试。</small>
    <small v-if="status==='正在翻开日记…'">{{status}}</small>
    <button v-else-if="status" @click="retry++">{{ status }} · 重试</button>
    <article v-else-if="entry" ref="art">
      <DaiCat :pose="entry.rests?4:entry.focus?1:0" quiet/>
      <b>{{ selected.slice(5).replace('-',' 月 ') }} 日 · {{ entry.visited?'相伴的一天':'今日足迹' }}</b>
      <div class="nums"><span>完成<strong>{{ entry.completed }} 项</strong></span><span>专注<strong>{{ entry.focus }} 分</strong></span><span>休息<strong>{{ entry.rests }} 次</strong></span><span>自评<strong>{{ entry.score??'—' }}</strong></span></div>
      {{ reflection(entry) }}<div class="sign">— {{ cat.name }}</div>
    </article>
    <small v-else>这一天还没有记录。摸摸猫猫，或完成一轮专注，就能留下足迹。</small>
    <div v-if="entry" class="share"><button @click="download"><Download :size="15"/>保存纪念卡</button><button @click="share"><Share2 :size="15"/>写社区草稿</button></div>
    <small v-if="entry">草稿仅含日期和完成、专注、休息统计，发布前可编辑。纪念卡另含猫名和寄语。</small>
    <small v-if="error" role="alert">{{error}}</small>
  </div>
</template>
<style scoped>
.journal{display:grid;gap:10px;min-width:0}
.month,.share,.nums{display:flex;justify-content:space-between;align-items:center;gap:5px}
.journal button{display:flex;align-items:center;justify-content:center;padding:5px 7px;min-height:34px;gap:4px;font:inherit;font-size:13px;font-weight:600;border:1px solid var(--edge);background:var(--paper);color:var(--ink);border-radius:10px;cursor:pointer}
.journal button:disabled{opacity:.45;cursor:default}
.journal small{font-size:12px;line-height:1.5;color:var(--ui-muted)}
.journal .share button:last-child{background:#117864;border-color:transparent;color:white}
.share button{flex:1;min-height:38px}
.dates{display:grid;grid-template-columns:repeat(7,minmax(0,1fr));text-align:center;gap:3px}
.dates button{position:relative;border:none;color:inherit}
.dates button[aria-pressed=true]{background:#167866;color:white}
.marked:after{content:'';position:absolute;bottom:2px;width:4px;height:4px;background:#efa75d;border-radius:50%}
article{background:linear-gradient(115deg,#fff6e6,#faecd8);border-radius:16px;padding:16px;color:#594437;font-size:13px;line-height:1.6;position:relative}
article svg{position:absolute;width:64px;right:8px;top:-8px}
.nums{margin:24px 0 10px;text-align:center;font-size:11px}
.nums strong{display:block;font-size:14px;color:#175e55}
.sign{text-align:right}
</style>
