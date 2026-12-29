<script setup lang="ts">
import { onMounted,onUnmounted,ref } from 'vue'
import { useToast } from '@/stores/toast'
const props=defineProps<{refresh:()=>Promise<unknown>;disabled?:boolean}>()
const toast=useToast()
const anchor=ref<HTMLElement>()
const distance=ref(0), working=ref(false)
let host:HTMLElement|null=null
let y=0,x=0,tracking=false
function cancel(){
  tracking=false
  distance.value=0
}
function start(e:TouchEvent){
  cancel()
  if(working.value||props.disabled||!host||host.scrollTop>0||e.touches.length!==1)return
  if((e.target as Element).closest('input,textarea,select,dialog,[role="dialog"],[contenteditable]')||document.querySelector('dialog[open],.action-sheet-backdrop'))return
  y=e.touches[0].clientY;x=e.touches[0].clientX;tracking=true
}
function drag(e:TouchEvent){
  if(!tracking)return
  if(props.disabled||e.touches.length!==1||!host||host.scrollTop>0)return cancel()
  const dx=e.touches[0].clientX-x,dy=e.touches[0].clientY-y
  if(dy< -5 || Math.abs(dx)>10&&Math.abs(dx)>dy*.7)return cancel()
  if(dy>6){
    if(e.cancelable)e.preventDefault()
    distance.value=Math.min(78,dy*.5)
  }
}
async function end(){
  const run=tracking && distance.value>=48 && !props.disabled
  cancel()
  if(!run||working.value)return
  working.value=true
  try {await props.refresh()}catch{toast.error('刷新失败，请稍后重试')}
  finally{working.value=false}
}
onMounted(()=>{
  host=anchor.value?.closest('.shell-content')||null
  host?.addEventListener('touchstart',start,{passive:true})
  host?.addEventListener('touchmove',drag,{passive:false})
  host?.addEventListener('touchend',end)
  host?.addEventListener('touchcancel',cancel)
})
onUnmounted(()=>{
  host?.removeEventListener('touchstart',start)
  host?.removeEventListener('touchmove',drag)
  host?.removeEventListener('touchend',end)
  host?.removeEventListener('touchcancel',cancel)
})
</script>
<template>
  <div ref="anchor" class="pull" :hidden="!distance&&!working" :style="{height:(working?38:distance)+'px'}" role="status">
    {{working?'正在刷新…':distance>=48?'松开刷新':'↓ 下拉刷新'}}
  </div>
</template>
<style scoped>
.pull {text-align:center;color:var(--brand-strong);font-size:13px;overflow:hidden;line-height:36px}
</style>
