import {nextTick,ref} from 'vue'
import {expect,it,vi} from 'vitest'
import {catOwner,type CatRequest,character,growth} from './companion'
import {diaryText,flushRounds,logRound,revision,watchRoundGrowth} from './catDiary'

it('本机暂存未上传的完整计时，仅在原账号下补传一次',async()=>{
  const end=Date.now()
  const request=vi.fn().mockRejectedValueOnce(new Error('离线')).mockResolvedValue(true)
  const send=request as CatRequest
  catOwner.value=77
  logRound(77,send,'focus',end,25)
  await flushRounds(77,send)
  catOwner.value=78
  await flushRounds(77,send)
  expect(request).toHaveBeenCalledTimes(1)
  catOwner.value=77
  logRound(77,send,'focus',end,25)
  await flushRounds(77,send)
  await flushRounds(77,send)
  expect(request).toHaveBeenCalledTimes(2)
  expect(JSON.parse(request.mock.calls[1][1].body)).toEqual({kind:'focus',endedAt:end,minutes:25})
  catOwner.value=0
})
it('只为当前账号成功同步的轮次刷新日记和成长值',async()=>{
  const uid=91
  catOwner.value=uid
  const initial=revision.value
  const request=vi.fn().mockRejectedValueOnce({code:400}).mockResolvedValue(true)
  const now=Date.now()
  logRound(uid,request,'rest',now-310000,5)
  await flushRounds(uid,request)
  expect(revision.value).toBe(initial)
  logRound(uid,request,'focus',now,15)
  await flushRounds(uid,request)
  expect(revision.value).toBe(initial+1)
  const delayed=vi.fn(async()=>{catOwner.value=92;return true})
  logRound(uid,delayed as CatRequest,'rest',now,5)
  await flushRounds(uid,delayed as CatRequest)
  expect(revision.value).toBe(initial+1)
  catOwner.value=0
})
it('小屋计时结束后更新成长，保存中合并刷新，关闭后不发起额外请求',async()=>{
  const open=ref(true), busy=ref(''), refresh=vi.fn()
  const stop=watchRoundGrowth(open,busy,refresh)
  try{
    revision.value++
    await nextTick()
    expect(refresh).toHaveBeenCalledTimes(1)
    busy.value='save'
    revision.value++
    await nextTick()
    revision.value++
    await nextTick()
    expect(refresh).toHaveBeenCalledTimes(1)
    busy.value=''
    await nextTick()
    expect(refresh).toHaveBeenCalledTimes(2)
    open.value=false
    revision.value++
    await nextTick()
    open.value=true
    await nextTick()
    expect(refresh).toHaveBeenCalledTimes(2)
  }finally{stop()}
})
it('成长等级和阶段分别按亲密度计算',()=>{
  expect([49,50,149,150,499,500].map(n=>growth(n).stage)).toEqual([
    '初次相遇','熟悉彼此','熟悉彼此','默契搭档','默契搭档','形影不离'
  ])
  expect(growth(500)).toMatchObject({level:11,progress:0})
})
it('社区分享文本仅包含三项汇总，不附带自评',()=>{
  expect(diaryText({focus:25,completed:3,rests:1,visited:true,score:95})).toBe('完成 3 项日程，专注 25 分钟，休息 1 次。')
})
it('成长分段与性格回退',()=>{
  expect(growth(49).level).toBe(1)
  expect(growth(50)).toMatchObject({level:2,progress:0})
  expect(character('unknown').key).toBe('gentle')
  expect(character('aloof').seconds).toBeGreaterThan(character('lively').seconds)
})
