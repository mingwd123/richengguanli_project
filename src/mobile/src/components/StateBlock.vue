<script setup lang="ts">
withDefaults(defineProps<{
  kind: 'loading' | 'empty' | 'error'
  title?: string
  detail?: string
  retryText?: string
}>(), {
  title: '',
  detail: '',
  retryText: '重试',
})

const emit = defineEmits<{ retry: [] }>()
</script>

<template>
  <div class="state-block" :class="`state-${kind}`" role="status">
    <span v-if="kind === 'loading'" class="state-spinner" aria-hidden="true" />
    <p class="state-title">{{ title || (kind === 'loading' ? '加载中…' : kind === 'empty' ? '暂无内容' : '加载失败') }}</p>
    <p v-if="detail" class="state-detail">{{ detail }}</p>
    <button v-if="kind === 'error'" class="ghost-button state-retry" type="button" @click="emit('retry')">{{ retryText }}</button>
  </div>
</template>
