<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import type { FatigueProfile, FatigueReport, FatigueSurvey, FatigueSurveyToday } from '@web/types'

const auth = useAuthStore()
const toast = useToast()

type TabKey = 'survey' | 'report' | 'settings'
const tab = ref<TabKey>('survey')
const tabs = [
  { key: 'survey', label: '今日调查' },
  { key: 'report', label: '报表' },
  { key: 'settings', label: '设置' },
] as const

/* ---------- 调查 ---------- */
const surveyLoading = ref(false)
const surveyError = ref('')
const surveyData = ref<FatigueSurveyToday | null>(null)
const form = ref({ score: 50, externalFactorLevel: 0, externalFactorTags: [] as string[] })
const submitting = ref(false)

const factorOptions = [
  { value: 0, label: '没有明显额外因素' },
  { value: 1, label: '有一些额外因素' },
  { value: 2, label: '额外因素影响明显' },
]
const tagOptions = ['睡眠不足', '身体不适', '情绪压力', '临时额外事务', '高强度运动或出行', '存在未记录任务', '其他']

const existingSurvey = computed(() => {
  const s = surveyData.value?.survey
  return s && 'score' in s ? (s as FatigueSurvey) : null
})

const scoreLabel = computed(() => {
  const score = form.value.score
  if (score < 13) return '完全不累，精力充足'
  if (score < 38) return '有一点累'
  if (score < 63) return '明显疲劳，但还能继续'
  if (score < 88) return '很累，需要休息'
  return '精疲力尽，不适合继续安排任务'
})

async function loadSurvey() {
  surveyLoading.value = true
  surveyError.value = ''
  try {
    const data = await auth.authedRequest<FatigueSurveyToday>('/fatigue/survey/today')
    surveyData.value = data
    const s = data.survey && 'score' in data.survey ? (data.survey as FatigueSurvey) : null
    form.value = {
      score: s?.score ?? 50,
      externalFactorLevel: s?.externalFactorLevel ?? 0,
      externalFactorTags: s?.externalFactorTagList ? [...s.externalFactorTagList] : [],
    }
  } catch (e: any) {
    surveyError.value = e?.message || '加载失败'
  } finally {
    surveyLoading.value = false
  }
}

function toggleTag(tag: string) {
  const tags = form.value.externalFactorTags
  const index = tags.indexOf(tag)
  if (index >= 0) tags.splice(index, 1)
  else tags.push(tag)
}

async function submitSurvey() {
  if (submitting.value) return
  submitting.value = true
  try {
    await auth.authedRequest('/fatigue/surveys', {
      method: 'POST',
      body: JSON.stringify({
        score: form.value.score,
        externalFactorLevel: form.value.externalFactorLevel,
        externalFactorTags: form.value.externalFactorTags,
      }),
    })
    toast.success('今日疲劳调查已提交')
    await loadSurvey()
  } catch (e: any) {
    toast.error(e?.message || '提交失败')
  } finally {
    submitting.value = false
  }
}

/* ---------- 报表 ---------- */
const reportLoading = ref(false)
const reportError = ref('')
const period = ref<'week' | 'month'>('week')
const report = ref<FatigueReport | null>(null)

async function loadReport() {
  reportLoading.value = true
  reportError.value = ''
  try {
    report.value = await auth.authedRequest<FatigueReport>(`/fatigue/report?period=${period.value}`)
  } catch (e: any) {
    reportError.value = e?.message || '加载失败'
  } finally {
    reportLoading.value = false
  }
}

const trendMax = computed(() => Math.max(1, ...(report.value?.trend.map(t => t.totalCompletedLoad) ?? [1])))

/* ---------- 设置 ---------- */
const settingsLoading = ref(false)
const settingsError = ref('')
const saving = ref(false)
const profile = ref<FatigueProfile | null>(null)

async function loadSettings() {
  settingsLoading.value = true
  settingsError.value = ''
  try {
    profile.value = await auth.authedRequest<FatigueProfile>('/fatigue/profile')
  } catch (e: any) {
    settingsError.value = e?.message || '加载失败'
  } finally {
    settingsLoading.value = false
  }
}

