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
      <div class="action-sheet" role="menu">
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
