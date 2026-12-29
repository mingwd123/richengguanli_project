import { expect,it } from 'vitest'
import type { Notification } from '@web/types'
import { noticeTarget } from '../src/utils/notices'

it('社区、任务和日程通知打开对应移动端页面', () => {
  const target = (type:string, relatedType:string, relatedId?:number) =>
    noticeTarget({type,relatedType,relatedId} as Notification)
  expect(target('community','community_dm',23)).toBe('/community?dm=23')
  expect(target('community','recruit_request',5)).toBe('/community?recruit=manage')
  expect(target('community','recruit_result',5)).toBe('/community?recruit=mine')
  expect(target('community','community_follow',18)).toBe('/community?profile=18')
  expect(target('community','community_reply',4)).toBe('/community?post=4')
  expect(target('community','community_like',4)).toBe('/community?post=4')
  expect(target('community','post',4)).toBe('/community?post=4')
  expect(target('team_task_status','team_task',5)).toBe('/tasks/5')
  expect(target('schedule_reminder','schedule',3)).toBe('/schedules/3')
  expect(target('schedule_reminder','schedule')).toBe('/schedule')
  expect(target('fatigue_survey','')).toBe('/fatigue')
  expect(target('unknown','')).toBe('')
})
