<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { X, PawPrint, Sparkles, Heart, Check, Sun, Moon, CloudRain, CloudSnow, Cloud, Settings2 } from 'lucide-vue-next'
import CatDiary from './CatDiary.vue'
import { flushRounds, watchRoundGrowth } from '../utils/catDiary'
import { character, growth, milestones, personalities } from '../utils/companion'
import DaiCat from './DaiCat.vue'
import { accessories, catProfile as cat, catQuiet, catMessage, coats, connectCat, occasion, petCat, saveCat, setQuiet, skyFor, type CatRequest, type Sky } from '../utils/companion'
import { dateKeyInTimezone } from '../utils/helpers'
const props=defineProps<{uid:number;request:CatRequest;zone:string;pose:number;compact?:boolean;bare?:boolean}>()
const dialog=ref<HTMLDialogElement>()
const draft=ref({...cat.value})
const tab=ref('home')
const busy=ref('')
const error=ref('')
const message=ref('')
const model=ref('')
const now=ref(Date.now())
const date=computed(()=>dateKeyInTimezone(now.value,props.zone))
const festival=computed(()=>occasion(date.value))
const hour=computed(()=>Number(new Intl.DateTimeFormat('en-GB',{hour:'2-digit',hourCycle:'h23',timeZone:props.zone}).format(now.value)))
const night=computed(()=>hour.value<6||hour.value>=19)
const next=computed(()=>milestones.find(([n])=>n>cat.value.days))
const progress=computed(()=>growth(cat.value.xp??0))
const preview=computed(()=>tab.value==='look'?draft.value:cat.value)
const tone=computed(()=>character(preview.value.personality))
const isOpen=ref(false)
watchRoundGrowth(isOpen,busy,()=>{
  // Keep unsaved outfit edits when a timer ends in the background.
  void connectCat(props.uid,props.request,true).catch(()=>{})
})
function changeTab(t:string){
  tab.value=t
  error.value=''
  if(t==='look')draft.value={...cat.value}
}
const reaction=ref<'pet'|'celebrate'|'wave'>()
let animation:number|undefined
let tick:number|undefined
let runId=0
let weatherJob=0
function react(kind:'pet'|'celebrate'|'wave'){
  clearTimeout(animation)
  reaction.value=kind
  animation=window.setTimeout(()=>{reaction.value=undefined},1800)
}
function cleanup(){
  isOpen.value=false
  weatherJob++
  clearInterval(tick)
  clearTimeout(animation)
  reaction.value=undefined
  runId++
  busy.value=''
}
onUnmounted(cleanup)
watch(()=>props.uid,uid=>{
  dialog.value?.close()
  cleanup()
  void connectCat(uid,props.request).catch(()=>{})
  if(uid)void flushRounds(uid,props.request)
},{immediate:true})
async function run(key:string,action:()=>Promise<void>){
  if(busy.value)return
  const current=++runId
  busy.value=key
  error.value=''
  try{await action()}catch(e:any){if(current===runId)error.value=e?.message||'连接失败，请重试'}
  finally{if(current===runId)busy.value=''}
}
function open(){
  if(!props.uid || dialog.value?.open)return
  tab.value='home'
  message.value=model.value=error.value=''
  now.value=Date.now()
  tick=window.setInterval(()=>now.value=Date.now(),30000)
  draft.value={...cat.value}
  isOpen.value=true
  dialog.value?.showModal()
  if(props.pose!==4)react('wave')
  void run('load',async()=>{
    const id=runId
    await flushRounds(props.uid,props.request)
    if(id!==runId)return
    await connectCat(props.uid,props.request,true)
    if(id!==runId)return
    draft.value={...cat.value}
  })
  restoreWeather()
}
defineExpose({open})
function touch(){
  now.value=Date.now()
  react('pet')
  void run('pet',async()=>{
    const id=runId
    const day=await petCat(props.request,date.value)
    if(id!==runId)return
    if(day && props.pose!==4)react('celebrate')
    message.value=day?'今天也见面啦！又多了一天陪伴。':tone.value.line
    model.value=''
  })
}
function talk(){
  void run('ai',async()=>{
    const id=runId
    const result=await catMessage(props.request)
    if(id!==runId)return
    message.value=result.message
    model.value=result.model
    if(props.pose!==4)react('wave')
  })
}
function save(){
  void run('save',async()=>{
    const id=runId
    await saveCat(props.request,draft.value)
    if(id!==runId)return
    message.value=model.value=''
    tab.value='home'
    react('celebrate')
  })
}
type City={name:string;latitude:number;longitude:number;admin1?:string;country?:string}
const cityText=ref('')
const places=ref<City[]>([])
const city=ref<City>()
const sky=ref<Sky>('clear')
const weatherLabel=ref('')
const weatherError=ref('')
const weatherBusy=ref(false)
const weatherKey=()=> 'dayliane.cat.city:'+props.uid
function restoreWeather(){
  disableWeather(false)
  try{
    const saved=JSON.parse(localStorage.getItem(weatherKey())||'null')
    if(saved?.name && Number.isFinite(saved.latitude)&&Number.isFinite(saved.longitude))void forecast(saved)
  }catch{ /* no saved city */ }
}
function disableWeather(remove=true){
  ++weatherJob
  weatherBusy.value=false
  weatherError.value=weatherLabel.value=cityText.value=''
  sky.value='clear'
  city.value=undefined
  places.value=[]
  if(remove)try{localStorage.removeItem(weatherKey())}catch{}
}
async function fetchWeather(url:string){
  const controller=new AbortController()
  const timeout=window.setTimeout(()=>controller.abort(),8000)
  try{
    const r=await fetch(url,{signal:controller.signal,credentials:'omit',referrerPolicy:'no-referrer'})
    if(!r.ok) throw new Error()
    return await r.json()
  }finally{clearTimeout(timeout)}
}
async function search(){
  if(!cityText.value.trim())return
  const job=++weatherJob
  weatherBusy.value=true
  weatherError.value=''
  places.value=[]
  try{
    const data=await fetchWeather('https://geocoding-api.open-meteo.com/v1/search?language=zh&count=5&name='+encodeURIComponent(cityText.value.trim()))
    if(job!==weatherJob)return
    places.value=data.results||[]
    if(!places.value.length)weatherError.value='没有找到城市，请尝试全名或拼音。'
  }catch{if(job===weatherJob)weatherError.value='城市查询失败，请检查网络。'}
  finally{if(job===weatherJob)weatherBusy.value=false}
}
async function forecast(place:City){
  const job=++weatherJob
  city.value=place
  weatherBusy.value=true
  places.value=[]
  weatherError.value=weatherLabel.value=''
  sky.value='clear'
  const {name,latitude,longitude}=place
  try{localStorage.setItem(weatherKey(),JSON.stringify({name,latitude,longitude}))}catch{}
  try{
    const data=await fetchWeather('https://api.open-meteo.com/v1/forecast?latitude='+Number(latitude)+'&longitude='+Number(longitude)+'&current=weather_code,temperature_2m')
    if(job!==weatherJob)return
    if(!Number.isFinite(data.current?.weather_code)||!Number.isFinite(data.current.temperature_2m))throw new Error()
    sky.value=skyFor(data.current.weather_code)
    weatherLabel.value=name+' · '+Math.round(data.current.temperature_2m)+'°C'
  }catch{if(job===weatherJob)weatherError.value='天气暂不可用，已按时间展示。'}
  finally{if(job===weatherJob)weatherBusy.value=false}
}
</script>

