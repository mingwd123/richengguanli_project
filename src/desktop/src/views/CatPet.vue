<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { emitTo, listen } from '@tauri-apps/api/event'
import { getCurrentWindow } from '@tauri-apps/api/window'
import { ChevronDown, ChevronUp, GripHorizontal, X } from 'lucide-vue-next'
import DaiCat from '@web/components/DaiCat.vue'
import { character, defaultCat } from '@web/utils/companion'
import type { PetState } from '../services/catPet'
import { runningInTauri, startWindowDrag } from '../services/native'

const state=ref<PetState>({options:{percent:100,autoHide:true,passthrough:false,walk:false},history:[],night:false,celebration:0,owner:0,cat:defaultCat(),quiet:false,festival:'',pose:0,phase:'idle',paused:false,seconds:0,title:'',id:0,canComplete:false,message:'',pending:false})
const expanded=ref(false)
const confirming=ref(0)
const reaction=ref<'pet'|'celebrate'|'wave'|'carry'|'land'|'walk'>()
const panel=ref('main')
const scale=computed(()=>expanded.value?1:state.value.options.percent/100)
const tone=computed(()=>character(state.value.cat.personality))
const hovering=ref(false)
const direction=ref(1)
const dragging=ref(false)
let lastActive=Date.now()
let strolling=0
function wake(){
  hovering.value=true
  lastActive=Date.now()
  if(reaction.value==='walk')reaction.value=undefined
}
const clock=computed(()=>[Math.floor(state.value.seconds/60),state.value.seconds%60].map(n=>String(n).padStart(2,'0')).join(':'))
const active=computed(()=>state.value.phase!=='idle')
const hint=computed(()=>state.value.pending?'稍等一下…':state.value.message||(active.value?
  (state.value.paused?'已暂停':state.value.phase==='work'?'专注':'休息')+' · '+clock.value :
  state.value.title?'下一项 · '+state.value.title:state.value.pose>=3?tone.value.rest:tone.value.line))
const stops:Array<()=>void>=[]
let disposed=false
let settle:number|undefined
let animation:number|undefined
function send(action:string,minutes?:number){
  if(runningInTauri)void emitTo('main','pet:action',{action,minutes,id:state.value.id,owner:state.value.owner})
}
let layoutId=0
async function layout(restore=false){
  if(!runningInTauri||!state.value.owner||disposed)return
  const id=++layoutId
  const key='dayliane.pet.position:'+state.value.owner
  let saved=null
  if(restore){
    try{
      const point=JSON.parse(localStorage.getItem(key)||'null')
      if(Array.isArray(point)&&point.length===2&&point.every(x=>Number.isInteger(x)&&Math.abs(x)<100000))saved=point
    }catch{}
  }
  const position=await invoke<[number,number]>('pet_layout',{expanded:expanded.value,percent:state.value.options.percent,saved})
  if(id===layoutId && !expanded.value && !disposed)try{localStorage.setItem(key,JSON.stringify(position))}catch{}
}
function toggle(){
  wake()
  expanded.value=!expanded.value
  panel.value='main'
  confirming.value=0
  void layout(!expanded.value)
}
function react(kind:NonNullable<typeof reaction.value>,duration=1400){
  clearTimeout(animation)
  reaction.value=kind
  animation=window.setTimeout(()=>reaction.value=undefined,duration)
}
async function drag(){
  wake()
  dragging.value=true
  react('carry',6000)
  try{await startWindowDrag()}
  finally{
    dragging.value=false
    react('land',550)
    void layout()
  }
}
function touch(){
  react('pet')
  send('pet')
}
async function walk(){
  if(!runningInTauri || !state.value.owner || !state.value.options.walk || state.value.quiet ||
      state.value.night || window.matchMedia('(prefers-reduced-motion: reduce)').matches ||
      hovering.value || active.value || expanded.value || reaction.value || state.value.pose>=3 ||
      document.hidden || Date.now()-lastActive<tone.value.seconds*2000)return
  lastActive=Date.now()
  reaction.value='walk'
  direction.value*=-1
  try{
    for(let i=0;i<55 && reaction.value==='walk' && !disposed && !document.hidden && !active.value && state.value.options.walk && !state.value.quiet;i++){
      if(!await invoke<boolean>('pet_stride',{direction:direction.value}))break
      await new Promise(resolve=>setTimeout(resolve,50))
    }
  }finally{
    if(reaction.value==='walk')reaction.value=undefined
    if(!dragging.value)void layout()
  }
}
function complete(){
  if(confirming.value!==state.value.id){confirming.value=state.value.id;return}
  confirming.value=0
  send('complete')
}
watch(()=>state.value.id,()=>confirming.value=0)
onMounted(async()=>{
  document.documentElement.classList.add('pet-root')
  if(!runningInTauri)return
  strolling=window.setInterval(walk,5000)
  const off=await listen<PetState>('pet:state',e=>{
    const first=e.payload.owner!==state.value.owner
    const resized=e.payload.options.percent!==state.value.options.percent
    if(first){confirming.value=0;react('wave',1800)}
    else if(e.payload.celebration!==state.value.celebration)react('celebrate',1900)
    if(e.payload.options.passthrough && expanded.value)toggle()
    state.value=e.payload
    if(first||resized)void layout(first)
  })
  if(disposed){off();return}
  stops.push(off)
  send('ready')
  const move=await getCurrentWindow().onMoved(()=>{
    clearTimeout(settle)
    if(!dragging.value && reaction.value!=='walk')settle=window.setTimeout(()=>layout(),350)
  })
  if(disposed)move()
  else stops.push(move)
})
onUnmounted(()=>{
  disposed=true
  clearInterval(strolling)
  stops.forEach(fn=>fn())
  clearTimeout(animation)
  clearTimeout(settle)
  document.documentElement.classList.remove('pet-root')
})
</script>

