<script setup lang="ts">
import { computed, ref } from 'vue'
import type { PlanItem } from '@web/stores/community'

const props = defineProps<{items: PlanItem[]}>()
const expanded = ref(false)
const ordered = computed(() => [...props.items].sort((a,b) => a.day - b.day || a.time.localeCompare(b.time)))
</script>

<template>
  <div class="preview-list">
    <ol aria-label="计划时间轴">
      <li v-for="(item,i) in ordered.slice(0,expanded ? ordered.length : 3)" :key="i">
        <time>第{{ item.day }}天 {{ item.time }}</time>
        <b>{{ item.title }}</b><small>{{ item.minutes }} 分钟</small>
      </li>
    </ol>
    <button v-if="items.length > 3" class="plain-button" :aria-expanded="expanded" @click="expanded=!expanded">
      {{ expanded ? '收起时间轴' : '展开其余 ' + (items.length-3) + ' 项' }}
    </button>
  </div>
</template>

<style scoped>
.preview-list {padding:0 12px 10px;background:var(--primary-soft);border-radius:0 0 16px 16px;margin-top:-13px}
ol {list-style:none;padding:0;margin:0}
li {display:grid;grid-template-columns:auto 1fr auto;align-items:center;gap:10px;font-size:13px;padding:9px 0}
time {font-size:12px;font-variant-numeric:tabular-nums;color:var(--primary)}
b {position:relative;padding-left:12px;font-weight:600}
b:before {content:"";position:absolute;left:0;top:6px;width:6px;height:6px;background:var(--primary);border-radius:50%}
small {color:var(--muted);font-size:12px}
</style>
