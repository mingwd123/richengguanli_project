import {expect,it,vi} from 'vitest'
import {catOwner,type CatRequest,character,growth} from './companion'
import {diaryText,flushRounds,logRound} from './catDiary'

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
it('社区分享文本仅包含三项汇总，不附带自评',()=>{
  expect(diaryText({focus:25,completed:3,rests:1,visited:true,score:95})).toBe('完成 3 项日程，专注 25 分钟，休息 1 次。')
})
it('成长分段与性格回退',()=>{
  expect(growth(49).level).toBe(1)
  expect(growth(50)).toMatchObject({level:2,progress:0})
  expect(character('unknown').key).toBe('gentle')
  expect(character('aloof').seconds).toBeGreaterThan(character('lively').seconds)
})
