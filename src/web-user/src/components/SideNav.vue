<script setup lang="ts">
import { computed, ref, onMounted, onUnmounted, watch } from 'vue'
import { useCommunityStore } from '../stores/community'
import { useRouter, useRoute } from 'vue-router'
import { useAppStore } from '../stores/app'
import { useTicketsStore } from '../stores/tickets'
import { useTeamsStore } from '../stores/teams'
import {
  CalendarDays,
  MessagesSquare,
  LifeBuoy,
  CalendarRange,
  AlarmClock,
  CheckSquare2,
  House,
  LogOut,
  MoreHorizontal,
  Bell,
  ChevronDown,
  Settings2,
  TrendingUp,
  UsersRound,
} from 'lucide-vue-next'

const router = useRouter()
const route = useRoute()
const store = useAppStore()
const ticketsStore = useTicketsStore()
const teamsStore = useTeamsStore()
const mobileMoreOpen = ref(false)
const community = useCommunityStore()
const refreshCommunity = () => { void community.refresh() }
watch(() => store.loggedIn, refreshCommunity, { immediate: true })
onMounted(() => window.addEventListener('focus', refreshCommunity))
onUnmounted(() => window.removeEventListener('focus', refreshCommunity))

const profile = { id: 'profile', label: '我的', icon: Settings2, route: '/profile', mobilePrimary: false }
const nav = [
  { id: 'home', label: '首页', icon: House, route: '/', mobilePrimary: true },
  { id: 'calendar', label: '日历', icon: CalendarDays, route: '/calendar', mobilePrimary: true },
  { id: 'schedules', label: '个人日程', icon: CalendarRange, route: '/schedules', mobilePrimary: true },
  { id: 'teams', label: '团队', icon: UsersRound, route: '/teams', mobilePrimary: false },
  { id: 'tasks', label: '团队任务', icon: CheckSquare2, route: '/tasks', mobilePrimary: true },
  { id: 'community', label: '社区', icon: MessagesSquare, route: '/community', mobilePrimary: false },
  { id: 'notifications', label: '通知', icon: Bell, route: '/notifications', mobilePrimary: false },
  { id: 'tickets', label: '工单', icon: LifeBuoy, route: '/tickets', mobilePrimary: false },
  { id: 'report', label: '回顾', icon: TrendingUp, route: '/fatigue/report', mobilePrimary: false },
  { id: 'reminders', label: '提醒记录', icon: AlarmClock, route: '/reminders', mobilePrimary: false },
  profile,
]

const labels = {
  user: '用户',
  logout: '退出登录',
}

// 功能关闭时隐藏入口；配置加载失败同样隐藏（§7.2/§7.3）。
// 功能关闭时隐藏入口；配置加载失败同样隐藏。
// 团队模块的「团队」与「团队任务」两项同属一个开关（工单同理）。
const visibleNav = computed(() => nav.filter(item => {
  if (item.id === 'community') return community.enabled
  if (item.id === 'tickets') return ticketsStore.enabled
  if (item.id === 'teams' || item.id === 'tasks') return teamsStore.enabled
  return true
}))

function isActive(item: typeof nav[number]) {
  if (item.route === '/') return route.path === '/'
  return route.path.startsWith(item.route)
}

const primaryIds = new Set(['home', 'schedules', 'tasks', 'community', 'report'])
const primaryNav = computed(() => visibleNav.value.filter(item => primaryIds.has(item.id)))
const moreNav = computed(() => visibleNav.value.filter(item => item !== profile && !primaryIds.has(item.id)))
const activeMore = computed(() => moreNav.value.find(isActive))
const moreOpen = ref(false)
watch(activeMore, item => {
  if (item) moreOpen.value = true
}, { immediate: true })

function navigate(item: typeof nav[number]) {
  mobileMoreOpen.value = false
  router.push(item.route)
}

function handleLogout() {
  store.logout()
  router.push('/login')
}
</script>

