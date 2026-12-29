import {describe, expect, it} from 'vitest'
import {catProfile, companionPose, connectCat, defaultCat, occasion, petCat, skyFor, todayPose, type Cat, type CatRequest} from './companion'

describe('猫猫陪伴',()=>{
  const date='2026-12-28'
  it('预测负荷以 50、70、85、100 分切换动作',()=>{
    expect([49,50,69,70,84,85,99,100].map(n=>companionPose(null,n))).toEqual([0,1,1,2,2,3,3,4])
  })
  it('当天自评优先，即使与负荷预测相反',()=>{
    expect([0,12,13,37,38,62,63,87,88,100].map(n=>companionPose(n,100))).toEqual([0,0,1,1,2,2,3,3,4,4])
  })
  it('跨日、未跟踪和无数据回到中性状态，忽略昨日自评',()=>{
    const day={localDate:date,predictedScore:100,survey:{localDate:'2026-12-27',score:0}}
    expect(todayPose(day,date)).toBe(4)
    expect(todayPose({...day,dynamicScore:0},date)).toBe(0)
    expect(todayPose(day,'2026-12-29')).toBe(-1)
    expect(todayPose({...day,trackingEnabled:false},date)).toBe(-1)
    expect(todayPose({...day,featureEnabled:false},date)).toBe(-1)
    expect(todayPose(null,date)).toBe(-1)
  })
  it('节日按账号日历日期，晴、云、雨、雪分别展示',()=>{
    expect(['01-01','10-31','12-24','12-25','12-31','02-01'].map(d=>occasion('2026-'+d))).toEqual(['新年','万圣节','圣诞','圣诞','跨年',''])
    expect([0,1,3,45,51,71,85,95].map(skyFor)).toEqual(['clear','clear','cloud','cloud','rain','snow','snow','rain'])
  })
  it('旧账号响应不能覆盖新账号，同一天只提交一次互动',async()=>{
    let finish!:(value:Cat)=>void
    const deferred=new Promise<Cat>(resolve=>{finish=resolve})
    const first=connectCat(1001,(()=>deferred) as CatRequest)
    let visits=0
    const request:CatRequest=async<T>(path:string)=>{
      if(path==='/companion/pet')visits++
      return {...defaultCat(),name:'小雪',days:visits,lastVisit:visits?date:null} as T
    }
    await connectCat(1002,request)
    finish({...defaultCat(),name:'小橘'})
    await first
    expect(catProfile.value.name).toBe('小雪')
    expect(await Promise.all([petCat(request,date),petCat(request,date)])).toEqual([true,false])
    expect(await petCat(request,date)).toBe(false)
    expect(visits).toBe(1)
    await connectCat(0,request)
    expect(catProfile.value).toEqual(defaultCat())
  })
})
