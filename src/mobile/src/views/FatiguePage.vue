<script setup lang="ts">
import PlanningAssistant from '@web/components/PlanningAssistant.vue'
import RecoveryPanel from '@web/components/RecoveryPanel.vue'
import { catOwner, connectCat } from '@web/utils/companion'
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { dateKeyInTimezone } from '@web/utils/helpers'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useToast } from '@/stores/toast'
import DaiCat from '@web/components/DaiCat.vue'
import { surveyPose } from '@/utils/today'
import StateBlock from '@/components/StateBlock.vue'
import type { FatigueProfile, FatigueReport, FatigueSurvey, FatigueSurveyToday } from '@web/types'

const auth = useAuthStore()
const toast = useToast()
const route = useRoute()
const router = useRouter()

type TabKey = 'survey' | 'report' | 'settings'
const tab = ref<TabKey>('survey')
const tabs = [
  { key: 'survey', label: '今日调查' },
  { key: 'report', label: '疲劳报告' },
  { key: 'settings', label: '设置' },
] as const

/* ---------- 调查 ---------- */
const surveyLoading = ref(false)
const surveyError = ref('')
const surveyData = ref<FatigueSurveyToday | null>(null)
const form = ref({ score: 50, externalFactorLevel: 0, externalFactorTags: [] as string[] })
const submitting = ref(false)
const editing = ref(false)
const canEdit = computed(() => {
  const p = surveyData.value?.profile
  return p?.surveyEnabled && p.fatigueTrackingEnabled && p.surveysFeatureEnabled !== false && p.featureEnabled !== false
})

function resetForm() {
  const s = existingSurvey.value
  form.value = {
    score: s?.score ?? 50,
    externalFactorLevel: s?.externalFactorLevel ?? 0,
    externalFactorTags: [...(s?.externalFactorTagList ?? [])],
  }
}

