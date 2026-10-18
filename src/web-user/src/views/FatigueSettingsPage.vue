<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowLeft, BatteryMedium, BellRing, ClipboardCheck, Download, RotateCcw, Save, Trash2 } from 'lucide-vue-next'
import { useAppStore } from '../stores/app'

const router = useRouter()
const store = useAppStore()
const saving = ref(false)
const historyLoading = ref(false)
const preferences = reactive({
  fatigueTrackingEnabled: true,
  fatigueAlertEnabled: true,
  surveyEnabled: true,
  surveyTime: '21:30',
  capacityLocked: false,
})
const range = reactive({ dateFrom: '', dateTo: '' })

const profile = computed(() => store.fatigueProfile)
const history = computed(() => store.fatigueHistory?.list || [])
const maxHistoryScore = computed(() => Math.max(100, ...history.value.map(item => Math.max(Number(item.predictedScore || 0), Number(item.actualScore || 0)))))
const progress = computed(() => profile.value?.learningProgress || null)
const initialSaving = ref(false)
const showInitialCapacity = computed(() => {
  const item = profile.value
  if (!item || !item.fatigueTrackingEnabled || item.capacityLocked) return false
  if (item.initialCapacitySource) return false
  return (item.validSurveyDays || 0) === 0
})

async function chooseInitialCapacity(level: 'low' | 'normal' | 'high') {
  initialSaving.value = true
  try {
    await store.setInitialFatigueCapacity(level)
  } finally {
    initialSaving.value = false
  }
}

function progressPercent(current: number, threshold: number) {
  if (!threshold || threshold <= 0) return 0
  return Math.min(100, Math.round((current / threshold) * 100))
}

const progressHint = computed(() => {
  if (!progress.value) return ''
  if (!progress.value.learningEnabled) return '个性化学习当前已关闭，参数不会随调查自动调整。'
  if (progress.value.lowInformation) return '你的自评分数分布较集中，模型学习会变慢；按当天真实感受填写会让结果更准。'
  if (progress.value.capacityLocked) return '个性化参数已锁定，学习暂停；取消锁定后会继续校准。'
  const weight = progress.value.weight
  if (weight.met) return '五档强度已按你的数据校准，继续填写调查会让结果更稳定。'
  const missingSamples = Math.max(0, weight.sampleThreshold - weight.samples)
  const missingSpan = Math.max(0, weight.spanThreshold - weight.spanDays)
  const metLevels = weight.levels.filter(item => item.met).length
  const levelThreshold = weight.levels[0]?.threshold ?? 0
  const parts: string[] = []
  if (missingSamples > 0) parts.push(`还差 ${missingSamples} 条有效调查`)
  if (missingSpan > 0) parts.push(`时间跨度还差 ${missingSpan} 天`)
  if (metLevels < weight.levels.length) parts.push(`已有 ${metLevels}/${weight.levels.length} 档满足每档至少 ${levelThreshold} 天`)
  return parts.length ? `五档强度校准：${parts.join('、')}。` : '五档强度即将进入校准。'
})

function dateKey(date: Date) {
  const formatter = new Intl.DateTimeFormat('en-CA', {
    timeZone: store.profile?.timezone || 'Asia/Shanghai',
    year: 'numeric', month: '2-digit', day: '2-digit'
  })
  return formatter.format(date)
}

function hydratePreferences() {
  if (!profile.value) return
  preferences.fatigueTrackingEnabled = profile.value.fatigueTrackingEnabled
  preferences.fatigueAlertEnabled = profile.value.fatigueAlertEnabled
  preferences.surveyEnabled = profile.value.surveyEnabled
  preferences.surveyTime = String(profile.value.surveyTime || '21:30').slice(0, 5)
  preferences.capacityLocked = profile.value.capacityLocked
}

async function loadHistory() {
  historyLoading.value = true
  try {
    await store.loadFatigueHistory(range.dateFrom, range.dateTo)
  } finally {
    historyLoading.value = false
  }
}

async function savePreferences() {
  saving.value = true
  try {
    await store.updateFatiguePreferences({ ...preferences })
  } finally {
    saving.value = false
  }
}

async function resetModel() {
  if (!window.confirm('确认重置个性化疲劳模型？已有调查记录会保留，但不再用于后续自动学习。')) return
  if (await store.resetFatigueProfile()) hydratePreferences()
}

async function deleteHistory() {
  if (!window.confirm('确认删除全部疲劳调查历史及团队完成疲劳快照？完成日期仍会保留，但疲劳等级和权重无法恢复。')) return
  await store.deleteFatigueSurveyHistory()
  await loadHistory()
}

function stageLabel(stage?: string) {
  if (stage === 'personalized') return '已个性化'
  if (stage === 'calibrating') return '校准中'
  return '基础估算'
}

function confidenceLabel(value?: string) {
  if (value === 'high') return '高'
  if (value === 'medium') return '中'
  return '低'
}

