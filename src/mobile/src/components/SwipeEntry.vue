<script setup lang="ts">
import { ref } from 'vue'
const props=defineProps<{title:string;pending:boolean;locked:boolean;progress?:boolean}>()
const emit=defineEmits<{complete:[];defer:[];remove:[]}>()
const offset=ref(0), drag=ref(false)
let x=0,y=0,start=0,id=-1,suppress=false
function down(e:PointerEvent){
  if(!e.isPrimary||props.locked||e.button!==0)return
  id=e.pointerId
  x=e.clientX;y=e.clientY;start=offset.value;suppress=false
}
function move(e:PointerEvent){
  if(e.pointerId!==id)return
  const dx=e.clientX-x,dy=e.clientY-y
  if(!drag.value){
    if(Math.abs(dy)>9&&Math.abs(dy)>Math.abs(dx)){id=-1;return}
    if(Math.abs(dx)<12||Math.abs(dx)<Math.abs(dy)*1.3)return
    drag.value=true;suppress=true
    const el=e.currentTarget as HTMLElement
    if(el.hasPointerCapture?.(id)===false&&e.isTrusted)el.setPointerCapture(id)
  }
  offset.value=Math.min(props.pending?80:0,Math.max(props.pending?-134:-67,start+dx))
}
function finish(e:PointerEvent){
  if(id!==e.pointerId)return
  if(drag.value)offset.value=offset.value>38?80:offset.value < -36?(props.pending?-134:-67):0
  drag.value=false;id=-1
}
function cancel(){drag.value=false;offset.value=0;id=-1}
function guard(e:MouseEvent){
  if(suppress||offset.value){
    e.preventDefault();e.stopPropagation()
    if(!suppress)cancel()
    suppress=false
  }
}
</script>
<template>
  <div class="swipe">
    <div v-if="offset>0" class="behind start">
      <button type="button" @click="cancel();emit('complete')">{{progress?'进度':'完成'}}</button>
    </div>
    <div v-if="offset<0" class="behind end">
      <button v-if="pending" type="button" @click="cancel();emit('defer')">延期</button>
      <button type="button" class="danger" @click="cancel();emit('remove')">删除</button>
    </div>
    <div class="front" :class="{drag}" :style="{transform:'translateX('+offset+'px)'}" @pointerdown="down" @pointermove="move" @pointerup="finish" @pointercancel="cancel" @click.capture="guard">
      <div :class="{concealed:offset!==0}"><slot/></div>
      <span v-if="offset" class="caption" :style="offset<0?{right:'12px',width:'calc(100% - 158px)'}:{left:'12px',width:'calc(100% - 104px)'}">{{title}}</span>
    </div>
  </div>
</template>
<style scoped>
.swipe {position:relative;overflow:hidden;border-radius:18px;min-width:0;touch-action:pan-y}
.front {position:relative;background:var(--card);transition:transform .16s ease;border-radius:18px;user-select:none;-webkit-touch-callout:none}
.concealed {visibility:hidden}
.caption {position:absolute;top:50%;transform:translateY(-50%);display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;overflow:hidden;overflow-wrap:anywhere;font-size:14px;line-height:1.5;color:var(--text);font-weight:600}
.drag {transition:none}
.behind {position:absolute;inset:0;display:flex}
.end {justify-content:flex-end}
.behind button {width:67px;background:#a85d1c;color:white;border:none;font-weight:600}
.start button {background:#137969;width:80px}
.behind .danger {background:#be4045}
</style>
