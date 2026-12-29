import { describe, expect, it } from 'vitest'
import { todayMood, agenda } from '../src/utils/today'
import type { TodayOverview, FatigueSurveyToday } from '@web/types'

const day = (predictedScore: number, level: string) => ({
  date: '2026-12-26', fatigue: { predictedScore, level },
} as TodayOverview)
const survey = (score: number) => ({
  localDate: '2026-12-26', survey: { score }, profile: { surveyEnabled: true },
} as FatigueSurveyToday)

describe('今日猫咪', () => {
  it('直接沿用服务端档位，区分零分和无数据', () => {
    const levels = ['comfortable','full','tired','high','overloaded']
    for (const [score, pose] of [[0,0],[49,0],[50,1],[69,1],[70,2],[84,2],[85,3],[99,3],[100,4],[90,0]]) {
      expect(todayMood(day(score,levels[pose]))).toMatchObject({ score, pose, rated:false })
    }
    expect(todayMood(null)).toMatchObject({ score:undefined, pose:-1 })
  })
  it('动态疲劳为零时仍保留真实自评和预计负荷',()=>{
    const overview=day(90,'high')
    Object.assign(overview.fatigue!,{localDate:overview.date,dynamic:{score:0,rating:12}})
    expect(todayMood(overview,survey(12))).toMatchObject({score:0,rating:12,pose:0,rated:true,prediction:90})
  })
  it('自评优先且独立于预测分数', () => {
    for (const [score, pose] of [[0,0],[12,0],[13,1],[37,1],[38,2],[62,2],[63,3],[87,3],[88,4],[100,4]]) {
      expect(todayMood(day(90,'high'),survey(score))).toMatchObject({ score, pose, prediction:90, rated:true })
    }
    expect(todayMood(day(30,'comfortable'),survey(85)).pose).toBe(3)
  })
  it('忽略跨日记录，尊重跟踪和调查开关', () => {
    const result = survey(80)
    const overview = day(35,'comfortable')
    result.localDate = '2026-12-25'
    result.profile.surveyEnabled = false
    expect(todayMood(overview,result)).toMatchObject({pose:0, canRecord:false})
    overview.fatigue!.trackingEnabled = false
    expect(todayMood(overview,survey(12))).toMatchObject({pose:-1, canRecord:false, enabled:false, score:undefined})
  })
})

it('按开始时间混排个人和团队，并分开显示完成和进行状态', () => {
  const items = agenda({
    personalSchedules: [{id:1, startTime:'2026-12-26T09:00Z',endTime:'2026-12-26T11:00Z'}],
    teamTasks: [{id:2,teamName:'设计',deadlineTime:'2026-12-26T08:00Z',assignStatus:'completed'}],
  } as TodayOverview, Date.parse('2026-12-26T10:00Z'))
  expect(items.map(i=>i.status)).toEqual(['已完成','进行中'])
})
