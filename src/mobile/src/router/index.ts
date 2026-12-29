import { createRouter, createWebHashHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    {
      path: '/login',
      name: 'Login',
      component: () => import('@/views/LoginPage.vue'),
      meta: { guest: true, title: '登录' },
    },
    {
      path: '/register',
      name: 'Register',
      component: () => import('@/views/RegisterPage.vue'),
      meta: { guest: true, title: '注册' },
    },
    {
      path: '/forgot-password',
      name: 'ForgotPassword',
      component: () => import('@/views/ForgotPasswordPage.vue'),
      meta: { guest: true, title: '忘记密码' },
    },
    {
      path: '/',
      component: () => import('@/layouts/MainLayout.vue'),
      meta: { requiresAuth: true },
      children: [
        {
          path: '',
          name: 'Home',
          component: () => import('@/views/HomePage.vue'),
          meta: { requiresAuth: true, title: 'dayline' },
        },
        {
          path: 'schedule',
          name: 'Schedule',
          component: () => import('@/views/SchedulePage.vue'),
          meta: { requiresAuth: true, title: '日程' },
        },
        {
          path: 'tasks',
          name: 'Tasks',
          component: () => import('@/views/TasksPage.vue'),
          meta: { requiresAuth: true, title: '任务' },
        },
        {
          path: 'notifications',
          name: 'Notifications',
          component: () => import('@/views/NotificationsPage.vue'),
          meta: { requiresAuth: true, title: '通知' },
        },
        {
          path: 'community',
          name: 'Community',
          component: () => import('@/views/CommunityPage.vue'),
          meta: { requiresAuth: true, title: '社区' },
        },
        {
          path: 'mine',
          name: 'Mine',
          component: () => import('@/views/MinePage.vue'),
          meta: { requiresAuth: true, title: '我的' },
        },
      ],
    },
    {
      path: '/teams',
      name: 'Teams',
      component: () => import('@/views/TeamsPage.vue'),
      meta: { requiresAuth: true, title: '团队' },
    },
    {
      path: '/teams/:id',
      name: 'TeamDetail',
      component: () => import('@/views/TeamDetailPage.vue'),
      meta: { requiresAuth: true, title: '团队详情' },
    },
    {
      path: '/fatigue',
      name: 'Fatigue',
      component: () => import('@/views/FatiguePage.vue'),
      meta: { requiresAuth: true, title: '疲劳度' },
    },
    {
      path: '/tasks/new',
      name: 'TeamTaskCreate',
      component: () => import('@/views/TeamTaskCreatePage.vue'),
      meta: { requiresAuth: true, title: '新建团队任务' },
    },
    {
      path: '/tasks/:id',
      name: 'TeamTaskDetail',
      component: () => import('@/views/TeamTaskDetailPage.vue'),
      meta: { requiresAuth: true, title: '任务详情' },
    },
    {
      path: '/tasks/:id/reassign/:assigneeId',
      name: 'TeamTaskReassign',
      component: () => import('@/views/TeamTaskReassignPage.vue'),
      meta: { requiresAuth: true, title: '重新分配' },
    },
    {
      path: '/tasks/:id/assignees/:assigneeId/status',
      name: 'TeamTaskAssigneeStatus',
      component: () => import('@/views/TeamTaskAssigneeStatusPage.vue'),
      meta: { requiresAuth: true, title: '修正执行状态' },
    },
    {
      path: '/reminders',
      name: 'Reminders',
      component: () => import('@/views/RemindersPage.vue'),
      meta: { requiresAuth: true, title: '提醒记录' },
    },
    {
      path: '/mine/notification-settings',
      name: 'NotificationSettings',
      component: () => import('@/views/NotificationSettingsPage.vue'),
      meta: { requiresAuth: true, title: '通知偏好' },
    },
    {
      path: '/mine/groups',
      name: 'Groups',
      component: () => import('@/views/GroupsPage.vue'),
      meta: { requiresAuth: true, title: '模块分组' },
    },
    {
      path: '/schedules/new',
      name: 'ScheduleCreate',
      component: () => import('@/views/ScheduleEditPage.vue'),
      meta: { requiresAuth: true, title: '新建日程' },
    },
    {
      path: '/schedules/:id',
      name: 'ScheduleDetail',
      component: () => import('@/views/ScheduleDetailPage.vue'),
      meta: { requiresAuth: true, title: '日程详情' },
    },
    {
      path: '/schedules/:id/edit',
      name: 'ScheduleEdit',
      component: () => import('@/views/ScheduleEditPage.vue'),
      meta: { requiresAuth: true, title: '编辑日程' },
    },
    {
      path: '/tickets',
      name: 'Tickets',
      component: () => import('@/views/TicketsPage.vue'),
      meta: { requiresAuth: true, title: '问题反馈' },
    },
    {
      path: '/tickets/new',
      name: 'TicketCreate',
      component: () => import('@/views/TicketCreatePage.vue'),
      meta: { requiresAuth: true, title: '新建工单' },
    },
    {
      // 深链：dayline://tickets/{id} 映射到此路由
      path: '/tickets/:id',
      name: 'TicketDetail',
      component: () => import('@/views/TicketDetailPage.vue'),
      meta: { requiresAuth: true, title: '工单详情' },
    },
    {
      path: '/mine/calendar-subscription',
      name: 'CalendarSubscription',
      component: () => import('@/views/CalendarSubscriptionPage.vue'),
      meta: { requiresAuth: true, title: '日历订阅' },
    },
    {
      path: '/change-password',
      name: 'ChangePassword',
      component: () => import('@/views/ChangePasswordPage.vue'),
      meta: { requiresAuth: true, title: '修改密码' },
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

// 深链接待处理：未登录时先登录再回跳目标页（计划 §7.3）。
router.beforeEach(async to => {
  const auth = useAuthStore()
  if (!auth.ready) await auth.restore()

  if (to.meta.requiresAuth && !auth.accessToken) {
    return { name: 'Login', query: to.fullPath === '/' ? {} : { redirect: to.fullPath } }
  }
  if (to.meta.guest && auth.accessToken) return { name: 'Home' }
  return true
})

router.afterEach(to => {
  document.title = (to.meta.title as string) || 'dayline'
})

export default router
