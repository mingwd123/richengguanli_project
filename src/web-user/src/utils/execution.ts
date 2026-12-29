import { reactive, watch, onScopeDispose } from 'vue'

export type Kind = 'schedule' | 'team_task'
export type Target = { kind:Kind; id:number }
export type Step = { label:string; done:boolean }
export type Sheet = { version:number; notes:string; steps:Step[] }
export type Round = { startedAt:number; minutes:number }
export type Snapshot = { sheet:Sheet; rounds:Round[]; conflict:boolean }
export type Request = <T>(path:string, options?:RequestInit)=>Promise<T>

type Cache = {
  sheet:Sheet
  dirty:boolean
  base?:Sheet
  remote?:Sheet
  backup?:Sheet
  rounds:Round[]
  queue:Round[]
  imported?:boolean
}

const prefix = (owner:number) => 'dayliane.execution.v2.' + owner + '.'
const entries = new Map<string, ReturnType<typeof createEntry>>()
const blank = ():Cache => ({sheet:{version:0,notes:'',steps:[]},dirty:false,rounds:[],queue:[]})
const copy = (s:Sheet):Sheet => ({...s,steps:s.steps.map(step=>({...step}))})
const same = (a:Sheet,b:Sheet) => a.notes===b.notes && a.steps.length===b.steps.length &&
  a.steps.every((s,i)=>s.label===b.steps[i].label && s.done===b.steps[i].done)

export function combineRounds(...lists:Round[][]) {
  return [...new Map(lists.flat().map(r=>[r.startedAt,r])).values()].sort((a,b)=>b.startedAt-a.startedAt)
}

export function merged(local:Sheet, remote:Sheet, base?:Sheet):Sheet {
  const notes = local.notes===base?.notes ? remote.notes : remote.notes===base?.notes || local.notes===remote.notes ? local.notes : [remote.notes,local.notes].filter(Boolean).join('\n\n')
  // A change to just the notes must not undo another device's checkmarks or deletions.
  if(base){
    const unchanged=(s:Sheet)=>same({...s,notes:base.notes},base)
    if(unchanged(local))return {...remote,notes}
    if(unchanged(remote))return {...local,version:remote.version,notes}
  }
  // Both checklists changed. Preserve repeated steps and differing completion states.
  const remaining = [...remote.steps]
  const extra = local.steps.filter(step=>{
    const i=remaining.findIndex(s=>s.label===step.label && s.done===step.done)
    if(i<0)return true
    remaining.splice(i,1)
    return false
  })
  return {version:remote.version,notes,steps:[...remote.steps,...extra]}
}
export const fits = (s:Sheet) => s.notes.length<=8000 && s.steps.length<=100 &&
  s.steps.every(v=>v.label.trim() && v.label.length<=200 && typeof v.done==='boolean')

