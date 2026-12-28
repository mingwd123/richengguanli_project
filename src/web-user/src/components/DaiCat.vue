<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { character, catProfile, catQuiet, coats, type Cat } from '../utils/companion'
type CatReaction = 'pet' | 'write' | 'wave' | 'celebrate' | 'carry' | 'land' | 'walk'
const hidden = ref(document.hidden)
function visibilityChanged() { hidden.value = document.hidden }
document.addEventListener('visibilitychange', visibilityChanged)
onUnmounted(() => document.removeEventListener('visibilitychange', visibilityChanged))
const props = defineProps<{ pose: number; reaction?: CatReaction; studying?: boolean; look?:Cat; quiet?:boolean; festival?:string; alive?:boolean; rain?:boolean; night?:boolean }>()
const look = computed(()=>props.look??catProfile.value)
const palette = computed(()=>coats.find(v=>v[0]===look.value.coat)??coats[0])
const quietMode=computed(()=>props.quiet||catQuiet.value)
const idle=ref<number>()
const glance=ref(0)
const media=window.matchMedia?.('(prefers-reduced-motion: reduce)')
const reduced=ref(media?.matches??false)
function preference(){reduced.value=!!media?.matches}
media?.addEventListener?.('change',preference)
onUnmounted(()=>media?.removeEventListener?.('change',preference))
function follow(e:PointerEvent){
  if(!props.alive||quietMode.value||reduced.value||props.studying)return
  const box=(e.currentTarget as SVGElement).getBoundingClientRect()
  glance.value=e.clientX>box.left+box.width/2?8:-8
}
watch(()=>[props.alive,hidden.value,props.studying,props.reaction,look.value.personality,props.pose,props.night,props.rain,quietMode.value,reduced.value],(_,__,cleanup)=>{
  idle.value=undefined
  glance.value=0
  if(!props.alive||hidden.value||props.studying||props.reaction||props.pose>=3||quietMode.value||reduced.value)return
  const who=character(look.value.personality)
  let reset:number
  let step=0
  const cycle=window.setInterval(()=>{
    if(glance.value)return
    const sequence=who.key==='sleepy'?[2,4,4]:who.key==='disciplined'?[1,2,1]:[2,0,3,4]
    idle.value=props.night?4:props.rain?3:sequence[step++%sequence.length]
    reset=window.setTimeout(()=>idle.value=undefined,idle.value===4?10500:4200)
  },who.seconds*1000)
  cleanup(()=>{clearInterval(cycle);clearTimeout(reset)})
},{immediate:true})
const waving = computed(() => props.reaction === 'wave' || props.reaction === 'celebrate')
const pose = computed(() => props.reaction === 'write' ? 1 : waving.value ? 0 : props.reaction==='walk'||props.reaction==='carry'? -1 : idle.value??props.pose)
const resting = computed(() => pose.value >= 3)
</script>

