import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, nextTick, reactive, ref, type EffectScope } from 'vue'
import { dateKeyInTimezone } from '@web/utils/helpers'
import { defaultCat } from '@web/utils/companion'
import {useTodayPlan} from './todayPlan'
import { petEnabled, petOptions, hiddenUntil, restorePet, usePetBridge, type Command } from './catPet'

const native = vi.hoisted(()=>({
  invoke:vi.fn().mockResolvedValue(undefined),
  emitTo:vi.fn().mockResolvedValue(undefined),
  start:vi.fn(),
  complete:vi.fn().mockResolvedValue(true),
  showMainWindow:vi.fn().mockResolvedValue(undefined),
}))
let receive:(e:{payload:Command})=>void
let dispose:()=>void
let scope:EffectScope
const item={id:19,title:'整理笔记',status:'pending',sourceTeamTaskId:0,progressTrackingEnabled:false}
const app=reactive({
  profile:{id:41,timezone:'Asia/Shanghai'},
  fatigueDaily:null,
  today:{date:'',personalSchedules:[{...item}]},
  request:async()=>defaultCat(),setScheduleStatus:native.complete,
})
vi.mock('vue',async load=>({...await load<typeof import('vue')>(),onUnmounted:(fn:()=>void)=>{dispose=fn}}))
vi.mock('@web/stores/app',()=>({useAppStore:()=>app}))
vi.mock('../stores/focus',()=>({useFocus:()=>({
  phase:ref('idle'),paused:ref(false),remainingSec:ref(0),running:ref(false),start:native.start,
})}))
vi.mock('./native',()=>({runningInTauri:true,showMainWindow:native.showMainWindow}))
vi.mock('@tauri-apps/api/core',()=>({invoke:native.invoke}))
vi.mock('@tauri-apps/api/event',()=>({
  emitTo:native.emitTo,
  listen:async (_:string,callback:typeof receive)=>{receive=callback;return ()=>{}},
}))
const send=(action:string,id=19,owner=41)=>receive({payload:{action,id,owner}})
const openHouse=vi.fn()
const openPlanner=vi.fn()
describe('桌面猫猫与主窗口',()=>{
  beforeEach(async()=>{
    vi.useFakeTimers()
    vi.clearAllMocks()
    vi.stubGlobal('window',globalThis)
    const prefs=new Map([['dayliane.pet:41','on']])
    vi.stubGlobal('localStorage',{getItem:(key:string)=>prefs.get(key),setItem:(key:string,v:string)=>prefs.set(key,v)})
    app.today.date=dateKeyInTimezone(Date.now(),'Asia/Shanghai')
    app.today.personalSchedules=[{...item}]
    app.profile.id=41
    scope=effectScope()
    scope.run(()=>usePetBridge(openHouse,openPlanner))
    await vi.advanceTimersByTimeAsync(0)
  })
  afterEach(async()=>{
    dispose()
    scope.stop()
    petEnabled.value=false
    await vi.advanceTimersByTimeAsync(0)
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })
  it('仅为开启桌宠的账号显示窗口，切换后忽略旧命令',async()=>{
    expect(native.invoke).toHaveBeenCalledTimes(1)
    expect(native.invoke).toHaveBeenCalledWith('pet_toggle',{show:true})
    app.profile.id=42
    await vi.advanceTimersByTimeAsync(0)
    expect(petEnabled.value).toBe(false)
    expect(native.invoke).toHaveBeenLastCalledWith('pet_toggle',{show:false})
    send('complete')
    expect(native.complete).not.toHaveBeenCalled()
  })
  it('只允许完成当前的普通个人日程',async()=>{
    send('complete',18)
    send('complete',19,42)
    const target=app.today.personalSchedules[0]
    target.sourceTeamTaskId=6
    send('complete')
    target.sourceTeamTaskId=0
    target.progressTrackingEnabled=true
    send('complete')
    expect(native.complete).not.toHaveBeenCalled()
    target.progressTrackingEnabled=false
    send('complete')
    send('complete')
    expect(native.complete).toHaveBeenCalledTimes(1)
    expect(native.complete).toHaveBeenCalledWith({id:19},'complete')
  })
  it('与快捷时间轴共用跳过状态，按日期隔离',async()=>{
    app.today.personalSchedules.push({...item,id:20,title:'下一项'})
    const date=ref(app.today.date)
    const plan=useTodayPlan(date,ref(Date.now()))
    plan.skipped.value=[19]
    await nextTick()
    expect(native.emitTo).toHaveBeenLastCalledWith('cat-pet','pet:state',expect.objectContaining({id:20}))
    send('focus',19)
    expect(native.start).not.toHaveBeenCalled()
    date.value='2024-01-01'
    expect(plan.skipped.value).toEqual([])
    date.value=app.today.date
    plan.skipped.value=[]
  })
  it('允许提前恢复并保存缩放和穿透偏好',async()=>{
    receive({payload:{action:'hide',owner:41,minutes:60}})
    expect(hiddenUntil.value-Date.now()).toBe(3600000)
    restorePet()
    await vi.advanceTimersByTimeAsync(0)
    expect(native.invoke).toHaveBeenLastCalledWith('pet_toggle',{show:true})
    petOptions.value.percent=150
    petOptions.value.passthrough=true
    expect(native.invoke).toHaveBeenLastCalledWith('pet_environment',{autoHide:true,passthrough:true})
    expect(JSON.parse(localStorage.getItem('dayliane.pet.settings:41')!).percent).toBe(150)
  })
  it('电脑空闲五分钟后打盹，恢复操作后醒来',async()=>{
    native.invoke.mockResolvedValueOnce(305)
    await vi.advanceTimersByTimeAsync(3000)
    expect(native.emitTo).toHaveBeenLastCalledWith('cat-pet','pet:state',expect.objectContaining({pose:4}))
    await vi.advanceTimersByTimeAsync(3000)
    expect(native.emitTo).toHaveBeenLastCalledWith('cat-pet','pet:state',expect.objectContaining({pose:-1}))
  })
  it('下一项变更时拒绝过期专注请求，助手在主窗口打开',async()=>{
    send('focus',18)
    expect(native.start).not.toHaveBeenCalled()
    send('focus')
    expect(native.start).toHaveBeenCalledWith({kind:'schedule',id:19,title:'整理笔记'})
    send('planner')
    await nextTick()
    expect(native.showMainWindow).toHaveBeenCalledOnce()
    expect(openPlanner).toHaveBeenCalledOnce()
  })
  it('临时隐藏 15 分钟后恢复，退出账号后不再弹出',async()=>{
    send('hide')
    await vi.advanceTimersByTimeAsync(899999)
    expect(native.invoke).toHaveBeenLastCalledWith('pet_toggle',{show:false})
    await vi.advanceTimersByTimeAsync(1)
    expect(native.invoke).toHaveBeenLastCalledWith('pet_toggle',{show:true})
    send('hide')
    app.profile.id=0
    await vi.advanceTimersByTimeAsync(900000)
    expect(native.invoke).toHaveBeenLastCalledWith('pet_toggle',{show:false})
  })
})
