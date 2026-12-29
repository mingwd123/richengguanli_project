import { primaryTime } from '@web/utils/helpers'
import type { TodayOverview, FatigueSurveyToday } from '@web/types'

const levels = ['comfortable', 'full', 'tired', 'high', 'overloaded']
export function surveyPose(score: number) {
  return [13,38,63,88,101].findIndex(n => score < n)
}

export function todayMood(day?: TodayOverview | null, response?: FatigueSurveyToday | null) {
  const f = day?.fatigue
  const profile = response?.profile
  const enabled = f?.featureEnabled !== false && f?.trackingEnabled !== false &&
    profile?.fatigueTrackingEnabled !== false && profile?.featureEnabled !== false
  const canRecord = enabled && !!profile && !!profile.surveyEnabled && profile.surveysFeatureEnabled !== false
  const current = response && !response.isBackfill && response.localDate === day?.date
  const dynamic = enabled && f?.dynamic && f.localDate===day?.date ? f.dynamic : undefined
  const value = dynamic ? dynamic.rating ?? undefined : current && enabled ? response.survey?.score : undefined
  const rated = typeof value === 'number' && Number.isFinite(value)
  const prediction = enabled && Number.isFinite(f?.predictedScore) ? f?.predictedScore : undefined
  const level = prediction == null ? -1 : levels.indexOf(f!.level)
  const pose = dynamic ? surveyPose(dynamic.score) : rated ? surveyPose(value) : level
  const advice = ['留一点时间，做喜欢的事', '按自己的节奏慢慢来', '下一项之前，歇一会儿吧', '看看哪些安排可以稍后再做', '先休息一下，再看看日程']
  return { enabled, canRecord, rated, rating:value, dynamic, prediction, pose, score: dynamic?.score ?? (rated ? value : prediction),
    label: ['轻松','充实','有点累','很累','该休息了'][pose] ?? '你好呀',
    tip: dynamic && dynamic.lastAt==null ? "从第一项活动开始记录" : (dynamic || rated) && level >= 3 && pose < 2 ? '今天安排较多，记得留白' : advice[pose] ?? '今天也按自己的节奏来' }
}

export function agenda(day: TodayOverview, now: number) {
  const items = [
    ...day.personalSchedules.map(item => ({item, team:false, source:item.groupName || '个人日程', to:'/schedules/'+item.id})),
    ...day.teamTasks.map(item => ({item, team:true, source:'团队 · '+item.teamName, to:'/tasks/'+item.id})),
  ]
  return items.map(({item, team, source, to}) => {
    const start = Date.parse(item.startTime || primaryTime(item))
    const end = Date.parse(primaryTime(item))
    const done = item.status === 'completed' || ('assignStatus' in item && item.assignStatus === 'completed')
    const active = !done && start <= now && end > now
    const late = !done && end < now
    const status = done ? '已完成' : active ? '进行中' : late ? '已逾期' : '待办'
    return { title:item.title, team, source, to, start, done, late, active, status }
  }).sort((a,b) => a.start - b.start)
}
