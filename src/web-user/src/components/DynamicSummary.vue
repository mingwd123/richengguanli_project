<script setup lang="ts">
import type { DynamicFatigue } from '../types'
defineProps<{state:DynamicFatigue;compact?:boolean}>()
</script>

<template>
  <details class="dynamic-summary" :class="{compact}">
    <summary>
      <b>{{ compact ? '分数明细' : '动态疲劳 '+state.score+' 分' }}</b>
      <em v-if="state.lastAt!=null" :class="{gain:state.lastChange<0}">
        {{state.lastReason}}{{state.lastReason==='自评'?' '+state.rating+' 分':state.lastChange>0?' +'+state.lastChange:state.lastChange<0?' −'+Math.abs(state.lastChange):' · 无变化'}}
      </em>
      <em v-else>{{compact?'今日暂无变化':'仅按今日活动估算'}}</em>
    </summary>
    <div class="math">
      {{state.rating==null?'今日起点 0':'最近自评 '+state.rating}} ＋ 工作 {{state.work}} − 恢复 {{state.relief}} ＝ {{state.score}}
    </div>
    <div>全天估算恢复 {{state.dailyRelief}} 分。{{state.rating==null?'未自评时从 0 分起算。':'仅计算最近自评之后的变化。'}}分数最低为 0，最高为 100。</div>
    <div v-if="state.unplaced">有 {{state.unplaced}} 条补记未填写结束时间，仅统计次数和时长。</div>
    <div v-if="state.score>=70">当前疲劳偏高，建议先休息再继续。</div>
  </details>
</template>
<style scoped>
.dynamic-summary{font-size:12px;line-height:1.6;min-width:0;overflow-wrap:anywhere;color:var(--ui-muted,var(--muted))}
summary{cursor:pointer;color:var(--ui-accent,var(--primary-strong));font-weight:600}
em{font-size:11px;font-style:normal;font-weight:400;margin-left:8px;color:var(--ui-muted,var(--muted))}
.gain{font-weight:600;color:var(--ui-accent,var(--primary-strong))}
.math{margin:6px 0 3px;font-weight:600;font-variant-numeric:tabular-nums}
.compact{border-radius:16px;background:var(--card);padding:12px 16px;font-size:13px;color:var(--text-secondary)}
.compact summary{color:var(--brand-strong)}
.compact em{font-size:12px}
</style>
