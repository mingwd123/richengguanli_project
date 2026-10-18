<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import type { PageResult, Team } from '@web/types'

const auth = useAuthStore()
const toast = useToast()
const loading = ref(true)
const error = ref('')
const teams = ref<Team[]>([])
const newName = ref('')
const inviteCode = ref('')
const submitting = ref(false)

const roleLabels: Record<string, string> = { owner: '所有者', admin: '管理员', member: '成员' }

async function load() {
  loading.value = true
  error.value = ''
  try {
    const res = await auth.authedRequest<PageResult<Team>>('/teams?page=1&size=50&sort=created_desc')
    teams.value = res.list
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

async function createTeam() {
  const name = newName.value.trim()
  if (!name || submitting.value) return
  submitting.value = true
  try {
    await auth.authedRequest('/teams', { method: 'POST', body: JSON.stringify({ name }) })
    newName.value = ''
    toast.success('团队已创建')
    await load()
  } catch (e: any) {
    toast.error(e?.message || '创建失败')
  } finally {
    submitting.value = false
  }
}

async function joinTeam() {
  const code = inviteCode.value.trim()
  if (!code || submitting.value) return
  submitting.value = true
  try {
    await auth.authedRequest('/teams/join', { method: 'POST', body: JSON.stringify({ inviteCode: code }) })
    inviteCode.value = ''
    toast.success('已加入团队')
    await load()
  } catch (e: any) {
    toast.error(e?.message || '加入失败')
  } finally {
    submitting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>团队</h1>
    </header>

    <section class="card">
      <h2>创建团队</h2>
      <div class="inline-form">
        <input v-model="newName" type="text" maxlength="30" placeholder="团队名称" aria-label="团队名称" />
        <button class="primary-button" type="button" :disabled="!newName.trim() || submitting" @click="createTeam">创建</button>
      </div>
    </section>

    <section class="card">
      <h2>通过邀请码加入</h2>
      <div class="inline-form">
        <input v-model="inviteCode" type="text" maxlength="20" placeholder="邀请码" aria-label="邀请码" />
        <button class="primary-button" type="button" :disabled="!inviteCode.trim() || submitting" @click="joinTeam">加入</button>
      </div>
    </section>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />
    <StateBlock v-else-if="!teams.length" kind="empty" title="还没有加入任何团队" />

    <ul v-else class="card menu-card list-card">
      <li v-for="team in teams" :key="team.id">
        <router-link class="menu-row" :to="`/teams/${team.id}`">
          <span class="item-main">
            <span class="item-title">{{ team.name }}</span>
            <span class="item-meta">{{ roleLabels[team.myRole] || team.myRole }} · {{ team.memberCount }} 名成员 · {{ team.activeTaskCount }} 个进行中任务</span>
          </span>
          <span class="menu-arrow" aria-hidden="true">›</span>
        </router-link>
      </li>
    </ul>
  </div>
</template>
