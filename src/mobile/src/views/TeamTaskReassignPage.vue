<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import type { TeamMember, TeamTask } from '@web/types'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToast()

const loading = ref(true)
const saving = ref(false)
const task = ref<TeamTask | null>(null)
const members = ref<TeamMember[]>([])
const selectedUserId = ref<number | null>(null)

const assigneeId = computed(() => String(route.params.assigneeId))
const originalAssignee = computed(() =>
  task.value?.assignees.find(item => String(item.assigneeId) === assigneeId.value)
    || task.value?.reassignmentCandidates?.find(item => String(item.assigneeId) === assigneeId.value),
)
const currentAssigneeUserIds = computed(() =>
  new Set(task.value?.assignees.filter(item => item.isCurrent).map(item => item.userId) || []),
)
const selectableMembers = computed(() =>
  members.value.filter(member => member.status === 'active' && !currentAssigneeUserIds.value.has(member.userId)),
)
const fillingVacancy = computed(() =>
  Boolean(task.value?.reassignmentCandidates?.some(item => String(item.assigneeId) === assigneeId.value)),
)

async function load() {
  loading.value = true
  try {
    task.value = await auth.authedRequest<TeamTask>(`/team-tasks/${route.params.id}`)
    const res = await auth.authedRequest<{ list: TeamMember[] }>(`/teams/${task.value.teamId}/members`)
    members.value = res.list
  } catch (e: any) {
    toast.error(e?.message || '加载团队成员失败')
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!originalAssignee.value || !selectedUserId.value || saving.value) return
  saving.value = true
  try {
    await auth.authedRequest(`/team-tasks/${route.params.id}/reassign`, {
      method: 'POST',
      body: JSON.stringify({
        originalAssigneeUserId: originalAssignee.value.userId,
        newAssigneeUserId: selectedUserId.value,
      }),
    })
    toast.success(fillingVacancy.value ? '任务补位完成' : '任务已重新分配')
    router.back()
  } catch (e: any) {
    toast.error(e?.message || '重新分配失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>{{ fillingVacancy ? '为任务补位' : '重新分配任务' }}</h1>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="!task || !originalAssignee" kind="empty" title="未找到需重新分配的执行人" />

    <section v-else class="card">
      <p class="card-detail">
        原执行人 <strong>{{ originalAssignee.nickname }}</strong>{{ fillingVacancy ? ' 已离开团队' : ' 已拒绝任务' }}，请从团队成员中选择新的执行人。
      </p>

      <ul class="item-list member-options">
        <li v-for="member in selectableMembers" :key="member.userId">
          <label class="member-option" :class="{ selected: selectedUserId === member.userId }">
            <input v-model="selectedUserId" type="radio" name="new-assignee" :value="member.userId" />
            <span class="member-avatar" aria-hidden="true">{{ member.nickname.slice(0, 1) }}</span>
            <span class="item-main">
              <span class="item-title">{{ member.nickname }}</span>
              <span class="item-meta">
                {{ member.role === 'owner' ? '团队所有者' : member.role === 'admin' ? '管理员' : '成员' }}
                · {{ member.email || member.phone || '未提供联系方式' }}
              </span>
            </span>
          </label>
        </li>
      </ul>
      <StateBlock v-if="!selectableMembers.length" kind="empty" title="团队内没有可选择的其他活跃成员" />

      <button
        class="primary-button"
        type="button"
        :disabled="saving || !selectedUserId"
        @click="submit"
      >{{ saving ? '提交中…' : fillingVacancy ? '确认补位' : '确认重新分配' }}</button>
    </section>
  </div>
</template>
