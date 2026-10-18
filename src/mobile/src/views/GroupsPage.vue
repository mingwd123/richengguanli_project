<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import type { PageResult, TaskGroup } from '@web/types'

const auth = useAuthStore()
const toast = useToast()
const loading = ref(true)
const error = ref('')
const groups = ref<TaskGroup[]>([])
const acting = ref(false)
const newName = ref('')
// 行内改名：editingId 非空时该行显示输入框
const editingId = ref<number | null>(null)
const editingName = ref('')

async function load() {
  loading.value = true
  error.value = ''
  try {
    const res = await auth.authedRequest<PageResult<TaskGroup>>('/task-groups?scope=personal&size=100')
    groups.value = res.list
  } catch (e: any) {
    error.value = e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

async function addGroup() {
  const name = newName.value.trim()
  if (!name || acting.value) return
  acting.value = true
  try {
    await auth.authedRequest('/task-groups', {
      method: 'POST',
      body: JSON.stringify({ scope: 'personal', name }),
    })
    newName.value = ''
    toast.success('分组已创建')
    await load()
  } catch (e: any) {
    toast.error(e?.message || '创建失败')
  } finally {
    acting.value = false
  }
}

function startRename(group: TaskGroup) {
  editingId.value = group.id
  editingName.value = group.name
}

async function confirmRename() {
  const name = editingName.value.trim()
  if (!editingId.value || !name || acting.value) return
  acting.value = true
  try {
    await auth.authedRequest(`/task-groups/${editingId.value}`, {
      method: 'PUT',
      body: JSON.stringify({ name }),
    })
    editingId.value = null
    toast.success('分组已更新')
    await load()
  } catch (e: any) {
    toast.error(e?.message || '更新失败')
  } finally {
    acting.value = false
  }
}

async function removeGroup(group: TaskGroup) {
  if (acting.value) return
  if (!window.confirm(`确认删除分组「${group.name}」？该分组下的日程需要重新归类。`)) return
  acting.value = true
  try {
    await auth.authedRequest(`/task-groups/${group.id}`, { method: 'DELETE' })
    toast.success('分组已删除')
    await load()
  } catch (e: any) {
    toast.error(e?.message || '删除失败')
  } finally {
    acting.value = false
  }
}

// 移动端用上移/下移替代桌面拖拽排序，最终整体提交 sort 接口
async function move(index: number, direction: -1 | 1) {
  const target = index + direction
  if (target < 0 || target >= groups.value.length || acting.value) return
  const list = [...groups.value]
  const [item] = list.splice(index, 1)
  list.splice(target, 0, item)
  groups.value = list
  acting.value = true
  try {
    await auth.authedRequest('/task-groups/sort', {
      method: 'PUT',
      body: JSON.stringify({ groupIds: list.map(g => g.id) }),
    })
  } catch (e: any) {
    toast.error(e?.message || '排序失败')
    await load()
  } finally {
    acting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>模块分组</h1>
    </header>

    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />

    <template v-else>
      <section class="card">
        <div class="group-add-row">
          <input v-model="newName" type="text" maxlength="30" placeholder="新分组名称" @keyup.enter="addGroup" />
          <button class="primary-button small" type="button" :disabled="acting || !newName.trim()" @click="addGroup">添加</button>
        </div>
      </section>

      <StateBlock v-if="!groups.length" kind="empty" title="暂无分组" />
      <ul v-else class="card item-list">
        <li v-for="(group, index) in groups" :key="group.id" class="item-row">
          <template v-if="editingId === group.id">
            <input v-model="editingName" class="group-edit-input" type="text" maxlength="30" @keyup.enter="confirmRename" />
            <span class="row-actions">
              <button class="primary-button small" type="button" :disabled="acting || !editingName.trim()" @click="confirmRename">确定</button>
              <button class="ghost-button small" type="button" @click="editingId = null">取消</button>
            </span>
          </template>
          <template v-else>
            <span class="item-main">
              <span class="item-title">{{ group.name }}</span>
              <span v-if="group.isDefault" class="item-meta">默认分组</span>
            </span>
            <span class="row-actions">
              <button class="ghost-button small" type="button" :disabled="acting || index === 0" aria-label="上移" @click="move(index, -1)">↑</button>
              <button class="ghost-button small" type="button" :disabled="acting || index === groups.length - 1" aria-label="下移" @click="move(index, 1)">↓</button>
              <button class="ghost-button small" type="button" :disabled="acting" @click="startRename(group)">改名</button>
              <button v-if="!group.isDefault" class="ghost-button small danger-text" type="button" :disabled="acting" @click="removeGroup(group)">删除</button>
            </span>
          </template>
        </li>
      </ul>
    </template>
  </div>
</template>
