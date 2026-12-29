<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import type { Team, TeamMember } from '@web/types'

const route = useRoute()
const auth = useAuthStore()
const toast = useToast()
const loading = ref(true)
const error = ref('')
const team = ref<Team | null>(null)
const members = ref<TeamMember[]>([])

const roleLabels: Record<string, string> = { owner: '所有者', admin: '管理员', member: '成员' }

async function load() {
  loading.value = true
  error.value = ''
  const id = route.params.id
  try {
    const [detail, memberRes] = await Promise.all([
      auth.authedRequest<Team>(`/teams/${id}`),
      auth.authedRequest<{ list: TeamMember[]; total: number }>(`/teams/${id}/members`),
    ])
    team.value = detail
    members.value = memberRes.list
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

async function copyInviteCode() {
  if (!team.value?.inviteCode) return
  try {
    await navigator.clipboard.writeText(team.value.inviteCode)
    toast.success('邀请码已复制')
  } catch {
    toast.error('复制失败，请手动复制')
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>{{ team?.name || '团队详情' }}</h1>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />

    <template v-else-if="team">
      <section class="card">
        <div class="card-title-row">
          <h2>邀请码</h2>
          <span class="chip">{{ roleLabels[team.myRole] || team.myRole }}</span>
        </div>
        <div class="inline-form">
          <input class="subscribe-input" type="text" :value="team.inviteCode" readonly aria-label="邀请码" />
          <button class="ghost-button" type="button" @click="copyInviteCode">复制</button>
        </div>
        <p class="card-detail">{{ team.memberCount }} 名成员 · {{ team.activeTaskCount }} 个进行中任务</p>
        <RouterLink v-if="team.myRole==='owner'||team.myRole==='admin'" :to="'/community?recruit=manage&team='+team.id">社区招募与审批 ›</RouterLink>
      </section>

      <section class="card">
        <h2>成员</h2>
        <ul class="item-list">
          <li v-for="m in members" :key="m.id" class="item-row">
            <span class="item-main">
              <span class="item-title">{{ m.nickname }}</span>
              <span class="item-meta">{{ m.email || m.phone || '未绑定联系方式' }}</span>
            </span>
            <span class="status-pill">{{ roleLabels[m.role] || m.role }}</span>
          </li>
        </ul>
      </section>
    </template>
  </div>
</template>
