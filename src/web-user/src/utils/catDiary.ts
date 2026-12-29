import { ref, watch, type Ref } from 'vue'
import { catOwner, type CatRequest } from './companion'

export type Entry={visited:boolean;completed:number;focus:number;rests:number;score:number|null}
type Round={kind:'rest'|'focus';endedAt:number;minutes:number}
const key=(uid:number)=>'dayliane.cat.queue:'+uid
const buffers=new Map<number,Round[]>()
const sending=new Map<number,Promise<void>>()
export const revision=ref(0)
export const hasPending=ref(false)
// Opening the house already loads the profile. While it stays open, defer
// refreshes until the current action finishes so they cannot cancel a save.
export function watchRoundGrowth(isOpen:Ref<boolean>,busy:Ref<string>,refresh:()=>void){
  let seen=revision.value
  return watch([revision,isOpen,busy],([current,open,action])=>{
    if(!open){seen=current;return}
    if(action || current===seen)return
    seen=current
    refresh()
  })
}

function buffer(uid:number){
  if(!buffers.has(uid)){
    let rows:Round[]=[]
    try{
      const data=JSON.parse(localStorage.getItem(key(uid))||'[]')
      if(Array.isArray(data))rows=data.filter(r=>r?.endedAt>Date.now()-30*86400000)
    }catch{}
    buffers.set(uid,rows)
  }
  return buffers.get(uid)!
}
function persist(uid:number){
  const rows=buffer(uid)
  if(uid===catOwner.value)hasPending.value=!!rows.length
  try{localStorage.setItem(key(uid),JSON.stringify(rows))}catch{}
}
export function logRound(uid:number,request:CatRequest,kind:Round['kind'],endedAt:number,minutes:number){
  const rows=buffer(uid)
  if(!rows.some(r=>r.endedAt===endedAt&&r.kind===kind))rows.push({kind,endedAt,minutes})
  persist(uid)
  void flushRounds(uid,request)
}
export function flushRounds(uid:number,request:CatRequest):Promise<void>{
  const current=sending.get(uid)
  if(current)return current
  const rows=buffer(uid)
  const job=Promise.resolve().then(async()=>{
    while(rows.length && uid===catOwner.value){
      const r=rows[0]
      if(r.endedAt>Date.now()-30*86400000){
        try{
          await request('/companion/round',{method:'POST',body:JSON.stringify(r)})
          if(uid===catOwner.value)revision.value++
        }catch(e:any){if(e?.code!==400)break}
      }
      rows.shift()
      persist(uid)
    }
  }).finally(()=>{sending.delete(uid);if(uid===catOwner.value)hasPending.value=!!rows.length})
  sending.set(uid,job)
  return job
}

export function diaryText(entry:Entry){
  return '完成 '+entry.completed+' 项日程，专注 '+entry.focus+' 分钟，休息 '+entry.rests+' 次。'
}
export function reflection(entry:Entry){
  if((entry.score??0)>=63)return '这一天有点累，给自己多留一点空白吧。'
  if(entry.focus && entry.rests)return '能专心做事，也记得停下来歇一歇，真好。'
  if(entry.focus)return '一段专注的小日子。下次也记得起来走走。'
  if(entry.completed)return '一件一件做完，也值得好好庆祝。'
  if(entry.rests)return '愿这一点休息，让你找回自己的节奏。'
  return entry.visited?'记得这一天，我们也见面了。':'谢谢你认真记下自己的感受。'
}