<template>
  <main class="pet" :class="{expanded,hovering,plain:!active&&!state.message&&!state.pending&&!state.title&&state.pose<3,reverse:reaction==='walk' && direction===-1}" :style="{zoom:scale}"
    @pointerenter="wake" @pointerleave="hovering=false" @contextmenu.prevent="toggle"  @keydown.esc="expanded && toggle()">
    <button v-if="panel==='main'" class="bubble" :title="hint" @click="!expanded?toggle():panel='history'">{{ hint }}</button>
    <section v-else class="past">
      <button @click="panel='main'">‹ 返回　最近消息</button>
      <p v-for="(msg,i) in state.history" :key="i">{{msg}}</p>
      <p v-if="!state.history.length">还没有消息，摸摸我试试吧。</p>
    </section>
    <button class="drag" title="拖动到桌面其他位置" aria-label="拖动猫猫" @mousedown.left.prevent="drag"><GripHorizontal :size="19"/></button>
    <button v-if="panel==='main'" class="face"  :aria-label="'摸摸'+state.cat.name" @click="touch">
      <DaiCat alive :night="state.night" :pose="state.pose" :look="state.cat" :quiet="state.quiet" :festival="state.festival" :studying="state.phase==='work'&&!state.paused" :reaction="reaction"/>
    </button>
    <button class="expand" :aria-label="expanded?'收起菜单':'展开菜单'" @click="toggle"><component :is="expanded?ChevronDown:ChevronUp" :size="15"/></button>
    <section v-if="expanded && panel==='hide'" class="tools">
      <button v-for="n in [15,30,60,-1]" :key="n" @click="send('hide',n)">{{ n<0?'今天不再显示':n+' 分钟' }}</button>
      <button @click="panel='main'">返回</button>
    </section>
    <section v-else-if="expanded" class="tools">
      <button @click="send('house')">猫猫小屋</button>
      <button @click="send('planner')">AI 助手</button>
      <button @click="send(active?'pause':'focus')">{{ active?state.paused?'继续':'暂停':'开始专注' }}</button>
      <button @click="send(active?'stop':'rest')">{{ active?'结束计时':'休息一下' }}</button>
      <button :disabled="state.pending" @click="send('ai')">AI 悄悄话</button>
      <button v-if="!active && state.canComplete" :title="state.title" :disabled="state.pending" @click="complete">{{ confirming?'确认完成？':'完成下一项' }}</button>
      <button v-else @click="touch">摸摸猫猫</button>
      <button @click="panel='hide'">暂时隐藏</button>
      <button @click="send('close')"><X :size="13"/>关闭桌宠</button>
      <button class="history" @click="panel=panel==='history'?'main':'history'">{{panel==='history'?'返回猫猫':'最近消息'}}</button>
    </section>
  </main>
</template>

<style>
html.pet-root,html.pet-root body,html.pet-root #app{background:transparent!important;border:none!important;box-shadow:none!important;overflow:hidden}
</style>
<style scoped>
.pet{position:relative;display:flex;flex-direction:column;align-items:center;justify-content:flex-end;width:144px;height:154px;padding:3px;color:#264d47;box-sizing:border-box}
.pet.expanded{width:254px;height:344px}
.pet button{border:0;display:flex;align-items:center;justify-content:center;background:transparent;min-height:0;padding:0;color:inherit;cursor:pointer;font:600 12px/1.3 system-ui;gap:4px}
.pet button:disabled{opacity:.6}
.pet .face{width:124px;height:111px;flex:none;filter:drop-shadow(0 2px 2px #4d382939)}
.face svg{height:100%;width:100%;overflow:visible}
.pet .bubble{display:block;text-align:left;max-width:100%;box-sizing:border-box;padding:6px 9px;border-radius:13px;background:#fffdf4;box-shadow:0 2px 5px #40312020;line-height:16px;font-size:12px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.pet.expanded .bubble{white-space:normal;max-height:47px;overflow:auto;overflow-wrap:anywhere}
.pet .drag,.pet .expand{position:absolute;z-index:3;right:3px;width:26px;height:26px;border-radius:50%;background:#fffdf4;box-shadow:0 2px 5px #40312025}
.pet .drag{left:3px;bottom:8px;cursor:move}
.pet .expand{bottom:8px;background:#11776a;color:white}
.expanded .drag,.expanded .expand{bottom:185px}
.tools{background:#fffcf6;box-shadow:0 2px 5px #40312025;border-radius:18px;display:grid;grid-template-columns:1fr 1fr;padding:8px;gap:4px;align-self:stretch}
.tools button{background:#e6f4ef;border-radius:10px;height:29px}
.tools button:nth-last-child(-n+2){background:#fff3e2}
.pet:not(.expanded):not(.hovering):not(:focus-within) :is(.drag,.expand){opacity:0}
.pet.plain:not(.expanded):not(.hovering):not(:focus-within) .bubble{visibility:hidden}
.pet.expanded .tools{flex-shrink:0}
.reverse .face{transform:scaleX(-1)}
.tools .history{grid-column:1/-1;background:#f4e7d4;height:24px}
.past{overflow:auto;align-self:stretch;border-radius:13px;padding:8px 14px 24px;background:#fffdf4;font-size:13px;overflow-wrap:anywhere;margin-bottom:5px}
.past p{margin:5px 0}
.pet.expanded:has(.past) .drag,.pet.expanded:has(.past) .expand{display:none}
.tools button:hover{background:#bedfd4}
</style>
