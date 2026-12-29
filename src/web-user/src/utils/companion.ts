import { ref } from 'vue'

export type Cat = {name:string;coat:string;accessory:string;days:number;lastVisit:string|null;personality:string;room:string;xp:number}
export type CatRequest = <T>(path:string,options?:RequestInit)=>Promise<T>
export const coats = [
  ['ginger','奶橘','#ffbc75','#e59349','#fff6e6'],
  ['mist','雾蓝','#96b2c6','#5f839e','#edf5fb'],
  ['cocoa','可可','#ac7964','#865140','#ffebd9'],
  ['snow','雪白','#ded8d2','#ac9a95','#fffefa'],
]
export const accessories = [
  {key:'scarf',label:'星星巾',days:0},{key:'bow',label:'蝴蝶结',days:0},
  {key:'none',label:'无配饰',days:0},{key:'flower',label:'小雏菊',days:3},{key:'crown',label:'皇冠',days:7},
  {key:'medal',label:'百日勋章',days:100},{key:'halo',label:'周年星环',days:365},
]
export function occasion(date:string) {
  const key=date.slice(5)
  if (key==='01-01') return '新年'
  if (key==='10-31') return '万圣节'
  if (key==='12-24'||key==='12-25') return '圣诞'
  if (key==='12-31') return '跨年'
  return ''
}
export const defaultCat = ():Cat=>({name:'黛黛',coat:'ginger',accessory:'scarf',days:0,lastVisit:null,personality:'gentle',room:'classic',xp:0})
export const catProfile = ref<Cat>(defaultCat())
export const catOwner = ref(0)
export const catQuiet = ref(false)
export function setQuiet(value:boolean) {
  catQuiet.value=value
  try {localStorage.setItem('cat-quiet:'+catOwner.value,String(value))} catch { /* Session only. */ }
}
let sequence=0
let initialized=false
let touching=false
export async function connectCat(uid:number,request:CatRequest,force=false){
  if(catOwner.value!==uid) {
    catOwner.value=uid
    catProfile.value=defaultCat()
    initialized=false
    touching=false
    catQuiet.value=false
    sequence++
    try {catQuiet.value=localStorage.getItem('cat-quiet:'+uid)==='true'} catch { /* Session only. */ }
  }
  if (!uid || (initialized && !force)) return
  const version=++sequence
  const data=await request<Cat>('/companion')
  if(version===sequence){catProfile.value=data;initialized=true}
}
export async function saveCat(request:CatRequest,look:Cat){
  const version=++sequence
  const {name,coat,accessory,personality,room}=look
  const data=await request<Cat>('/companion',{method:'PUT',body:JSON.stringify({name,coat,accessory,personality,room})})
  if(version===sequence){catProfile.value=data;initialized=true}
}
export async function petCat(request:CatRequest,date:string){
  if (!catOwner.value || touching || catProfile.value.lastVisit===date) return false
  const uid=catOwner.value
  touching=true
  const version=++sequence
  try{
    const data=await request<Cat>('/companion/pet',{method:'POST',body:'{}'})
    if(version!==sequence)return false
    const gained=data.days>catProfile.value.days
    catProfile.value=data
    initialized=true
    return gained
  }finally{if(uid===catOwner.value)touching=false}
}
export async function catMessage(request:CatRequest){
  return request<{message:string;model:string}>('/companion/message',{method:'POST',body:'{}'})
}
export type Sky='clear'|'cloud'|'rain'|'snow'
export function skyFor(code:number):Sky {
  if ([71,73,75,77,85,86].includes(code)) return 'snow'
  if (code>=51) return 'rain'
  return code>1?'cloud':'clear'
}
export function companionPose(rating?:number|null,load?:number|null) {
  if(rating!=null)return rating>=88?4:rating>=63?3:rating>=38?2:rating>=13?1:0
  return load==null?-1:load>=100?4:load>=85?3:load>=70?2:load>=50?1:0
}

type Day = {
  localDate:string; featureEnabled?:boolean; trackingEnabled?:boolean
  survey?:{score?:number;localDate?:string}; predictedScore?:number; dynamicScore?:number
}
export function todayPose(day:Day|null|undefined,date:string) {
  if(!day || day.localDate!==date || day.featureEnabled===false || day.trackingEnabled===false)return -1
  if(day.dynamicScore!=null)return companionPose(day.dynamicScore)
  const survey=day.survey
  return companionPose(!survey?.localDate || survey.localDate===date ? survey?.score : undefined, day.predictedScore)
}

export const personalities=[
  {key:'gentle',name:'温柔',seconds:35,line:'慢慢来呀，我在这儿陪你。',rest:'辛苦啦，喝口水再继续吧。'},
  {key:'lively',name:'活泼',seconds:18,line:'来啦来啦！一起玩毛线球吧！',rest:'起来伸个大懒腰吧！'},
  {key:'aloof',name:'高冷',seconds:80,line:'嗯。给你留了个位置。',rest:'歇一会儿。我等你。'},
  {key:'sleepy',name:'慵懒',seconds:50,line:'呼噜……靠过来晒会儿太阳吧。',rest:'眼睛也该休息一会儿啦。'},
  {key:'disciplined',name:'自律',seconds:45,line:'一起选一件事，专心做一会儿吧。',rest:'这一轮结束，记得留点恢复时间。'},
]
export const character=(key:string)=>personalities.find(p=>p.key===key)??personalities[0]
export const milestones=[[3,'小雏菊'],[7,'皇冠'],[14,'梦中小鱼'],[30,'森林小屋'],[60,'小夜灯'],[100,'百日勋章'],[365,'周年星环']] as const
export const growth=(xp:number)=>({
  level:1+Math.floor(xp/50), progress:xp%50,
  stage:xp>=500?'形影不离':xp>=150?'默契搭档':xp>=50?'熟悉彼此':'初次相遇'
})
