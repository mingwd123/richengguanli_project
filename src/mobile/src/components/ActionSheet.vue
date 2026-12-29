<script setup lang="ts">
export interface ActionSheetItem {
  label: string
  danger?: boolean
  handler: () => void
}

defineProps<{
  open: boolean
  title?: string
  items: ActionSheetItem[]
}>()

const emit = defineEmits<{ close: [] }>()

function run(item: ActionSheetItem) {
  emit('close')
  item.handler()
}
</script>

<template>
  <Teleport to="body">
    <div v-if="open" class="action-sheet-backdrop" @click.self="emit('close')">
      <div :class="{compact:items.length>6}" class="action-sheet" role="menu">
        <p v-if="title" class="action-sheet-title">{{ title }}</p>
        <button
          v-for="item in items"
          :key="item.label"
          class="action-sheet-item"
          :class="{ danger: item.danger }"
          type="button"
          role="menuitem"
          @click="run(item)"
        >{{ item.label }}</button>
        <button class="action-sheet-item action-sheet-cancel" type="button" @click="emit('close')">取消</button>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.compact {display:grid;grid-template-columns:1fr 1fr;gap:8px;padding:16px 16px calc(12px + var(--safe-bottom));border-radius:24px 24px 0 0;max-width:580px;margin-inline:auto}
.compact .action-sheet-title,.compact .action-sheet-cancel {grid-column:1/-1}
.compact .action-sheet-title {font-size:17px;color:var(--text);font-weight:650;margin:2px 0 8px}
.compact .action-sheet-item:not(.action-sheet-cancel) {font-size:15px;background:var(--surface);border-radius:14px}
.compact .action-sheet-item:first-of-type {color:var(--brand-strong);background:var(--mist);font-weight:600}
.compact .action-sheet-item.danger {background:color-mix(in srgb,var(--danger) 8%,var(--card))}
</style>
