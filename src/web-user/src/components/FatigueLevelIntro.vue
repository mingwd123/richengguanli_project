<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { CircleHelp } from 'lucide-vue-next'

const open = ref(false)
const root = ref<HTMLElement | null>(null)
const trigger = ref<HTMLButtonElement | null>(null)
const panel = ref<HTMLElement | null>(null)
const compact = ref(false)
let mediaQuery: MediaQueryList | null = null
const PANEL_WIDTH = 400

const levels = [
  { level: 1, name: '几乎不累', reference: '≤ 15 分钟' },
  { level: 2, name: '轻微消耗', reference: '≤ 30 分钟' },
  { level: 3, name: '一般', reference: '≤ 60 分钟' },
  { level: 4, name: '比较劳累', reference: '≤ 120 分钟' },
  { level: 5, name: '非常劳累', reference: '> 120 分钟' },
]

// 统一口径：只讲分数与上限，不出现"容量"与"75"；也不显示权重倍数。
const steps = [
  { step: '折算', text: '每条日程按你选的等级折算成负荷点。等级越高，折算出的点增长越快。' },
  { step: '汇总', text: '当天所有日程的负荷点相加。跨天任务按每天推进的比例计入，不会一次性全算在第一天。' },
  { step: '换算成分', text: '换算成 0–100 分，你的单日承受上限就是 100 分；默认水平下，1 点约等于 4.2 分。' },
  { step: '给出状态', text: '按分数落档：舒适、较满、较疲劳、高负荷、可能过载。达到 70 分开始提醒，85 分加重，100 分提示可能过载。' },
  { step: '学习你的差异', text: '每晚 21:30 后填写一次当天感受，系统会据此校准你的单日上限与五档各自的强度。阶段从“基础估算”走到“校准中”，再到“已个性化”。' },
]

const sources = [
  { name: '你手选', text: '默认来源，最准确。' },
  { name: '按预计时长推断', text: '未选等级但填了预计投入时长时，按参考时长推断一个等级。' },
  { name: '按一般计入', text: '等级与时长都没有填时，按“一般”计入当天负荷。' },
]

function close() {
  open.value = false
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') close()
}

function onDocumentPointerDown(event: MouseEvent) {
  const target = event.target as Node
  if (root.value?.contains(target) || panel.value?.contains(target)) return
  close()
}

/**
 * 面板挂到 body 上：标题区带有 backdrop-filter，会让 position: fixed 的后代
 * 以标题区为包含块，直接放在组件内部会导致移动端"底部面板"跑到页头位置。
 * 宽屏按触发器实际坐标定位；窄屏（≤900px）交给 CSS 做底部面板。
 */
const panelStyle = computed(() => {
  if (compact.value) return {}
  const rect = trigger.value?.getBoundingClientRect()
  if (!rect) return {}
  const maxLeft = Math.max(12, window.innerWidth - PANEL_WIDTH - 12)
  return {
    top: `${Math.round(rect.bottom + 12)}px`,
    left: `${Math.round(Math.min(rect.left, maxLeft))}px`,
  }
})

function syncCompact(matches: boolean) {
  compact.value = matches
}

watch(open, value => {
  if (value) {
    document.addEventListener('keydown', onKeydown)
    document.addEventListener('mousedown', onDocumentPointerDown)
  } else {
    document.removeEventListener('keydown', onKeydown)
    document.removeEventListener('mousedown', onDocumentPointerDown)
  }
})

onMounted(() => {
  mediaQuery = window.matchMedia('(max-width: 900px)')
  syncCompact(mediaQuery.matches)
  mediaQuery.addEventListener('change', event => syncCompact(event.matches))
})

onBeforeUnmount(() => {
  document.removeEventListener('keydown', onKeydown)
  document.removeEventListener('mousedown', onDocumentPointerDown)
  mediaQuery?.removeEventListener('change', () => undefined)
})
</script>

<template>
  <div ref="root" class="fatigue-intro">
    <button
      ref="trigger"
      type="button"
      class="fatigue-intro-trigger"
      :aria-expanded="open"
      aria-controls="fatigue-intro-panel"
      :title="open ? '收起疲劳程度说明' : '了解疲劳程度是怎么算的'"
      @click="open = !open"
    >
      <CircleHelp :size="14" />
      <span>疲劳程度说明</span>
    </button>

    <Teleport to="body">
      <transition name="page-fade">
        <section
          v-if="open"
          id="fatigue-intro-panel"
          ref="panel"
          class="fatigue-intro-panel"
          :class="{ compact }"
          :style="panelStyle"
          role="dialog"
          aria-label="疲劳程度说明"
        >
        <header class="fatigue-intro-head">
          <strong>疲劳程度是怎么算出来的</strong>
          <button type="button" class="plain-button" @click="close">关闭</button>
        </header>

        <p class="fatigue-intro-lead">
          疲劳程度用来估算每条日程的消耗。等级由你判断，系统会把你的实际感受学进个人模型，越用越贴合你。
        </p>

        <section class="fatigue-intro-block">
          <h3>五档含义与参考时长</h3>
          <ul class="fatigue-intro-levels">
            <li v-for="item in levels" :key="item.level">
              <span class="fatigue-intro-level"><i :class="`level-${item.level}`"></i>{{ item.level }}</span>
              <span class="fatigue-intro-level-name">{{ item.name }}</span>
              <em>{{ item.reference }}</em>
            </li>
          </ul>
          <p class="hint">等级越高，对当天分数的影响越大——五档之间不是等差的，所以最累的那几件事值得认真标注。</p>
        </section>

        <section class="fatigue-intro-block">
          <h3>计量方式</h3>
          <ol class="fatigue-intro-steps">
            <li v-for="item in steps" :key="item.step">
              <span>{{ item.step }}</span>
              <p>{{ item.text }}</p>
            </li>
          </ol>
        </section>

        <section class="fatigue-intro-block">
          <h3>等级从哪来</h3>
          <ul class="fatigue-intro-sources">
            <li v-for="item in sources" :key="item.name">
              <span>{{ item.name }}</span>
              <p>{{ item.text }}</p>
            </li>
          </ul>
        </section>

        <section class="fatigue-intro-block">
          <h3>边界说明</h3>
          <p class="hint">团队任务的完成疲劳只用于展示，不参与你的个人模型。</p>
          <p class="fatigue-intro-disclaimer">疲劳结果仅用于个人日程规划参考，不构成医疗诊断或健康建议。</p>
        </section>
        </section>
      </transition>
    </Teleport>
  </div>
</template>
