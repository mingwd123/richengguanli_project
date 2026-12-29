import type { Notification } from '@web/types'

export function noticeTarget(n: Notification) {
  const id = n.relatedId
  if (n.type === 'community' && n.relatedType === 'community_dm') return id ? '/community?dm=' + id : '/community?dm=all'
  if (n.type === 'community' && n.relatedType === 'recruit_request') return '/community?recruit=manage'
  if (n.type === 'community' && n.relatedType === 'recruit_result') return '/community?recruit=mine'
  if (n.type === 'community' && n.relatedType === 'community_follow') return id ? '/community?profile=' + id : '/community'
  if (n.type === 'community') return id ? '/community?post=' + id : '/community'
  if (n.type.startsWith('fatigue_')) return n.type === 'fatigue_survey' ? '/fatigue' : '/fatigue?tab=report'
  if (n.relatedType === 'schedule' && id) return '/schedules/' + id
  if (n.relatedType === 'team_task' && id) return '/tasks/' + id
  if (n.relatedType === 'team' && id) return '/teams/' + id
  if (n.type === 'schedule_reminder') return '/schedule'
  if (n.type === 'team_member_joined') return '/teams'
  return ''
}

export function noticeKind(n: Notification) {
  if (n.type === 'community') return '社区'
  if (n.type.startsWith('fatigue_')) return '疲劳'
  if (n.type === 'schedule_reminder') return '日程'
  if (n.type.includes('task') || n.type.startsWith('team_')) return '团队'
  return '系统'
}