<template>
  <svg viewBox="0 0 200 190" aria-hidden="true" @pointermove="follow" @pointerleave="glance=0" :class="[reaction,{ paused:hidden, still: quietMode || (pose<0 && !reaction), sleeping: pose === 4 }]"
    :fill="palette[4]" stroke="#603e33" stroke-width="3.6" stroke-linecap="round" stroke-linejoin="round">
    <g :key="pose" class="figure">
    <ellipse cx="100" cy="171" rx="88" ry="10" fill="#865331" opacity=".14" stroke="none"/>
    <g v-if="pose >= 2" stroke="#395e56">
      <path d="M9 156Q14 125 86 131Q177 121 191 153Q203 180 107 177Q4 182 9 156Z" fill="#8ac3ad"/>
      <path d="M26 151q16-7 28 3m92 1q8-10 28-7m-49 13 8 12m-69-13-7 12" fill="none" opacity=".45" stroke-width="2"/>
    </g>
    <g v-if="pose !== 4" :transform="pose === 0 ? 'translate(191 -7) scale(-1 1)' : ''">
      <g class="tail">
      <path d="M122 147Q165 151 154 112C149 83 187 84 184 119Q185 164 124 161Z" :fill="palette[2]"/>
      <path d="M158 120q11-9 22-6m-25 24q9-4 19 3" fill="none" :stroke="palette[3]" stroke-width="7"/>
      </g>
    </g>
    <g class="breath" :style="{animationDuration: pose === 4 ? '6s' : '3.6s'}">
      <path v-if="resting" d="M61 144Q69 81 122 86Q165 88 164 148Q160 163 74 159Z"/>
      <path v-else d="M69 87Q48 108 48 142Q47 166 86 160L121 161Q160 164 132 108L118 88Z"/>
      <path v-if="pose === 4" d="M46 112C89 41 165 60 173 127Q180 143 190 154Q166 173 114 152L92 97Z" fill="#78b7a2"/>
      <path v-if="pose === 4" d="M84 82C129 93 101 175 185 154" stroke="#ffebc7" fill="none" stroke-width="9"/>
      <g :transform="resting ? 'translate(-23 48)' : ''">
        <g v-if="look.accessory==='scarf'">
        <path d="M122 91q45-12 26 9l4 10q-20 4-30-19M55 87L84 128Q100 124 133 91Z" fill="#318c7e"/>
        <path d="M86 106l4 5 6 1-5 5v5l-6-3-6 2 1-6-4-5 7 1Z" fill="#ffcf58" stroke-width="1.3"/>
        </g>
        <g class="head" :style="{rotate:(glance||(rain && idle===3?-12:0))+'deg'}">
        <g :transform="['rotate(12 94 70)','rotate(5 94 70)','rotate(-10 94 70)','translate(0 5)','rotate(-12 94 70)'][pose]">
          <path d="M36 59Q28 31 41 13Q49 4 78 27Q94 23 111 27Q144 0 149 19Q157 31 150 61C176 124 9 121 36 59Z"/>
          <path d="M38 60Q31 33 43 15Q51 8 78 29L89 27Q77 75 36 72Z" :fill="palette[2]" stroke="none"/>
          <path d="M43 44Q39 34 46 22Q55 23 64 33" fill="#ffab91" stroke-width="2"/>
          <path class="ear" d="M123 34Q138 20 142 23L145 46" fill="#ffab91" stroke-width="2"/>
          <path d="M72 30l-5 9m15-10-4 8" :stroke="palette[3]" stroke-width="4"/>
          <g fill="#ffaa89" stroke="none" opacity=".64"><ellipse cx="55" cy="80" rx="10" ry="5"/><ellipse cx="132" cy="80" rx="10" ry="5"/></g>
          <path d="M44 74l-16-3m17 11-13 5m112-13 15-4m-16 12 12 5M65 51l7-3m42 0 7 3" stroke-width="2.5"/>
          <g v-if="pose < 2 && reaction !== 'pet'" class="eyes" fill="#503328">
            <g v-for="x in [70,116]" :key="x"><ellipse :cx="x" cy="66" rx="6" ry="9"/><circle :cx="x-2" cy="63" r="2.7" fill="white" stroke="none"/></g>
          </g>
          <path v-else-if="pose === 3 && reaction !== 'pet'" d="M59 70h21m25 0h22M67 73h5m43 0h5" stroke-width="5"/>
          <path v-else :d="pose === 2 ? 'M58 68q11-8 22 0m26 0q11-8 22 0' : 'M59 70q10 10 20 0m28 0q10 10 20 0'" fill="none" stroke-width="4.6"/>
          <g v-if="look.accessory==='bow'" transform="translate(133 40) rotate(19)" stroke-width="2.6">
            <path d="M0 0Q-23-21-19 1T0 0Q23-22 20 2T0 0" fill="#ed8085"/>
            <circle r="5" fill="#ffd37b"/>
          </g>
          <g v-if="look.accessory==='flower'" transform="translate(132 40)" stroke-width="1.6">
            <ellipse v-for="n in 6" :key="n" :transform="'rotate('+n*60+')'" cy="-9" rx="6" ry="9" fill="#fff9ef"/>
            <circle r="6" fill="#ffc65d"/>
          </g>
          <path v-if="look.accessory==='crown'" d="M77 28L73 9L86 17L94 3L104 17L117 8L113 29Q95 25 77 28Z" fill="#ffcb4d" stroke-width="2.7"/>
          <g v-if="festival==='圣诞'" transform="translate(69 27) rotate(-12)" stroke-width="2">
            <path d="M-17 1Q-15-29 12-16L24-10Q12-9 16 1Z" fill="#d4544c"/>
            <rect x="-21" y="-3" width="40" height="9" rx="4" fill="white"/><circle cx="24" cy="-9" r="6" fill="white"/>
          </g>
          <g v-else-if="festival" transform="translate(57 36)" stroke-width="2">
            <path v-if="festival==='万圣节'" d="M-19-3L-8-9L-4-29L10-6L19 2Z" fill="#77528c"/>
            <path v-else d="M0-14L4-4L15-3L7 4L10 14L0 8L-10 14L-7 4L-15-3L-4-4Z" fill="#ffce5c"/>
          </g>
          <g v-if="studying" stroke-width="3" fill="#b3e7e433" stroke="#294e53">
            <circle cx="70" cy="67" r="16"/><circle cx="116" cy="67" r="16"/>
            <path d="M86 65q7-5 14 0m-46-3-15-4m93 4 15-4" fill="none"/>
          </g>
          <g v-if="look.accessory==='medal'" transform="translate(96 108)" stroke-width="2">
            <path d="M-21-5L0 12L21-5" fill="none" stroke="#ca6752" stroke-width="6"/>
            <circle cy="10" r="13" fill="#ffcc62"/><path d="M-6 10h12M0 4v12"/>
          </g>
          <g v-if="look.accessory==='halo'" stroke="#e39b29" fill="none"><ellipse cx="94" cy="13" rx="43" ry="9"/><path d="M129 5v15m-8-8h16"/></g>
          <path d="M91 73h4l-2 2Z" stroke="#bd614a"/>
          <ellipse v-if="pose === 2 && reaction !== 'pet'" class="yawn" cx="93" cy="88" rx="11" ry="14" fill="#ef9277"/>
          <path v-else-if="pose < 2" d="M83 79q6 6 10-2 4 8 10 2M87 82q6 17 12 0" stroke-width="2.5" fill="#ff967e"/>
          <path v-else d="M90 86q3-3 7 0" stroke-width="2"/>
        </g>
        </g>
      </g>
    </g>
    <g v-if="pose === 1">
      <path d="M70 115Q91 107 111 122Q133 107 151 111L145 144L111 154L70 144Z"/>
      <path d="M64 118Q90 115 110 127Q133 114 155 114L149 150L108 161L69 152Z" fill="#408878"/>
      <path d="M110 128l-2 30M76 126l24 5m20 0 24-9" stroke="#ffeabf" stroke-width="2" stroke-dasharray="4"/>
      <ellipse cx="69" cy="138" rx="14" ry="12"/><ellipse cx="151" cy="135" rx="10" ry="12"/>
    </g>
    <g v-if="pose === 0">
      <path class="paw" d="M106 122C153 118 146 72 165 91Q181 111 130 139"/>
      <g v-if="!waving" class="yarn"><circle cx="177" cy="52" r="18" fill="#8cc9b3"/>
        <path d="M161 54q13-15 30-12M165 64q12-16 29-15M175 54q1 8 11 12m-17-6 9 10" stroke-width="2" fill="none"/>
      </g>
      <path d="M19 65l7 8m-14 3 8 4m142-59 4 6m14-13-2 10" stroke="#eea347" stroke-width="4"/>
    </g>
    <g v-if="reaction === 'write' || studying" class="pencil" :class="{studying}" stroke-width="2">
      <path d="M109 145l4-13 35-34 8 8-35 34Z" fill="#ffc65d"/>
      <path d="M113 132l8 8m20-35 8 8"/>
      <path d="M108 145l4-5 2 2Z" fill="#603e33"/>
    </g>
    <path v-if="pose === 2" class="paw" d="M60 139C39 122 67 76 82 85Q99 94 74 125"/>
    <g :transform="resting ? 'translate(-29 0)' : ''">
      <path v-for="x in [67,120]" :class="x===67?'foot-l':'foot-r'" :key="x" :transform="'translate('+x+' 155)'" d="M-15 3C-17-15 14-15 15 2Q16 12-1 10Q-16 11-15 3ZM-4 9v-5m9 5v-5" stroke-width="3"/>
    </g>
    <g v-if="pose===4 && look.days>=14" class="dream" stroke-width="2">
      <path d="M146 44q16-22 32-4l13-9v24l-13-8q-16 17-32-3Z" fill="#ffb673"/>
      <circle cx="155" cy="42" r="1.8"/>
    </g>
    <path v-if="pose === 4" class="sleep"  d="M68 53h12L69 64h12m10-27h15L92 51h15m9-33h19l-18 16h19" fill="none"/>
    </g>
    <path v-if="reaction === 'pet' && pose !== 4" class="heart" fill="#ff8873" stroke="#9a4439" stroke-width="2"
      d="M166 43C131 23 161 10 166 24C177 7 197 27 166 43Z"/>
    <path v-if="reaction === 'pet' && pose === 4" d="M115 56l2-8m5 13 8-5" stroke="#f3b65f"/>
    <g v-if="reaction === 'celebrate'" class="stars" stroke="#e89932" fill="#ffe17f" stroke-width="2">
      <path v-for="(pos,i) in ['16 35','177 25','184 133','40 96']" :key="i" :transform="'translate('+pos+')'"
        d="M0-11Q2-2 10 0Q2 2 0 11Q-2 2-10 0Q-2-2 0-11Z"/>
    </g>
  </svg>
