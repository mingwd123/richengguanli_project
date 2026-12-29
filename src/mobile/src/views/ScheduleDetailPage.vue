<script setup lang="ts">
import ExecutionPanel from '@web/components/ExecutionPanel.vue'
import { cachedExecution } from '@web/utils/execution'

import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { Schedule, UserProfile } from '@web/types'
import { describeRrule, timeTypeLabel, toDatetimeLocalInTimezone } from '@web/utils/helpers'
import { useAuthStore } from '@/stores/auth'
import { useCatStore } from '@/stores/cat'
import { useToast } from '@/stores/toast'
import StateBlock from '@/components/StateBlock.vue'
import ScheduleFiles from '@/components/ScheduleFiles.vue'
const offline=ref(false)
const route=useRoute(), router=useRouter(), auth=useAuthStore(), cat=useCatStore(), toast=useToast()
const item=ref<Schedule>()
const zone=ref('Asia/Shanghai')
const busy=ref(false), error=ref('')
const percent=ref(0), level=ref(3)
const back=()=>window.history.state?.back?router.back():router.replace('/schedule')
const stamp=(v?:string)=>v?toDatetimeLocalInTimezone(v,zone.value).replace('T',' '):'未指定'
const time=computed(()=>{
  const row=item.value
  if(!row)return ''
  if(row.timeType==='deadline_task')return stamp(row.deadlineTime)+' 截止'
  return stamp(row.startTime)+(row.endTime?' 至 '+stamp(row.endTime):'')
})
let revision=0
async function load(){
  const version=++revision
  offline.value=false
  error.value=''
  try{
    const [data,profile]=await Promise.all([
      auth.authedRequest<Schedule>('/schedules/'+route.params.id),
      auth.authedRequest<UserProfile>('/user/profile')
    ])
    if(version!==revision)return
    item.value=data
    zone.value=profile.timezone
    percent.value=Number(data.progressPercent||0)
    level.value=data.fatigueLevel||3
  }catch(e:any){if(version===revision){
    offline.value=e.code==='NETWORK_UNAVAILABLE'
    error.value=e.message||'无法加载日程'
  }}
}
watch(()=>route.params.id,()=>{item.value=undefined;void load()},{immediate:true})
async function act(action:'progress'|'complete'|'restore'|'uncomplete'){
  const row=item.value
  if(!row||busy.value)return
  if(action==='complete'&&row.sourceTeamTaskId&&!confirm('将同时完成关联的团队任务，确认继续？'))return
  busy.value=true
  try{
    await auth.authedRequest('/schedules/'+row.id+'/'+action,action==='progress'?
      {method:'POST',body:JSON.stringify({cumulativeProgress:percent.value,fatigueLevel:level.value})}:{method:'PUT'})
    if(action==='complete'||(action==='progress'&&percent.value===100))cat.note('/schedules/'+row.id)
    toast.success(action==='progress'?'进度已记录':action==='complete'?'日程已完成':'已恢复待办')
    await load()
  }catch(e:any){toast.error(e.message||'更新失败')}
  finally{busy.value=false}
}
</script>
<template>
  <div class="page detail">
    <header class="page-header">
      <button class="back-button" @click="back">‹ 返回</button>
      <h1>日程详情</h1>
      <button class="edit" :disabled="!item||busy" @click="router.push('/schedules/'+item?.id+'/edit')">编辑</button>
    </header>
    <template v-if="error">
      <StateBlock kind="error" :detail="error" @retry="load"/>
      <ExecutionPanel v-if="offline && cachedExecution(auth.executionOwner, 'schedule', Number(route.params.id))"
        :key="auth.executionOwner+'-offline-'+route.params.id" :owner="auth.executionOwner" kind="schedule"
        :target-id="Number(route.params.id)" :request="auth.authedRequest"/>
    </template>
    <StateBlock v-else-if="!item" kind="loading"/>
    <template v-else>
      <section class="card title">
        <div class="meta"><b>{{item.groupName||'个人日程'}} · {{timeTypeLabel(item.timeType)}}</b>
          <span>{{item.status==='pending'?'待办':item.status==='completed'?'已完成':'已取消'}}</span>
        </div>
        <h2>{{item.title}}</h2>
        <strong>{{time}}</strong>
        <p v-if="item.rrule">{{describeRrule(item.rrule)}}</p>
        <router-link v-if="item.sourceTeamTaskId" :to="'/tasks/'+item.sourceTeamTaskId">
          {{item.followTeamTime?'跟随团队时间':'个人排期'}} · {{item.sourceTeamTaskTitle||'查看团队任务'}} ›
        </router-link>
      </section>
      <section class="card">
        <dl>
          <dt>紧急程度</dt><dd>{{item.urgencyLabel || item.urgencyLevel+' 级'}}</dd>
          <dt>{{item.recoveryType?'恢复活动':'预计疲劳'}}</dt><dd>{{item.fatigueLabel || '按时长估算'}}</dd>
          <template v-if="item.expectedMinutes"><dt>预计投入</dt><dd>{{item.expectedMinutes}} 分钟</dd></template>
          <dt>提醒</dt><dd>{{item.pendingReminders?.map(r=>stamp(r.remindAt)).join('、') || (item.remindAt?stamp(item.remindAt):'暂无待提醒')}}</dd>
        </dl>
        <p v-if="item.description" class="description">{{item.description}}</p>
      </section>
      <ExecutionPanel v-if="auth.executionOwner" :key="auth.executionOwner+'-'+item.id" :owner="auth.executionOwner"
        kind="schedule" :target-id="item.id" :request="auth.authedRequest"/>
      <ScheduleFiles :key="item.id" :id="item.id" :recurring="!!item.seriesId" readonly/>
      <section v-if="item.progressTrackingEnabled" class="card form-card">
        <strong>累计进度 · {{item.progressPercent||0}}%</strong>
        <template v-if="item.status==='pending'">
          <label class="field">更新至 {{percent}}%<input v-model.number="percent" type="range" :min="Number(item.progressPercent||0)" max="100" step="1"></label>
          <label class="field">实际疲劳等级<select v-model="level"><option v-for="i in 5" :key="i" :value="i">{{i}} 级</option></select></label>
          <button class="primary-button" :disabled="busy" @click="act('progress')">提交进度</button>
        </template>
      </section>
      <div v-if="item.status==='pending'" class="buttons">
        <button v-if="!item.recoveryType" :disabled="busy" class="ghost-button" @click="router.push({path:'/',query:{focus:item.id}})">开始专注</button>
        <button v-if="!item.progressTrackingEnabled" class="primary-button" :disabled="busy" @click="act('complete')">{{item.sourceTeamTaskId?'同步完成团队任务':'完成日程'}}</button>
      </div>
      <button v-else-if="item.status==='cancelled'||(!item.sourceTeamTaskId&&!item.progressTrackingEnabled)" class="ghost-button" :disabled="busy" @click="act(item.status==='cancelled'?'restore':'uncomplete')">恢复待办</button>
    </template>
  </div>
</template>
<style scoped>
.detail {max-width:650px;margin:auto;overflow-wrap:anywhere}
.page-header,.meta,.buttons {display:flex;align-items:center;justify-content:space-between;gap:10px}
.page-header h1 {font-size:18px}
.edit {background:var(--mist);padding:10px 16px;border:0;border-radius:14px;color:var(--brand-strong);font-weight:600}
.card {border-radius:20px;padding:18px}
.title {background:linear-gradient(120deg,var(--mist),var(--card));padding-block:22px}
.meta,.title a {font-size:13px;color:var(--brand-strong);text-decoration:none}
.meta span {background:var(--card);padding:5px 12px;border-radius:14px}
.title h2 {margin:14px 0 10px;font-size:23px}
.title a {display:block;margin-top:16px}
.title strong {font-size:14px}
dl {display:grid;grid-template-columns:auto 1fr;gap:14px;margin:0;font-size:14px}
dt {color:var(--text-secondary)}
dd {text-align:right;margin:0}
.description {white-space:pre-wrap;line-height:1.65;font-size:15px;border-top:1px solid var(--border);padding-top:14px;margin-bottom:0}
.buttons button {flex:1}
input {accent-color:var(--brand)}
</style>
