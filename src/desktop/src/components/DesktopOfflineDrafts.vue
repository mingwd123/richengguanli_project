<script setup lang="ts">
import { CloudOff, RefreshCw, Trash2, X } from 'lucide-vue-next'
import { drafts, offlineMode, removeDraft, replayDrafts, retryDraft, syncing } from '../services/offline'

const emit = defineEmits<{ close: [] }>()

function formatTime(iso: string) {
  const date = new Date(iso)
  return Number.isNaN(date.getTime()) ? '' : date.toLocaleString('zh-CN', { hour12: false })
}
</script>

<template>
  <div class="desktop-drafts-overlay" @click.self="emit('close')">
    <section class="desktop-drafts-panel" role="dialog" aria-label="离线草稿队列">
      <header class="desktop-drafts-header">
        <div>
          <h2>离线草稿队列</h2>
          <p>{{ offlineMode ? '当前离线，草稿将在联网后自动同步' : '草稿会自动同步，冲突项需手动处理' }}</p>
        </div>
        <button class="icon-button" title="关闭" @click="emit('close')"><X :size="18" /></button>
      </header>

      <p v-if="!drafts.length" class="desktop-drafts-empty">没有待同步的草稿</p>
      <ul v-else class="desktop-drafts-list">
        <li v-for="draft in drafts" :key="draft.id" :class="{ 'is-conflict': draft.conflict }">
          <div class="desktop-drafts-item-main">
            <strong>{{ draft.label }}<template v-if="draft.detail">：{{ draft.detail }}</template></strong>
            <small>
              {{ formatTime(draft.createdAt) }}
              <template v-if="draft.lastError"> · {{ draft.conflict ? '冲突：' : '' }}{{ draft.lastError }}</template>
            </small>
          </div>
          <div class="desktop-drafts-item-actions">
            <button class="icon-button" title="重试同步" :disabled="syncing" @click="retryDraft(draft.id)"><RefreshCw :size="16" /></button>
            <button class="icon-button" title="删除草稿" :disabled="syncing" @click="removeDraft(draft.id)"><Trash2 :size="16" /></button>
          </div>
        </li>
      </ul>

      <footer v-if="drafts.length" class="desktop-drafts-footer">
        <button class="desktop-drafts-sync-all" :disabled="syncing || offlineMode" @click="replayDrafts()">
          <CloudOff :size="16" />
          {{ syncing ? '同步中…' : '全部重试' }}
        </button>
      </footer>
    </section>
  </div>
</template>

<style scoped>
.desktop-drafts-overlay {
  position: fixed;
  inset: 0;
  z-index: 70;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(15, 23, 42, 0.45);
}

.desktop-drafts-panel {
  width: 460px;
  max-width: calc(100vw - 48px);
  max-height: 72vh;
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 18px 20px;
  border-radius: 14px;
  background: var(--surface, #fff);
  border: 1px solid var(--border, rgba(15, 23, 42, 0.08));
  box-shadow: 0 24px 60px rgba(15, 23, 42, 0.28);
}

.desktop-drafts-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.desktop-drafts-header h2 { margin: 0; font-size: 16px; color: var(--text-strong, #1f2937); }
.desktop-drafts-header p { margin: 4px 0 0; font-size: 12px; color: var(--muted, #6b7280); }

.desktop-drafts-empty { margin: 24px 0; text-align: center; font-size: 13px; color: var(--muted, #6b7280); }

.desktop-drafts-list {
  margin: 0;
  padding: 0;
  list-style: none;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.desktop-drafts-list li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--surface-muted, rgba(15, 23, 42, 0.04));
  border: 1px solid transparent;
}

.desktop-drafts-list li.is-conflict {
  border-color: var(--warning, #d97706);
}

.desktop-drafts-item-main { display: flex; flex-direction: column; gap: 3px; min-width: 0; }
.desktop-drafts-item-main strong { font-size: 13px; color: var(--text-strong, #1f2937); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.desktop-drafts-item-main small { font-size: 11px; color: var(--muted, #6b7280); }
.desktop-drafts-item-actions { display: flex; gap: 4px; flex-shrink: 0; }

.desktop-drafts-footer { display: flex; justify-content: flex-end; }

.desktop-drafts-sync-all {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 14px;
  border: none;
  border-radius: 9px;
  font-size: 12px;
  cursor: pointer;
  color: #fff;
  background: var(--primary, #2f80ed);
}

.desktop-drafts-sync-all:disabled { opacity: 0.55; cursor: default; }
</style>
