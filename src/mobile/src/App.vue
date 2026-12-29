<script setup lang="ts">
import AppToast from '@/components/AppToast.vue'
import { onUnmounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { execution } from '@web/utils/execution'
import { completedTarget, type Companion } from '@/utils/companion'

const route=useRoute()
const auth=useAuthStore()
let timeout:number
// The home timer unmounts when the user returns to a task. Re-read its saved
// deadline so a later pause, stop or account change cannot credit the old round.
function checkFocus(){
  clearTimeout(timeout)
  const owner=auth.executionOwner
  if(!owner || route.path==='/')return
  const key='dayliane.companion.v1.'+owner
  try{
    const state:Companion=JSON.parse(localStorage.getItem(key)||'{}')
    const timer=state.focus
    if(!timer?.target || !timer.until || timer.reported)return
    const now=Date.now()
    if(timer.until>now){
      timeout=window.setTimeout(checkFocus,timer.until-now)
      return
    }
    const finished=completedTarget(timer,now)
    if(finished){
      execution(owner,finished.target,auth.authedRequest).enqueue([finished.round])
      timer.reported=true
      localStorage.setItem(key,JSON.stringify(state))
    }
  }catch{ /* The home timer also settles on resume. */ }
}
watch([()=>route.path,()=>auth.executionOwner],checkFocus,{flush:'post',immediate:true})
document.addEventListener('visibilitychange',checkFocus)
onUnmounted(()=>{
  clearTimeout(timeout)
  document.removeEventListener('visibilitychange',checkFocus)
})
</script>

<template>
  <router-view />
  <AppToast />
</template>