function createEntry(owner:number, target:Target, key:string, request:Request) {
  const path='/execution/'+owner+'/'+target.kind+'/'+target.id
  const status=reactive({busy:false, error:'', storageError:false, ready:false, removed:false})
  let cached=blank()
  try {
    const raw=localStorage.getItem(key)
    if(raw)cached=JSON.parse(raw)
  } catch { status.storageError=true }
  const data=reactive(cached)
  let timer:ReturnType<typeof setTimeout> | undefined
  let again=false

  function persist(){
    try {
      if(!status.removed)localStorage.setItem(key,JSON.stringify(data))
      status.storageError=false
    } catch { status.storageError=true }
  }

  function edit(sheet:Sheet) {
    if(!data.dirty)data.base=copy(data.sheet)
    data.sheet=sheet
    data.dirty=true
    persist()
    clearTimeout(timer)
    timer=setTimeout(sync,600)
  }

  function resolve(choice:'local'|'remote'|'merge') {
    const remote=data.remote
    if(!remote)return
    const local=data.sheet
    const next=choice==='merge'?merged(local,remote,data.base):choice==='remote'?remote:{...local,version:remote.version}
    if(!fits(next))return
    data.backup=copy(choice==='remote'?local:remote)
    data.remote=undefined
    data.sheet=next
    data.dirty=!same(next,remote)
    data.base=data.dirty?copy(remote):undefined
    persist()
    void sync()
  }

  function enqueue(rounds:Round[]){
    data.queue=combineRounds(data.queue,rounds)
    persist()
    void sync()
  }

  async function sync(){
    if(status.removed)return
    if(status.busy){again=true;return}
    clearTimeout(timer)
    status.busy=true
    try {
      const batch=data.queue.slice(0,100)
      const sent=!batch.length && data.dirty && !data.remote ? copy(data.sheet) : undefined
      const result=await request<Snapshot>(path+(batch.length?'/focus':''),
        batch.length ? {method:'POST',body:JSON.stringify(batch)} :
        sent ? {method:'PUT',body:JSON.stringify(sent)} : undefined)
      if(!result?.sheet || !Array.isArray(result.rounds))throw new Error('Invalid execution response')
      if(batch.some(r=>!result.rounds.some(v=>v.startedAt===r.startedAt)))throw new Error('Missing focus receipt')
      const server=result.sheet
      data.rounds=result.rounds
      data.queue=data.queue.filter(r=>!result.rounds.some(v=>v.startedAt===r.startedAt))
      if(!data.dirty || same(data.sheet,server)){
        data.sheet=server
        data.dirty=false
        data.base=undefined
        data.remote=undefined
      } else if(sent && !result.conflict) {
        // New keystrokes while the PUT was in flight belong to the accepted revision.
        data.sheet.version=server.version
        data.base=copy(server)
      } else if(server.version!==data.sheet.version) {
        data.remote=server
      }
      status.ready=true
      status.error=''
      persist()
      if((data.dirty&&!data.remote) || (batch.length && data.queue.length))again=true
    } catch(e:any) {
      if(e?.code===404 && /日程不存在或不可访问|team task not found/.test(e.message)){
        status.removed=true
        Object.assign(data,blank(),{remote:undefined,backup:undefined,base:undefined})
        entries.delete(key)
        try{localStorage.removeItem(key)}catch{}
      } else {
        status.error=e?.code===403?'账号或任务权限已变更':e?.code===400?e.message:
          (data.dirty||data.queue.length?'待同步':'未连接')
      }
    } finally {
      status.busy=false
      if(again){again=false;void sync()}
    }
  }
  return {data,status,edit,resolve,enqueue,sync}
}

export function execution(owner:number,target:Target,request:Request){
  const key=prefix(owner)+target.kind+'.'+target.id
  if(!entries.has(key))entries.set(key,createEntry(owner,target,key,request))
  return entries.get(key)!
}

export function cachedExecution(owner:number,kind:Kind,id:number) {
  const key=prefix(owner)+kind+'.'+id
  try{return owner>0 && (!!localStorage.getItem(key)||entries.has(key))}catch{return entries.has(key)}
}

// Flush drafts even when the user has left the detail view or restarted the app.
export function useExecutionRetry(owner:()=>number,request:Request){
  const retry=()=>resumeExecution(owner(),request)
  watch(owner,retry)
  if(typeof window==='undefined' || typeof window.addEventListener!=='function' || typeof document==='undefined')return
  window.addEventListener('online',retry)
  const timer=window.setInterval(()=>{if(!document.hidden && navigator.onLine)retry()},60000)
  onScopeDispose(()=>{
    window.removeEventListener('online',retry)
    clearInterval(timer)
  })
}

export function resumeExecution(owner:number,request:Request) {
  if(!owner)return
  const start=prefix(owner)
  try {
    for(let i=0;i<localStorage.length;i++){
      const key=localStorage.key(i)
      if(!key?.startsWith(start)||entries.has(key))continue
      const match=/^(schedule|team_task)\.(\d+)$/.exec(key.slice(start.length))
      if(!match)continue
      const cached:Cache=JSON.parse(localStorage.getItem(key)!)
      if(cached.dirty || cached.queue.length)execution(owner,{kind:match[1] as Kind,id:Number(match[2])},request)
    }
  } catch { /* In-memory drafts can still be sent. */ }
  for(const [key,entry] of entries){
    if(key.startsWith(start) && ((entry.data.dirty && !entry.data.remote) || entry.data.queue.length))void entry.sync()
  }
}

export function legacyExecution(owner:number,target:Target){
  try{
    const key=['dayliane.execution',owner,target.kind,target.id].join('.')
    const raw=JSON.parse(localStorage.getItem(key)||'null')
    const sheet:Sheet={version:0,notes:raw?.notes||'',steps:raw?.steps||[]}
    const records=JSON.parse(localStorage.getItem('dayliane_desktop_focus_records:'+owner)||'[]')
    const rounds:Round[]=records.filter((r:any)=>r.finished && r.target?.kind===target.kind && r.target?.id===target.id)
      .map((r:any)=>({startedAt:Date.parse(r.startedAt),minutes:r.actualMinutes}))
      .filter((r:Round)=>Number.isFinite(r.startedAt)&&Number.isInteger(r.minutes)&&r.minutes>0)
    return {sheet,rounds}
  }catch{return null}
}
