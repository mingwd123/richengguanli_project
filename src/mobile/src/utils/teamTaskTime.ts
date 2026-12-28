import type { TimeType } from '@web/types'

export interface TeamTaskTimeForm {
  timeType: TimeType | ''
  startTime: string
  deadlineTime: string
}

export function teamTaskTimes(form: TeamTaskTimeForm) {
  return {
    startTime: form.timeType === 'deadline_task' ? '' : form.startTime,
    deadlineTime: form.timeType === 'point_event' ? '' : form.deadlineTime,
    ...(form.timeType ? { timeType: form.timeType } : {}),
  }
}

export function validateTeamTaskTime(form: TeamTaskTimeForm): string {
  const { startTime, deadlineTime } = teamTaskTimes(form)
  if (form.timeType && form.timeType !== 'deadline_task' && !startTime) return '请选择发生或开始时间'
  if (form.timeType && form.timeType !== 'point_event' && !deadlineTime) return '请选择截止或结束时间'
  if ([startTime, deadlineTime].some(value => value && !Number.isFinite(Date.parse(value)))) return '请输入有效的时间'
  if (startTime && deadlineTime) {
    const difference = Date.parse(deadlineTime) - Date.parse(startTime)
    if (difference < 0 || (form.timeType === 'duration_task' && difference === 0)) {
      return form.timeType === 'duration_task' ? '结束时间必须晚于开始时间' : '截止时间不能早于开始时间'
    }
  }
  return ''
}
