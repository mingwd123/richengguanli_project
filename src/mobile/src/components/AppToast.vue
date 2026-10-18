<script setup lang="ts">
import { useToast } from '@/stores/toast'

const toast = useToast()
</script>

<template>
  <div class="toast-host" aria-live="polite">
    <transition-group name="toast">
      <button
        v-for="item in toast.toasts.value"
        :key="item.id"
        class="toast-item"
        :class="`toast-${item.kind}`"
        type="button"
        @click="toast.dismiss(item.id)"
      >{{ item.message }}</button>
    </transition-group>
  </div>
</template>
