import { computed, onUnmounted, ref, watch } from 'vue'
import { emitTo, listen } from '@tauri-apps/api/event'
import { invoke } from '@tauri-apps/api/core'
import { useAppStore } from '@web/stores/app'
import { dateKeyInTimezone } from '@web/utils/helpers'
import { catMessage, catProfile, catQuiet, character, connectCat, occasion, petCat, type Cat } from '@web/utils/companion'
import { useTodayPlan } from './todayPlan'
import { useFocus } from '../stores/focus'
import { runningInTauri, showMainWindow } from './native'

export const petEnabled=ref(false)
export const petError=ref('')
export const petBusy=ref(false)
const defaults=()=>({percent:100,passthrough:false,autoHide:true,walk:false})
export const petOptions=ref(defaults())
export const hiddenUntil=ref(0)
export function restorePet(){hiddenUntil.value=0}
export type PetState={
  options:ReturnType<typeof defaults>; history:string[]; night:boolean; celebration:number
  owner:number; cat:Cat; quiet:boolean; pose:number; festival:string
  phase:string; paused:boolean; seconds:number; title:string; id:number; canComplete:boolean
  message:string; pending:boolean
}
export type Command={action:string;owner?:number;id?:number;minutes?:number}

export function usePetBridge(openHouse:()=>void,openPlanner:()=>void){
  const store=useAppStore()
  const focus=useFocus()
  const owner=computed(()=>store.profile?.id||0)
  const message=ref('')
  const pending=ref(false)
  const now=ref(Date.now())
  const zone=computed(()=>store.profile?.timezone||'Asia/Shanghai')
  const date=computed(()=>dateKeyInTimezone(now.value,zone.value))
  const {pose,next}=useTodayPlan(date,now)
  const history=ref<string[]>([])
  const idle=ref(0)
  const celebration=ref(0)
  const night=computed(()=>{
    const hour=Number(new Intl.DateTimeFormat('en-GB',{hourCycle:'h23',hour:'2-digit',timeZone:zone.value}).format(now.value))
    return hour>=22||hour<6
  })
  const snapshot=computed<PetState>(()=>({
    options:petOptions.value,history:history.value,night:night.value,celebration:celebration.value,
    owner:owner.value,cat:catProfile.value,quiet:catQuiet.value,festival:occasion(date.value),
    pose:focus.phase.value==='break'?4:focus.phase.value==='work'?1:
      idle.value>=300?4:idle.value>=90 && pose.value<3?2:pose.value,
    phase:focus.phase.value,paused:focus.paused.value,seconds:focus.remainingSec.value,
    title:focus.running.value ? focus.target.value?.title||'' : next.value?.title||'',
    id:next.value?.id||0,canComplete:!!next.value&&!next.value.sourceTeamTaskId&&!next.value.progressTrackingEnabled,
    message:message.value,pending:pending.value,
  }))
  if(!runningInTauri)return pose
  let disposed=false
  let unlisten:(()=>void)|undefined
  let resetTimer:number|undefined
  let hiddenTimer:number|undefined
  function environment(){
    if(!petEnabled.value||hiddenUntil.value||!owner.value)return
    const {passthrough,autoHide}=petOptions.value
    void invoke<number>('pet_environment',{passthrough,autoHide})
      .then(seconds=>{idle.value=seconds||0})
      .catch(e=>petError.value=String(e))
  }
  const poll=window.setInterval(environment,3000)
  watch(petOptions,options=>{
    if(!owner.value||restoring)return
    localStorage.setItem('dayliane.pet.settings:'+owner.value,JSON.stringify(options))
    environment()
  },{deep:true,flush:'sync'})
  let restoring=false
  watch(hiddenUntil,(until,before)=>{
    if(!restoring && owner.value)localStorage.setItem('dayliane.pet.until:'+owner.value,String(until))
    clearTimeout(hiddenTimer)
    if(until){
      if(!restoring)toggle(false)
      hiddenTimer=window.setTimeout(restorePet,Math.max(1,until-Date.now()))
    }else if(!restoring && before && owner.value && petEnabled.value)toggle(true)
  },{flush:'sync'})

  let serial=Promise.resolve()
  const push=()=>{if(!hiddenUntil.value && petEnabled.value && owner.value) void emitTo('cat-pet','pet:state',snapshot.value).catch(()=>{})}
  function toggle(show:boolean){
    serial=serial.then(async()=>{
      petBusy.value=true
      try{await invoke('pet_toggle',{show});petError.value=''}
      catch(e){petError.value=String(e);if(show)petEnabled.value=false}
      finally{petBusy.value=false}
    })
  }
  function say(text:string){
    history.value=[text,...history.value].slice(0,8)
    message.value=text
    clearTimeout(resetTimer)
    resetTimer=window.setTimeout(()=>message.value='',20000)
  }
  async function handle({action,owner:uid,id,minutes}:Command){
    if(action==='ready'){push();environment();return}
    if(!petEnabled.value||!uid||uid!==owner.value)return
    if(action==='close'){petEnabled.value=false;return}
    if(action==='hide'){
      const delay=minutes===-1?new Date().setHours(24,0,0,0)-Date.now():
        (minutes===30||minutes===60?minutes:15)*60000
      hiddenUntil.value=Date.now()+delay
      return
    }
    if(action==='house'||action==='planner'){
      await showMainWindow()
      if(action==='planner')openPlanner()
      else openHouse()
      return
    }
    if(action==='rest'){focus.rest();return}
    if(action==='pause'){focus.toggle();return}
    if(action==='stop'){focus.stop();return}
    if(action==='focus'){
      const item=next.value
      if((item?.id||0)!==id)return push()
      focus.start(item?{kind:'schedule',id:item.id,title:item.title}:undefined)
      return
    }
    if(pending.value)return
    pending.value=true
    try{
      if(action==='ai'){
        const reply=await catMessage(store.request)
        if(uid===owner.value)say('AI · '+reply.message)
      }else if(action==='pet'){
        const visit=await petCat(store.request,date.value)
        if(uid===owner.value)say(visit?'今天的陪伴记下啦！':character(catProfile.value.personality).line)
      }else if(action==='complete' && id && id===next.value?.id && snapshot.value.canComplete && !focus.running.value){
        const ok=await store.setScheduleStatus({id},'complete')
        if(uid===owner.value && ok)celebration.value++
        if(uid===owner.value)say(ok?'完成啦，伸个懒腰吧！':'未能完成，请在日程中检查')
      }
    }catch(e:any){if(uid===owner.value)say(e?.message||'暂时无法连接')}
    finally{if(uid===owner.value)pending.value=false}
  }
  void listen<Command>('pet:action',e=>void handle(e.payload)).then(fn=>{if(disposed)fn();else unlisten=fn;push()})
  const tick=window.setInterval(()=>{if(petEnabled.value) now.value=Date.now()},30000)
  watch(owner,(id,previous)=>{
    restoring=true
    if(previous && petEnabled.value)toggle(false)
    clearTimeout(hiddenTimer)
    clearTimeout(resetTimer)
    history.value=[]
    idle.value=0
    celebration.value=0
    hiddenUntil.value=0
    petOptions.value=defaults()
    try{
      const data=JSON.parse(localStorage.getItem('dayliane.pet.settings:'+id)||'{}')
      petOptions.value={...defaults(),...data,percent:Math.min(200,Math.max(75,Number(data.percent)||100))}
    }catch{}
    message.value=''
    pending.value=false
    void connectCat(id,store.request).catch(()=>{})
    petEnabled.value=!!id && localStorage.getItem('dayliane.pet:'+id)==='on'
    const until=Number(localStorage.getItem('dayliane.pet.until:'+id))
    if(petEnabled.value && until>Date.now() && until-Date.now()<=86400000)hiddenUntil.value=until
    restoring=false
    if(petEnabled.value && !hiddenUntil.value)toggle(true)
  },{immediate:true})
  watch(petEnabled,show=>{
    if(!owner.value || restoring)return
    localStorage.setItem('dayliane.pet:'+owner.value,show?'on':'off')
    clearTimeout(hiddenTimer)
    hiddenUntil.value=0
    toggle(show)
  },{flush:'sync'})
  watch(focus.phase,(phase,previous)=>{
    if(petEnabled.value && phase==='break' && previous==='work')say(character(catProfile.value.personality).rest)
  })
  watch(snapshot,push,{deep:true})
  onUnmounted(()=>{
    disposed=true
    unlisten?.()
    clearInterval(tick)
    clearInterval(poll)
    clearTimeout(resetTimer)
    clearTimeout(hiddenTimer)
    if(petEnabled.value)toggle(false)
    void connectCat(0,store.request)
  })
  return computed(()=>snapshot.value.pose)
}