<template>
  <div class="cat-entry" :class="{compact}" :style="bare?{display:'contents'}:undefined">
    <button v-if="!bare" type="button" class="house-link" @click="open">
      <DaiCat alive v-if="!compact" :pose="pose" class="portrait"/>
      <PawPrint v-else :size="15"/>
      <strong>猫猫小屋</strong>
      <span v-if="!compact">{{ cat.name }} · 陪伴 {{ cat.days }} 天</span>
      <span aria-hidden="true">›</span>
    </button>
    <dialog ref="dialog" class="cat-house" aria-label="猫猫小屋" @close="cleanup" @keydown.esc.stop>
      <div class="house-body">
        <section class="scene" :class="[sky,{night,forest:preview.room==='forest',short:tab!=='home'}]" >
          <div class="sky-window" aria-hidden="true">
            <component :is="sky==='rain'?CloudRain:sky==='snow'?CloudSnow:sky==='cloud'?Cloud:night?Moon:Sun" :size="34"/>
            <i v-for="n in 9" :key="n" :style="{left:(n*27%94)+'%',top:(n*43%86)+'%'}"/>
          </div>
          <span v-if="cat.days>=60" aria-label="小夜灯" class="lamp"></span>
          <div class="shelf"  aria-hidden="true"><i/><i/><i/><b/></div>
          <header><span><PawPrint :size="16"/> 猫猫小屋</span><button type="button" aria-label="关闭小屋" @click="dialog?.close()"><X :size="18"/></button></header>
          <button class="touch-cat" type="button" aria-label="摸摸猫猫" :disabled="!!busy" @click="touch">
            <DaiCat :look="preview" :pose="pose" :alive="isOpen" :rain="sky==='rain'" :night="night" :reaction="reaction" :festival="festival"/>
          </button>
          <small v-if="festival||weatherLabel">{{ [festival,weatherLabel].filter(Boolean).join(' · ') }}</small>
        </section>
        <div class="house-content">
          <div class="house-row">
            <strong>{{ preview.name }} <small>Lv.{{ progress.level }} · {{ tone.name }}</small></strong>
            <span><Heart :size="15" fill="currentColor"/> 陪伴 {{ cat.days }} 天</span>
          </div>
          <div class="growth"><i :style="{width:Math.min(100,progress.progress*2)+'%'}"/></div>
          <small v-if="tab==='home'">亲密度 {{ cat.xp??0 }} · {{ progress.stage }}　{{ next?'再陪伴 '+(next[0]-cat.days)+' 天解锁'+next[1]:'已收集全部纪念礼物' }}</small>
          <nav>
            <button v-for="t in [['home','陪伴'],['look','装扮'],['grow','成长'],['diary','日记'],['scene','环境']]" :key="t[0]" type="button" :disabled="!!busy" :aria-pressed="tab===t[0]" @click="changeTab(t[0])">{{ t[1] }}</button>
          </nav>
          <template v-if="tab==='home'">
            <div class="cat-speech" role="status">
              <small v-if="model && busy!=='ai'">AI · {{ model }}</small>
              {{ busy==='ai'?'正在想今天要和你说什么…':message||(pose>=3?tone.rest:tone.line) }}
            </div>
            <div class="house-actions">
              <button type="button" :disabled="!!busy" @click="touch"><Heart :size="16"/>摸摸</button>
              <button type="button" :disabled="!!busy" class="solid" @click="talk"><Sparkles :size="16"/>听听 AI 猫猫</button>
            </div>
            <small>只在点击时调用 AI，使用今日待办数量、负荷等汇总数据。</small>
          </template>
          <CatDiary v-if="tab==='diary' && isOpen" :today="date" :uid="uid" :request="request" @leave="dialog?.close()"/>
          <template v-else-if="tab==='grow'">
            <b>{{ progress.stage }} · 还差 {{ 50-progress.progress }} 点升级</b>
            <small>每天第一次摸摸 +5，完成一项日程、一轮专注或一次休息各 +1。按现有记录统计，间断不扣分。</small>
            <div class="gifts">
              <div v-for="[n,label] in milestones" :key="n" :class="{got:cat.days>=n}">
                <small>{{n}} 天 {{cat.days>=n?'✓':''}}</small>{{label}}
              </div>
            </div>
            <small>小鱼会在睡梦里出现，小夜灯会自动点亮。配饰和房间可在装扮中切换。</small>
          </template>
          <template v-else-if="tab==='look'">
            <label><span>名字</span><input v-model="draft.name" maxlength="12" aria-label="猫猫名字"/></label>
            <div class="choices nature"><button v-for="p in personalities" :key="p.key" :aria-pressed="draft.personality===p.key" @click="draft.personality=p.key">{{p.name}}</button></div>
            <small>「{{ tone.line }}」</small>
            <div class="choices">
              <button v-for="[key,label,color] in coats" :key="key" type="button" :aria-pressed="draft.coat===key" @click="draft.coat=key"><i :style="{background:color}"/>{{ label }}</button>
            </div>
            <div class="choices">
              <button v-for="a in accessories" :key="a.key" type="button" :aria-pressed="draft.accessory===a.key" :disabled="cat.days<a.days" @click="draft.accessory=a.key">{{ a.label }}{{ cat.days<a.days?' · '+a.days+' 天':'' }}</button>
            </div>
            <div class="choices">
              <button :aria-pressed="draft.room==='classic'" @click="draft.room='classic'">暖阳小屋</button>
              <button :aria-pressed="draft.room==='forest'" :disabled="cat.days<30" @click="draft.room='forest'">森林小屋{{cat.days<30?' · 30 天':''}}</button>
            </div>
            <button type="button" class="solid" :disabled="!!busy||!draft.name.trim()"  @click="save"><Check :size="16"/>保存装扮</button>
          </template>
          <template v-else-if="tab==='scene'">
            <label><Settings2 :size="17"/> 减少动画<input type="checkbox" :checked="catQuiet" @change="setQuiet(!catQuiet)"/></label>
            <b>窗外天气 · {{ city?.name||'未开启' }}</b>
            <small>仅在本机记住城市。搜索时向 Open-Meteo 发送城市名，选择后在打开小屋时查询该城市天气。不读取设备定位。</small>
            <div class="house-actions"><input v-model="cityText" aria-label="城市名" maxlength="40" placeholder="输入城市名称" @keydown.enter.prevent="search"/><button type="button" :disabled="!cityText.trim()||weatherBusy" @click="search">{{ weatherBusy?'查询中':'搜索' }}</button></div>
            <button v-for="p in places" :key="p.latitude+':'+p.longitude" type="button" @click="forecast(p)">{{ [p.name,p.admin1,p.country].filter(Boolean).join(' · ') }}</button>
            <small v-if="weatherError">{{ weatherError }}</small>
            <button v-if="city" type="button" @click="disableWeather()">关闭天气并清除城市</button>
          </template>
          <small v-if="weatherLabel">天气数据 · <a href="https://open-meteo.com/" target="_blank" rel="noopener noreferrer">Open-Meteo</a></small>
          <p v-if="error" role="alert">{{ error }}</p>
        </div>
      </div>
    </dialog>
  </div>