async function saveSettings() {
  const p = profile.value
  if (!p || saving.value) return
  saving.value = true
  try {
    profile.value = await auth.authedRequest<FatigueProfile>('/fatigue/preferences', {
      method: 'PUT',
      body: JSON.stringify({
        fatigueTrackingEnabled: p.fatigueTrackingEnabled,
        fatigueAlertEnabled: p.fatigueAlertEnabled,
        surveyEnabled: p.surveyEnabled,
        surveyTime: p.surveyTime,
      }),
    })
    toast.success('疲劳设置已保存')
  } catch (e: any) {
    toast.error(e?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

function switchTab(key: TabKey) {
  tab.value = key
  if (key === 'survey' && !surveyData.value) loadSurvey()
  if (key === 'report' && !report.value) loadReport()
  if (key === 'settings' && !profile.value) loadSettings()
}

onMounted(loadSurvey)
</script>

<template>
  <div class="page">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>疲劳度</h1>
    </header>

    <div class="chip-row" role="tablist">
      <button
        v-for="t in tabs"
        :key="t.key"
        class="chip-button"
        :class="{ active: tab === t.key }"
        type="button"
        role="tab"
        @click="switchTab(t.key)"
      >{{ t.label }}</button>
    </div>

    <!-- 今日调查 -->
    <template v-if="tab === 'survey'">
      <StateBlock v-if="surveyLoading" kind="loading" />
      <StateBlock v-else-if="surveyError" kind="error" :detail="surveyError" @retry="loadSurvey" />

      <section v-else-if="surveyData" class="card survey-card">
        <template v-if="existingSurvey">
          <h2>今日已提交</h2>
          <p class="card-detail">疲劳评分 {{ existingSurvey.score }} / 100 · 完成负载快照 {{ existingSurvey.completedLoadSnapshot }}</p>
          <p v-if="existingSurvey.externalFactorLevel > 0" class="card-detail">
            额外因素：{{ existingSurvey.externalFactorTags || '未标记' }}
          </p>
        </template>

        <template v-else>
          <h2>今天感觉怎么样？</h2>
          <label class="field">
            <span>疲劳评分：{{ form.score }} / 100 — {{ scoreLabel }}</span>
            <input v-model.number="form.score" type="range" min="0" max="100" step="5" class="score-slider" />
          </label>

          <fieldset class="factor-group">
            <legend>额外因素</legend>
            <button
              v-for="option in factorOptions"
              :key="option.value"
              class="chip-button"
              :class="{ active: form.externalFactorLevel === option.value }"
              type="button"
              @click="form.externalFactorLevel = option.value"
            >{{ option.label }}</button>
          </fieldset>

          <fieldset v-if="form.externalFactorLevel > 0" class="factor-group">
            <legend>因素标签（可多选）</legend>
            <button
              v-for="tag in tagOptions"
              :key="tag"
              class="chip-button"
              :class="{ active: form.externalFactorTags.includes(tag) }"
              type="button"
              @click="toggleTag(tag)"
            >{{ tag }}</button>
          </fieldset>

          <button class="primary-button" type="button" :disabled="submitting" @click="submitSurvey">提交调查</button>
        </template>
      </section>
    </template>

    <!-- 报表 -->
    <template v-else-if="tab === 'report'">
      <div class="chip-row">
        <button class="chip-button" :class="{ active: period === 'week' }" type="button" @click="period = 'week'; loadReport()">近一周</button>
        <button class="chip-button" :class="{ active: period === 'month' }" type="button" @click="period = 'month'; loadReport()">近一月</button>
      </div>

      <StateBlock v-if="reportLoading" kind="loading" />
      <StateBlock v-else-if="reportError" kind="error" :detail="reportError" @retry="loadReport" />

      <template v-else-if="report">
        <section class="card">
          <h2>概览（{{ report.dateFrom }} ~ {{ report.dateTo }}）</h2>
          <ul class="report-grid">
            <li><span>完成率</span><strong>{{ report.summary.personalCompletionRate == null ? '—' : `${Math.round(report.summary.personalCompletionRate * 100)}%` }}</strong></li>
            <li><span>个人完成负载</span><strong>{{ report.summary.personalCompletedLoad }}</strong></li>
            <li><span>团队完成负载</span><strong>{{ report.summary.teamCompletedLoad }}</strong></li>
            <li><span>总完成负载</span><strong>{{ report.summary.totalCompletedLoad }}</strong></li>
            <li><span>平均预测分</span><strong>{{ report.summary.predictedScoreAvg == null ? '—' : Math.round(report.summary.predictedScoreAvg) }}</strong></li>
            <li><span>平均自评分</span><strong>{{ report.summary.surveyScoreAvg == null ? '—' : Math.round(report.summary.surveyScoreAvg) }}</strong></li>
            <li v-if="report.summary.peakDay"><span>峰值日</span><strong>{{ report.summary.peakDay }}（{{ report.summary.peakDayLoad }}）</strong></li>
          </ul>
        </section>

        <section class="card">
          <h2>每日完成负载</h2>
          <ul class="trend-list">
            <li v-for="t in report.trend" :key="t.localDate" class="trend-row">
              <span class="trend-date">{{ t.localDate.slice(5) }}</span>
              <span class="trend-track">
                <span class="trend-fill" :style="{ width: `${Math.round((t.totalCompletedLoad / trendMax) * 100)}%` }" />
              </span>
              <span class="trend-value">{{ t.totalCompletedLoad }}</span>
            </li>
          </ul>
          <p v-if="report.disclaimer" class="card-detail">{{ report.disclaimer }}</p>
        </section>
      </template>
    </template>

    <!-- 设置 -->
    <template v-else>
      <StateBlock v-if="settingsLoading" kind="loading" />
      <StateBlock v-else-if="settingsError" kind="error" :detail="settingsError" @retry="loadSettings" />

      <section v-else-if="profile" class="card">
        <h2>疲劳设置</h2>
        <label class="switch-row">
          <span>疲劳追踪</span>
          <input v-model="profile.fatigueTrackingEnabled" type="checkbox" role="switch" />
        </label>
        <label class="switch-row">
          <span>负载预警</span>
          <input v-model="profile.fatigueAlertEnabled" type="checkbox" role="switch" />
        </label>
        <label class="switch-row">
          <span>每日调查</span>
          <input v-model="profile.surveyEnabled" type="checkbox" role="switch" />
        </label>
        <label class="field" style="margin-top: 10px;">
          <span>调查提醒时间</span>
          <input v-model="profile.surveyTime" type="time" />
        </label>
        <button class="primary-button" type="button" style="margin-top: 12px;" :disabled="saving" @click="saveSettings">保存设置</button>
      </section>
    </template>
  </div>
</template>