</template>

<style scoped>
.breath,.tail,.eyes,.yawn,.paw,.yarn {transform-box:fill-box;transform-origin:center bottom;animation:breathe 4s ease-in-out infinite}
.tail {animation-name:wag}
.eyes {animation:blink 5s infinite;transform-origin:center}
.yawn {animation-name:yawn;transform-origin:top}
.paw {animation:reach 3s infinite}
.yarn {animation:bounce 3s infinite}
@keyframes breathe {50% {transform:scaleY(.971)}}
@keyframes wag {50% {rotate:10deg}}
@keyframes blink {0%,90%,96%,100% {transform:scaleY(1)}93% {transform:scaleY(.06)}}
@keyframes yawn {0%,80%,100% {transform:scaleY(.3)}35%,48% {transform:scaleY(1)}}
@keyframes reach {25% {transform:translateY(-8px) rotate(-5deg)}}
@keyframes bounce {25% {transform:translateY(18px)}55% {transform:translateY(-10px) rotate(20deg)}}
[data-theme=dark] .sleep {stroke:#fff1d6}
.figure,.ear,.heart,.stars,.pencil {transform-box:fill-box;transform-origin:center bottom}
.figure {animation:settle .36s ease-out}
.pet:not(.sleeping) .breath {animation:nuzzle 1.2s ease-in-out}
.pet.sleeping .ear {animation:twitch .46s ease-in-out 2}
.heart {animation:heart 1.25s ease-out both}
.wave .paw,.celebrate .paw {animation:wave .48s ease-in-out 4}
.celebrate .figure {animation:hop .64s ease-in-out 3}
.stars {transform-origin:center;animation:shine .68s ease-in-out 3}
.pencil {transform-origin:left bottom;animation:write .36s ease-in-out 5}
@keyframes settle {from {opacity:.45;transform:scale(.97,.91)}}
@keyframes nuzzle {30%,70% {transform:rotate(6deg) translateY(3px)} 50% {transform:rotate(-3deg)}}
@keyframes twitch {50% {transform:skewX(20deg) scaleY(.72)}}
@keyframes heart {from {opacity:0;transform:translateY(20px) scale(.4)} 40%,72% {opacity:1} to {opacity:0;transform:translateY(-12px)}}
@keyframes wave {50% {transform:rotate(-32deg) translateY(-8px)}}
@keyframes hop {45% {transform:translateY(-9px)} 85% {transform:scale(1.04,.94)}}
@keyframes shine {50% {transform:scale(.89);opacity:.5}}
.pencil.studying {animation:notes 9s ease-in-out infinite}
@keyframes notes {
  0%,58%,100% {opacity:0;transform:translate(12px,-8px)}
  65%,73%,81%,89% {opacity:1;transform:translate(0)}
  69%,77%,85% {opacity:1;transform:translateX(8px) rotate(-10deg)}
}
@keyframes write {50% {transform:translateX(9px) rotate(-12deg)}}
.head{transform-origin:94px 95px;transition:rotate .3s ease}
.carry .figure{transform-origin:center top;animation:swing .65s ease-in-out infinite alternate}
.land .figure{animation:land .55s ease-out}
.wave .breath{animation:stretch 1.7s ease-in-out}
.walk .figure{animation:stride .36s ease-in-out infinite}
.walk .foot-l,.walk .foot-r{animation:step .72s infinite}
.walk .foot-r{animation-delay:-.36s}
.dream{animation:dream 3s ease-in-out infinite}
@keyframes stretch{45%{transform:translateY(-2px) scaleY(1.045)}}
@keyframes swing{from{transform:rotate(-8deg) scaleY(1.05)}to{transform:rotate(8deg) scaleY(1.05)}}
@keyframes land{0%{transform:translateY(-8px)}35%{transform:scale(1.08,.82)}70%{transform:scale(.97,1.05)}}
@keyframes stride{50%{transform:translateY(-4px)}}
@keyframes step{25%{translate:6px -10px}75%{translate:-6px 0}}
@keyframes dream{50%{transform:translate(-6px,-12px) rotate(4deg)}}
.paused * {animation-play-state:paused !important}
.still * {animation:none !important}
@media (prefers-reduced-motion:reduce){svg * {animation:none !important}}
</style>
