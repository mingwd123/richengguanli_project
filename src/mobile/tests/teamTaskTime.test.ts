import { describe, expect, it } from 'vitest'
import { teamTaskTimes, validateTeamTaskTime } from '@/utils/teamTaskTime'

describe('团队任务时间表单', () => {
  it('待办任务只提交截止时间', () => {
    const form = { timeType: 'deadline_task' as const, startTime: '', deadlineTime: '2026-12-25T10:00' }
    expect(validateTeamTaskTime(form)).toBe('')
    expect(teamTaskTimes(form)).toEqual({ startTime: '', deadlineTime: form.deadlineTime, timeType: 'deadline_task' })
  })

  it('安排事项只提交发生时间', () => {
    const form = { timeType: 'point_event' as const, startTime: '2026-12-25T10:00', deadlineTime: '' }
    expect(validateTeamTaskTime(form)).toBe('')
    expect(teamTaskTimes(form)).toEqual({ startTime: form.startTime, deadlineTime: '', timeType: 'point_event' })
    expect(validateTeamTaskTime({ ...form, startTime: '' })).toContain('发生或开始时间')
  })

  it('时间段要求结束时间晚于开始时间', () => {
    const form = { timeType: 'duration_task' as const, startTime: '2026-12-25T10:00', deadlineTime: '2026-12-25T10:00' }
    expect(validateTeamTaskTime(form)).toContain('晚于')
    expect(validateTeamTaskTime({ ...form, deadlineTime: '2026-12-25T11:00' })).toBe('')
  })

  it('保留未分类旧任务的时间字段', () => {
    const form = { timeType: '' as const, startTime: '2026-12-25T10:00', deadlineTime: '2026-12-25T10:00' }
    expect(validateTeamTaskTime(form)).toBe('')
    expect(teamTaskTimes(form)).toEqual({ startTime: form.startTime, deadlineTime: form.deadlineTime })
  })
})