<template>
  <aside class="side-nav">
    <div class="logo-area">
      <span class="logo-icon">D</span>
      <div class="brand-lockup">
        <strong>Dayliane</strong>
        <small>Make time visible</small>
      </div>
    </div>
    <p class="nav-caption">工作台</p>
    <nav class="nav-items desktop-nav" aria-label="工作台">
      <button
        v-for="item in primaryNav"
        :key="item.id"
        :class="{ active: isActive(item) }"
        :aria-current="isActive(item) ? 'page' : undefined"
        @click="navigate(item)"
      >
        <span class="nav-icon"><component :is="item.icon" :size="18" /></span>
        <span class="nav-label">{{ item.label }}</span>
      </button>
      <div class="nav-more">
        <button
          :class="{ active: activeMore && !moreOpen }"
          :aria-expanded="moreOpen"
          aria-controls="more-links"
          @click="moreOpen = !moreOpen"
        >
          <span class="nav-icon"><MoreHorizontal :size="19" /></span>
          <span class="nav-label">更多</span>
          <ChevronDown class="more-chevron" :size="16" />
        </button>
        <div v-show="moreOpen" id="more-links">
          <button
            v-for="item in moreNav"
            :key="item.id"
            :class="{ active: isActive(item) }"
            :aria-current="isActive(item) ? 'page' : undefined"
            @click="navigate(item)"
          >
            <span class="nav-icon"><component :is="item.icon" :size="16" /></span>
            <span class="nav-label">{{ item.label }}</span>
            <span v-if="item.id === 'notifications' && store.today.unreadNotificationCount" class="nav-badge">
              {{ Math.min(store.today.unreadNotificationCount, 99) }}
            </span>
          </button>
        </div>
      </div>
    </nav>
    <nav class="nav-items profile-nav" aria-label="个人中心">
      <button :class="{ active: isActive(profile) }" :aria-current="isActive(profile) ? 'page' : undefined" @click="navigate(profile)">
        <span class="nav-icon"><Settings2 :size="18" /></span>
        <span class="nav-label">{{ profile.label }}</span>
      </button>
    </nav>
    <nav class="nav-items mobile-nav">
      <button
        v-for="item in visibleNav.filter(entry => entry.mobilePrimary)"
        :key="item.id"
        :class="{ active: isActive(item) }"
        :title="item.label"
        @click="navigate(item)"
      >
        <span class="nav-icon"><component :is="item.icon" :size="18" :stroke-width="1.8" /></span>
        <span class="nav-label">{{ item.label }}</span>
      </button>
      <button
        :class="['mobile-more-button', { active: visibleNav.filter(item => !item.mobilePrimary).some(isActive) }]"
        title="更多"
        aria-label="更多导航"
        :aria-expanded="mobileMoreOpen"
        @click="mobileMoreOpen = !mobileMoreOpen"
      >
        <span class="nav-icon"><MoreHorizontal :size="19" :stroke-width="1.8" /></span>
        <span class="nav-label">更多</span>
      </button>
    </nav>
    <div class="user-info">
      <button class="user-summary" title="个人中心" @click="router.push('/profile')">
        <span class="user-avatar"><img v-if="store.profile?.avatarUrl" :src="store.profile.avatarUrl" alt="" /><template v-else>{{ store.profile?.nickname?.slice(0, 1) || 'U' }}</template></span>
        <span class="user-copy">
          <strong>{{ store.profile?.nickname || labels.user }}</strong>
          <small>{{ store.profile?.phone || store.profile?.email || '未绑定联系方式' }}</small>
        </span>
      </button>
      <button class="icon-button logout-button" :title="labels.logout" :aria-label="labels.logout" @click="handleLogout">
        <LogOut :size="17" />
      </button>
    </div>
    <div v-if="mobileMoreOpen" class="mobile-more-backdrop" @click="mobileMoreOpen = false"></div>
    <section v-if="mobileMoreOpen" class="mobile-more-menu" aria-label="更多导航">
      <button v-for="item in visibleNav.filter(entry => !entry.mobilePrimary)" :key="item.id" :class="{ active: isActive(item) }" @click="navigate(item)">
        <component :is="item.icon" :size="18" />
        <span>{{ item.label }}</span>
        <span v-if="item.id === 'notifications' && store.today.unreadNotificationCount" class="nav-badge">{{ Math.min(store.today.unreadNotificationCount, 99) }}</span>
      </button>
    </section>
  </aside>
</template>
