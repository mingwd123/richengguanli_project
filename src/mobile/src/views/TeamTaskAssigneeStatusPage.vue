<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import type { TeamTask } from '@web/types'
import { canCorrectTeamTaskAssignee } from '@web/utils/helpers'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const toast = useToast()

const loading = ref(true)
const saving = ref(false)
const task = ref<TeamTask | null>(null)
const selectedStatus = ref('')

const assignee = computed(() =>
  task.value?.assignees.find(item => String(item.assigneeId) === String(route.params.assigneeId)),
)
const canCorrect = computed(() => Boolean(task.value?.canManage && canCorrectTeamTaskAssignee(task.value)))

// 后端状态纠正接口仅接受 pending/accepted/rejected，completed 被明确禁止，不提供该选项
const statusOptions = [
  { value: 'pending', label: '待接受', description: '任务已分配，等待执行人确认。' },
  { value: 'accepted', label: '已接受', description: '执行人已确认接收任务。' },
  { value: 'rejected', label: '已拒绝', description: '执行人已拒绝该任务，可重新分配。' },
]
const assignLabels: Record<string, string> = {
  pending: '待接受', accepted: '已接受', rejected: '已拒绝', completed: '已完成',
}

async function load() {
  loading.value = true
  try {
    task.value = await auth.authedRequest<TeamTask>(`/team-tasks/${route.params.id}`)
    selectedStatus.value = statusOptions.some(o => o.value === assignee.value?.assignStatus)
      ? assignee.value!.assignStatus
      : ''
  } catch (e: any) {
    toast.error(e?.message || '加载任务详情失败')
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!canCorrect.value || !assignee.value || !selectedStatus.value || saving.value) return
  saving.value = true
  try {
    await auth.authedRequest(`/team-tasks/${route.params.id}/assignees/${assignee.value.assigneeId}/status`, {
      method: 'PUT',
      body: JSON.stringify({ status: selectedStatus.value }),
    })
    toast.success('执行状态已修正')
    router.back()
  } catch (e: any) {
    toast.error(e?.message || '修正失败')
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
      <h1>修正执行状态</h1>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="!task || !assignee" kind="empty" title="未找到对应执行人" />
    <StateBlock v-else-if="!canCorrect" kind="empty" title="当前任务不可修正执行状态" />

    <section v-else class="card">
      <p class="card-detail">
        为 <strong>{{ assignee.nickname }}</strong> 选择正确的任务执行状态。
        当前状态：{{ assignLabels[assignee.assignStatus] || assignee.assignStatus }}
      </p>

      <div class="member-options">
        <label
          v-for="option in statusOptions"
          :key="option.value"
          class="member-option"
          :class="{ selected: selectedStatus === option.value }"
        >
          <input v-model="selectedStatus" type="radio" name="assign-status" :value="option.value" />
          <span class="item-main">
            <span class="item-title">{{ option.label }}</span>
            <span class="item-meta">{{ option.description }}</span>
          </span>
        </label>
      </div>

      <button
        class="primary-button"
        type="button"
        :disabled="saving || !selectedStatus || selectedStatus === assignee.assignStatus"
        @click="submit"
      >{{ saving ? '保存中…' : '确认修正' }}</button>
    </section>
  </div>
</template>