function scoreClass(score?: number) {
  const value = Number(score || 0)
  if (value >= 85) return 'danger'
  if (value >= 70) return 'warning'
  return 'healthy'
}

watch(profile, hydratePreferences)

onMounted(async () => {
  const now = new Date()
  range.dateTo = dateKey(now)
  range.dateFrom = dateKey(new Date(now.getTime() - 29 * 24 * 60 * 60 * 1000))
  await store.loadFatigueProfile()
  hydratePreferences()
  await loadHistory()
})
</script>

<template>
  <section class="fatigue-page fatigue-settings-page">
    <header class="fatigue-page-head">
      <div>
        <p class="eyebrow">个性化模型 · v{{ profile?.algorithmVersion || 2 }}</p>
        <h2>疲劳评估设置</h2>
        <p class="hint">{{ stageLabel(profile?.modelStage) }} · {{ profile?.validSurveyDays || 0 }} 个有效调查日</p>
      </div>
      <button class="plain-button" title="返回个人中心" @click="router.push('/profile')"><ArrowLeft :size="16" />返回</button>
    </header>

    <div class="fatigue-settings-layout">
      <div class="fatigue-settings-main">
        <section class="fatigue-settings-panel">
          <div class="section-title"><span class="section-icon fatigue"><BatteryMedium :size="18" /></span><div><h2>评估与提醒</h2><p>个人日程疲劳偏好</p></div></div>
          <div class="fatigue-setting-rows">
            <label class="fatigue-setting-row">
              <span><strong>疲劳追踪</strong><small>每日负荷计算与历史汇总</small></span>
              <input v-model="preferences.fatigueTrackingEnabled" type="checkbox" />
            </label>
            <label class="fatigue-setting-row" :class="{ disabled: !preferences.fatigueTrackingEnabled }">
              <span><strong>负荷提醒</strong><small>较疲劳、高负荷与可能过载</small></span>
              <input v-model="preferences.fatigueAlertEnabled" type="checkbox" :disabled="!preferences.fatigueTrackingEnabled" />
            </label>
            <label class="fatigue-setting-row" :class="{ disabled: !preferences.fatigueTrackingEnabled }">
              <span><strong>日终调查</strong><small>个人日程带来的实际疲劳反馈</small></span>
              <input v-model="preferences.surveyEnabled" type="checkbox" :disabled="!preferences.fatigueTrackingEnabled" />
            </label>
            <label class="fatigue-setting-row fatigue-time-setting" :class="{ disabled: !preferences.surveyEnabled || !preferences.fatigueTrackingEnabled }">
              <span><strong>调查时间</strong><small>{{ store.profile?.timezone || 'Asia/Shanghai' }}</small></span>
              <input v-model="preferences.surveyTime" type="time" :disabled="!preferences.surveyEnabled || !preferences.fatigueTrackingEnabled" />
            </label>
            <label class="fatigue-setting-row">
              <span><strong>锁定个性化参数</strong><small>保留当前上限与五档系数</small></span>
              <input v-model="preferences.capacityLocked" type="checkbox" />
            </label>
          </div>
          <div class="form-actions"><button class="primary" :disabled="saving" @click="savePreferences"><Save :size="16" />{{ saving ? '保存中...' : '保存设置' }}</button></div>
        </section>

        <section v-if="showInitialCapacity" class="fatigue-settings-panel fatigue-initial-panel">
          <div class="section-title"><span class="section-icon fatigue"><BatteryMedium :size="18" /></span><div><h2>先给上限一个起点</h2><p>冷启动只需要一次，之后按你的每日自评自动校准</p></div></div>
          <p class="hint">你通常一天能承受多少费力的工作？先选一个大致水平，系统会把它作为上限初值。</p>
          <div class="fatigue-initial-options">
            <button type="button" :disabled="initialSaving" @click="chooseInitialCapacity('low')"><strong>偏少</strong><small>一天做不了太多费力的事</small></button>
            <button type="button" :disabled="initialSaving" @click="chooseInitialCapacity('normal')"><strong>一般</strong><small>和大多数人差不多</small></button>
            <button type="button" :disabled="initialSaving" @click="chooseInitialCapacity('high')"><strong>偏多</strong><small>一天能扛不少费力的事</small></button>
          </div>
        </section>

        <section class="fatigue-settings-panel fatigue-history-panel">
          <div class="fatigue-history-head">
            <div class="section-title"><span class="section-icon time"><ClipboardCheck :size="18" /></span><div><h2>负荷与反馈历史</h2><p>{{ range.dateFrom }} 至 {{ range.dateTo }}</p></div></div>
            <div class="fatigue-history-actions">
              <input v-model="range.dateFrom" type="date" aria-label="开始日期" />
              <input v-model="range.dateTo" type="date" aria-label="结束日期" />
              <button class="icon-button" title="刷新历史" :disabled="historyLoading" @click="loadHistory"><RotateCcw :class="{ spinning: historyLoading }" :size="17" /></button>
              <button class="icon-button" title="导出 CSV" @click="store.exportFatigueHistory(range.dateFrom, range.dateTo)"><Download :size="17" /></button>
            </div>
          </div>
          <div v-if="history.length" class="fatigue-history-list">
            <article v-for="item in history" :key="item.localDate" class="fatigue-history-row">
              <div class="fatigue-history-date"><strong>{{ item.localDate }}</strong><small>{{ item.completedCount }} 项完成 · 已完成 {{ item.completedScore ?? 0 }} 分</small></div>
              <div class="fatigue-history-bars">
                <div><span>预计</span><i><b :class="scoreClass(item.predictedScore)" :style="{ width: `${Number(item.predictedScore || 0) / maxHistoryScore * 100}%` }"></b></i><em>{{ item.predictedScore }}</em></div>
                <div><span>反馈</span><i><b v-if="item.actualScore !== undefined" class="actual" :style="{ width: `${Number(item.actualScore || 0) / maxHistoryScore * 100}%` }"></b></i><em>{{ item.actualScore ?? '-' }}</em></div>
              </div>
              <span :class="['tag', item.modelEligible ? 'blue' : '']">{{ item.modelEligible ? `学习权重 ${item.learningWeight}` : item.actualScore === undefined ? '未调查' : '仅保留' }}</span>
            </article>
          </div>
          <div v-else class="compact-empty">{{ historyLoading ? '正在加载历史...' : '当前日期范围内暂无记录' }}</div>
        </section>

        <section class="fatigue-settings-panel fatigue-data-actions">
          <div class="section-title"><span class="section-icon"><RotateCcw :size="18" /></span><div><h2>模型与数据</h2><p>重置参数或删除调查历史</p></div></div>
          <div class="fatigue-danger-actions">
            <button @click="resetModel"><RotateCcw :size="16" />重置个性化模型</button>
            <button class="danger-action" @click="deleteHistory"><Trash2 :size="16" />删除调查历史</button>
          </div>
        </section>
      </div>

      <aside class="detail-panel fatigue-model-panel">
        <div class="section-title"><span class="section-icon time"><BellRing :size="18" /></span><div><h2>当前模型</h2><p>{{ stageLabel(profile?.modelStage) }}</p></div></div>
        <dl class="fatigue-insight-list">
          <div><dt>单日承受上限</dt><dd>{{ profile?.limitScore ?? 100 }} 分</dd></div>
          <div><dt>有效样本</dt><dd>{{ profile?.validSurveyDays || 0 }} 天</dd></div>
          <div><dt>置信度</dt><dd>{{ confidenceLabel(profile?.confidence) }}</dd></div>
          <div><dt>参数状态</dt><dd>{{ profile?.capacityLocked ? '已锁定' : '自动校准' }}</dd></div>
        </dl>

        <div v-if="progress" class="fatigue-learning-progress">
          <h3>学习进度</h3>
          <div class="fatigue-progress-row">
            <span>上限校准<small>{{ progress.capacity.met ? '已按你的数据开始校准' : `还差 ${Math.max(0, progress.capacity.threshold - progress.capacity.samples)} 条有效调查` }}</small></span>
            <i><b :style="{ width: `${progressPercent(progress.capacity.samples, progress.capacity.threshold)}%` }"></b></i>
            <em>{{ progress.capacity.samples }} / {{ progress.capacity.threshold }}</em>
          </div>
          <div class="fatigue-progress-row">
            <span>五档强度<small>需 {{ progress.weight.sampleThreshold }} 条且跨度 {{ progress.weight.spanThreshold }} 天</small></span>
            <i><b :style="{ width: `${progressPercent(progress.weight.samples, progress.weight.sampleThreshold)}%` }"></b></i>
            <em>{{ progress.weight.samples }} / {{ progress.weight.sampleThreshold }}</em>
          </div>
          <div class="fatigue-level-progress">
            <span v-for="item in progress.weight.levels" :key="item.level" :class="['tag', item.met ? 'blue' : '']">
              疲劳 {{ item.level }} · {{ item.days }}/{{ item.threshold }} 天
            </span>
          </div>
          <p class="hint">{{ progressHint }}</p>
        </div>

        <div class="fatigue-weight-list">
          <h3>五档当前系数</h3>
          <div v-for="level in 5" :key="level"><span><i :class="`level-${level}`"></i>疲劳 {{ level }}</span><strong>{{ profile?.weights?.[String(level)] ?? [1, 2, 3, 5, 8][level - 1] }}</strong></div>
        </div>
        <p class="fatigue-disclaimer">{{ profile?.disclaimer || '疲劳结果仅用于个人日程规划参考，不构成医疗诊断或健康建议。' }}</p>
      </aside>
    </div>
  </section>
</template>