function cancelEdit() {
  resetForm()
  editing.value = false
  if (route.query.from === 'today') router.back()
}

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
    const query = route.query.from === 'today' ? '?date=' + dateKeyInTimezone() : ''
    const data = await auth.authedRequest<FatigueSurveyToday>('/fatigue/survey/today' + query)
    surveyData.value = data
    resetForm()
    editing.value = !!existingSurvey.value && route.query.edit === '1' && !!canEdit.value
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
  if (submitting.value || !canEdit.value) return
  submitting.value = true
  try {
    await auth.authedRequest('/fatigue/surveys', {
      method: 'POST',
      body: JSON.stringify({
        localDate: surveyData.value?.localDate,
        score: form.value.score,
        externalFactorLevel: form.value.externalFactorLevel,
        externalFactorTags: form.value.externalFactorLevel ? form.value.externalFactorTags : [],
      }),
    })
    report.value = null
    toast.success(existingSurvey.value ? '自评已更新' : '疲劳调查已提交')
    if (route.query.from === 'today') router.back()
    else await loadSurvey()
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

let reportId = 0
const day = ref(0)
const bars = ref<HTMLElement>()
watch(bars, el => {
  if (el) el.scrollLeft = el.scrollWidth
}, {flush:'post'})
const selected = computed(() => report.value?.trend[day.value])
async function loadReport() {
  const id = ++reportId
  reportLoading.value = true
  reportError.value = ''
  try {
    const data = await auth.authedRequest<FatigueReport>(`/fatigue/report?period=${period.value}`)
    if (id !== reportId) return
    report.value = data
    const index = data.trend.findIndex(item=>item.localDate===dateKeyInTimezone(Date.now(),data.timezone))
    day.value = index<0 ? Math.max(0,data.trend.length-1) : index
  } catch (e: any) {
    if (id === reportId) reportError.value = e?.message || '加载失败'
  } finally {
    if (id === reportId) reportLoading.value = false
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
    surveyData.value = null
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

let disposed=false
onUnmounted(()=>{disposed=true})
onMounted(() => {
  switchTab(route.query.tab === 'report' ? 'report' : 'survey')
  if(!catOwner.value)void auth.authedRequest<{id:number}>('/user/profile').then(user=>{
    if(!disposed && auth.accessToken)return connectCat(user.id,auth.authedRequest)
  }).catch(()=>{})
})
</script>

<template>
  <div class="page planner fatigue">
    <header class="page-header">
      <button class="back-button" type="button" @click="$router.back()">‹ 返回</button>
      <h1>{{ tab === 'report' ? '疲劳报告' : '疲劳度' }}</h1>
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
        <template v-if="existingSurvey && !editing">
          <h2>{{ surveyData.localDate }} · 已提交</h2>
          <p class="card-detail">疲劳评分 {{ existingSurvey.score }} / 100 · 完成负载快照 {{ existingSurvey.completedLoadSnapshot }}</p>
          <p v-if="existingSurvey.externalFactorLevel > 0" class="card-detail">
            额外因素：{{ existingSurvey.externalFactorTagList?.join('、') || '未标记' }}
          </p>
          <button v-if="canEdit" class="primary-button" @click="editing = true">修改感受</button>
        </template>

        <p v-else-if="!canEdit">今日调查已关闭</p>
        <template v-else>
          <div class="survey-preview">
            <div>
              <h2>{{ editing ? '修改感受' : '今天感觉怎么样？' }}</h2>
              <small>{{ surveyData.localDate }}<template v-if="existingSurvey"> · 原评分 {{ existingSurvey.score }}</template></small>
            </div>
            <DaiCat :pose="surveyPose(form.score)" />
          </div>
          <label class="field">
            <span>疲劳评分：{{ form.score }} / 100 — {{ scoreLabel }}</span>
            <input v-model.number="form.score" type="range" min="0" max="100" step="1" :disabled="submitting" class="score-slider" />
          </label>

          <fieldset :disabled="submitting" class="factor-group">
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

          <fieldset v-if="form.externalFactorLevel > 0" :disabled="submitting" class="factor-group">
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

          <button class="primary-button" type="button" :disabled="submitting" @click="submitSurvey">
            {{ submitting ? '保存中…' : editing ? '保存修改' : '提交调查' }}
          </button>
          <button v-if="editing" type="button" class="ghost-button" :disabled="submitting" @click="cancelEdit">取消修改</button>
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
      <PlanningAssistant report :request="auth.authedRequest" @updated="loadReport"/>
      <RecoveryPanel :report="report" :request="auth.authedRequest" @updated="loadReport"/>
        <section class="overview">
          <small>{{ report.dateFrom }} 至 {{ report.dateTo }}</small>
          <div class="metrics">
            <div>个人完成率<strong>{{ report.summary.personalCompletionRate == null ? '—' : Math.round(report.summary.personalCompletionRate * 100) + '%' }}</strong></div>
            <div>平均预测分<strong>{{ report.summary.predictedScoreAvg == null ? '—' : Math.round(report.summary.predictedScoreAvg) }}</strong></div>
            <div>平均自评分<strong>{{ report.summary.surveyScoreAvg == null ? '—' : Math.round(report.summary.surveyScoreAvg) }}</strong></div>
          </div>
        </section>
        <section class="card chart">
          <h2>每日完成负载</h2>
          <template v-if="selected">
            <p class="legend">个人 <span>团队</span> · 点选日期查看明细</p>
            <div class="bars" ref="bars">
              <button v-for="(t,i) in report.trend" :key="t.localDate" :aria-pressed="i===day" :aria-label="t.localDate+' 完成负载 '+t.totalCompletedLoad" @click="day=i">
                <span class="column">
                  <i class="team" :style="{height: t.teamCompletedLoad/trendMax*100+'%'}"/>
                  <i :style="{height: t.completedLoad/trendMax*100+'%'}"/>
                </span>
                {{ t.localDate.slice(5).replace('-','/') }}
              </button>
            </div>
            <div class="breakdown" aria-live="polite">
              <b>{{ selected.localDate }} · 完成负载 {{ selected.totalCompletedLoad }}</b>
              <span>个人 {{ selected.completedLoad }}　团队 {{ selected.teamCompletedLoad }}</span>
              <span>预计负载 {{ selected.predictedScore }}　自评 {{ selected.surveyScore ?? '未记录' }}</span>
            </div>
          </template>
          <p v-else class="card-detail">这段时间暂无负载记录</p>
        </section>
        <section class="card totals">
          <h2>本期完成负载</h2>
          <div class="metrics">
            <div>个人<strong>{{ report.summary.personalCompletedLoad }}</strong></div>
            <div>团队<strong>{{ report.summary.teamCompletedLoad }}</strong></div>
            <div>合计<strong>{{ report.summary.totalCompletedLoad }}</strong></div>
          </div>
          <p v-if="report.summary.peakDay" class="card-detail">峰值日 {{ report.summary.peakDay }} · 负载 {{ report.summary.peakDayLoad }}</p>
        </section>
        <p v-if="report.disclaimer" class="card-detail">{{ report.disclaimer }}</p>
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

<style scoped>
.survey-preview {display:flex;align-items:center;justify-content:space-between;padding:8px 14px;background:var(--mist);border-radius:16px;margin-bottom:12px}
.survey-preview svg {width:34%;max-width:110px}
.survey-preview small {color:var(--text-secondary)}
.factor-group {min-width:0}
.factor-group .chip-button {min-height:44px}
.survey-card .ghost-button {margin-top:6px}
.fatigue .card {border-radius:20px}
.fatigue>.chip-row {padding:4px;background:var(--card);border-radius:16px}
.fatigue>.chip-row button {flex:1;min-height:44px;padding:0 4px;border:none;border-radius:12px}
.overview {background:linear-gradient(120deg,#145d55,#288777);color:white;border-radius:20px;padding:18px}
.metrics {display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:6px;font-size:13px;margin-top:14px}
.metrics strong {display:block;font-size:24px;margin-top:6px;overflow-wrap:anywhere}
.totals strong {color:var(--brand-strong);font-size:19px}
.bars {display:flex;overflow:auto;padding:12px 0;scroll-snap-type:x proximity}
.bars button {flex:1 0 44px;display:grid;justify-items:center;gap:8px;padding:8px 0;border:none;background:none;font-size:12px;color:var(--text-secondary);border-radius:12px;scroll-snap-align:center}
.bars [aria-pressed=true] {background:var(--mist);color:var(--brand-strong);font-weight:700}
.column {display:flex;flex-direction:column;justify-content:flex-end;width:16px;height:105px;background:var(--surface);border-radius:8px;overflow:hidden}
.column i,.legend:before {background:var(--brand)}
.column .team,.legend span:before {background:#eda955}
.legend {font-size:12px;color:var(--text-secondary);margin:0}
.legend:before,.legend span:before {content:"";display:inline-block;width:9px;height:9px;border-radius:50%;margin:0 4px}
.breakdown {display:grid;gap:6px;font-size:14px;border-radius:14px;padding:14px;background:var(--surface)}
.breakdown span {color:var(--text-secondary)}
</style>
