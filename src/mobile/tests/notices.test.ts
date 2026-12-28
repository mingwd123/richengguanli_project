import { expect,it } from 'vitest'
import type { Notification } from '@web/types'
import { noticeTarget } from '../src/utils/notices'

it('社区、任务和日程通知打开对应移动端页面', () => {
  const target = (type:string, relatedType:string, relatedId?:number) =>
    noticeTarget({type,relatedType,relatedId} as Notification)
  expect(target('community','post',4)).toBe('/community?post=4')
  expect(target('team_task_status','team_task',5)).toBe('/tasks/5')
  expect(target('schedule_reminder','schedule',3)).toBe('/schedules/3/edit')
  expect(target('schedule_reminder','schedule')).toBe('/schedule')
  expect(target('fatigue_survey','')).toBe('/fatigue')
  expect(target('unknown','')).toBe('')
})