</template>

<style scoped>
.cat-entry{min-width:0;grid-column:1/-1;--ink:var(--ui-accent);--paper:var(--ui-paper);--edge:var(--ui-line);--tint:var(--ui-soft)}
.cat-entry button{font:inherit;font-weight:600;color:var(--ink);border:1px solid var(--edge);border-radius:11px;background:var(--paper);display:flex;align-items:center;justify-content:center;gap:6px;padding:9px 12px;min-height:38px;cursor:pointer}
.cat-entry button:disabled{opacity:.57;cursor:default}
.cat-entry .house-link{width:100%;justify-content:flex-start;gap:10px;font-size:14px;margin:6px 0 10px}
.cat-entry .house-link span{font-size:12px;color:var(--ui-muted);overflow-wrap:anywhere}
.house-link span:last-child{margin-left:auto}
.compact .house-link{background:transparent;border:0;font-size:13px;width:auto;gap:5px;margin:0;padding:5px 0;min-height:30px}
.portrait{width:45px;height:42px}
.cat-house{position:fixed;inset:0;max-width:none;max-height:none;margin:auto;width:min(415px,calc(100vw - 22px));color:var(--text-strong,var(--ui-text,#233935));background:var(--paper);border:0;border-radius:23px;overflow:hidden;padding:0;box-shadow:0 24px 90px #10272542;font-size:14px;text-align:left}
.cat-house::backdrop{background:#14252473;backdrop-filter:blur(4px)}
.house-body{max-height:calc(100dvh - 36px - env(safe-area-inset-top) - env(safe-area-inset-bottom));overflow:auto;overscroll-behavior:contain}
.scene{position:relative;height:clamp(174px,32dvh,248px);overflow:hidden;background:linear-gradient(108deg,#fff2db,#f0d6bc);color:#634330;isolation:isolate}
.scene:before{content:"";position:absolute;inset:79% 0 0;background:repeating-linear-gradient(100deg,#dfae8355 0 2px,transparent 2px 55px),#f4cb9f;border-top:7px solid #fff2dc;z-index:-1}
.scene:after{content:"";position:absolute;width:68%;height:16%;left:16%;bottom:2%;border-radius:50%;background:#8fc9b6;box-shadow:0 4px #669f90,inset 0 0 0 6px #afddc9;z-index:-1}
.scene.night{background:linear-gradient(125deg,#28384d,#5b5369);color:#fff3d2}
.night:before{background:#786158;border-color:#b19071}
.scene header,.scene header span,.house-row,.house-row span,.house-actions,.house-content label,.choices,.house-content nav{display:flex;align-items:center;gap:8px}
.scene header,.house-row,.house-content label{justify-content:space-between}
.scene header{position:relative;z-index:2;padding:10px 12px 0 18px;font-size:15px;font-weight:700}
.scene header button{padding:5px;min-height:32px;background:#ffffffb0;color:#584736;border:0;border-radius:50%}
.sky-window{position:absolute;left:7%;top:24%;height:49%;width:34%;border:6px solid #fffaf1;border-radius:60px 60px 4px 4px;background:linear-gradient(#a8dcde,#fff7d1);box-shadow:0 4px #bb876d55;overflow:hidden}
.sky-window svg{position:absolute;top:18%;left:15%;color:#f0ab45;fill:#ffe7a3}
.sky-window:after{content:"";position:absolute;inset:0;background:linear-gradient(90deg,transparent 48%,#fff7ed 48% 52%,transparent 52%),linear-gradient(transparent 60%,#fff7ed 60% 65%,transparent 65%)}
.night .sky-window{background:linear-gradient(#243554,#617795)}
.rain .sky-window,.cloud .sky-window,.snow .sky-window{background:linear-gradient(#819fb2,#d3e1e4)}
.rain .sky-window svg,.snow .sky-window svg,.cloud .sky-window svg{color:white;fill:#fff5}
.sky-window i{position:absolute;width:4px;height:4px;border-radius:50%;background:white}
.rain .sky-window i{height:11px;transform:rotate(18deg)}
.shelf{position:absolute;right:6%;bottom:30%;width:21%;border-bottom:7px solid #b57e55;display:flex;align-items:flex-end;gap:3px}
.shelf i{height:30px;width:10%;border-radius:2px;background:#499581}
.shelf i:nth-child(2){height:39px;background:#e89f69}
.shelf i:nth-child(3){height:32px;transform:rotate(-10deg);background:#f8ca64}
.shelf b{margin-left:10px;width:31%;height:21px;border-radius:3px 3px 8px 8px;background:#de865e;box-shadow:0 -16px 0 -3px #378868,6px -25px 0 -5px #5daa80}
.scene .touch-cat{position:absolute;left:20%;bottom:3%;width:60%;height:85%;background:transparent;border:0;padding:0;opacity:1}
.touch-cat svg{width:100%;height:100%;overflow:visible}
.scene small{position:absolute;right:8px;bottom:6px;background:#fff9e6dd;color:#593525;font-size:11px;padding:4px 8px;border-radius:20px}
.house-content{display:grid;grid-template-columns:minmax(0,1fr);gap:11px;padding:16px 19px 20px;overflow-wrap:anywhere}
.house-row strong{font-size:19px}
.house-row span{flex-shrink:0;color:var(--ink);font-size:13px}
.growth{height:6px;border-radius:8px;background:var(--tint)}
.growth i{display:block;height:100%;background:#46b099;border-radius:inherit}
.house-content small{display:block;color:var(--ui-muted);font-size:12px;line-height:1.55}
.house-content nav{background:var(--tint);padding:4px;border-radius:13px}
.house-content nav button{background:none;border:0;flex:1;padding:5px}
.house-content nav button[aria-pressed=true]{background:var(--paper);box-shadow:0 2px 6px #18272214}
.cat-speech{font-size:14px;line-height:1.65;padding:12px;background:var(--tint);border-radius:2px 12px 12px}
.house-actions button{flex:auto;white-space:nowrap}
.house-content .solid{background:#08776d;color:#fff;border:none}
.house-content label>span{flex:none}
.house-content input:not([type=checkbox]){width:70%;padding:9px 10px;background:transparent;color:inherit;border:1px solid var(--edge);border-radius:9px;min-width:0;max-width:75%;font:inherit}
.house-content input[type=checkbox]{accent-color:var(--ink);margin-left:auto;width:18px;height:18px}
.choices{flex-wrap:wrap}
.choices button{padding:7px 8px;font-size:12px}
.choices button[aria-pressed=true]{background:var(--tint);border-color:var(--ink)}
.choices i{width:12px;height:12px;border-radius:50%}
.house-content p{color:#bd4933;margin:0}
.scene.short{height:clamp(115px,20dvh,164px)}
.scene.short header span{font-size:12px;max-width:90px}
.scene.forest{background:radial-gradient(ellipse at 20% 69%,#89bf85 0 24%,transparent 25%),radial-gradient(ellipse at 90% 80%,#9cceb2 0 33%,transparent 34%),#e0efcf;color:#234a3e}
.scene.forest.night{filter:brightness(.82)}
.lamp{position:absolute;right:21%;top:4%;height:20%;border-left:2px solid #936239}
.lamp:after{content:'';position:absolute;width:28px;height:17px;bottom:-4px;left:-15px;background:#ffd477;border-radius:24px 24px 6px 6px;box-shadow:0 5px 20px #ffe38e}
.house-row strong small{display:inline;font-weight:500}
.house-content nav{gap:2px}
.house-content nav button{font-size:13px;white-space:nowrap;padding:4px 1px;min-width:0}
.house-content .nature{gap:4px}
.nature button{flex:1;padding:5px 1px;white-space:nowrap}
.gifts{display:grid;grid-template-columns:repeat(3,1fr);gap:7px}
.gifts div{padding:9px;background:var(--tint);border-radius:12px;font-weight:600;color:var(--ui-muted);font-size:13px}
.gifts div:last-child{grid-column:span 3;display:flex;align-items:center;gap:8px;justify-content:center}
.gifts .got{background:#fff0ce;color:#98570d}
</style>
