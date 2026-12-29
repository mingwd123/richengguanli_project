<script setup lang="ts">
import PullRefresh from '@/components/PullRefresh.vue'
import { onMounted, ref } from 'vue'
import PlanTimeline from '@/components/PlanTimeline.vue'
import CommunityPage from '@web/views/CommunityPage.vue'
import { useCommunityClient } from '@web/stores/communityClient'
import { useCommunityStore } from '@web/stores/community'
import StateBlock from '@/components/StateBlock.vue'

const client = useCommunityClient()
const community = useCommunityStore()
const loading = ref(true)
const error = ref('')
async function load() {
  loading.value = true
  error.value = ''
  try { await Promise.all([client.loadProfile?.(), community.refresh()]) }
  catch (e) { error.value = e instanceof Error ? e.message : '无法加载个人资料' }
  finally { loading.value = false }
}
const feed=ref<InstanceType<typeof CommunityPage>>()
async function refreshFeed(){
  if(error.value)await load()
  else await feed.value?.refreshCurrent()
}
onMounted(load)
</script>

<template>
  <div class="page planner mobile-community">
    <PullRefresh :refresh="refreshFeed" :disabled="loading || feed?.composing"/>
    <header class="page-header">
      <h1>社区</h1>
      <RouterLink to="/notifications">通知中心 ›</RouterLink>
    </header>
    <StateBlock v-if="loading" kind="loading" />
    <StateBlock v-else-if="error" kind="error" :detail="error" @retry="load" />
    <CommunityPage ref="feed" v-else>
      <template #timeline="{items}"><PlanTimeline :items="items" /></template>
    </CommunityPage>
  </div>
</template>

<style>
.mobile-community .community {
  --surface:var(--card); --primary:var(--brand-strong);
  --primary-soft:color-mix(in srgb, var(--brand) 12%, var(--card));
  --surface-muted:color-mix(in srgb, var(--text) 4%, var(--card));
  --border-soft:var(--border); --muted:var(--text-secondary); --muted-strong:var(--text-secondary);
  font-size:15px;margin:0;--warning:#ac5915;
}
.mobile-community .community :is(input,select,textarea,button) {
  min-width:0; max-width:100%; border-radius:9px; border:1px solid var(--border);
  background:var(--card); color:var(--text); padding:8px 10px; min-height:44px; font:inherit;
}
.mobile-community .community input[type=checkbox] { min-height:16px; padding:0; margin:0 }
.mobile-community .community button.primary { background:#137969; border-color:transparent; color:white }
.mobile-community .community .plain-button { border:0; background:transparent; color:var(--brand-strong) }
.mobile-community .community .community-tabs button { border:none; padding:4px }
.mobile-community .community .community-tabs button.selected { color:var(--brand-strong); background:var(--primary-soft) }
.mobile-community .community button:disabled { opacity:.55 }
.mobile-community .community .community-card { padding:16px; border-radius:20px;gap:12px }
.mobile-community .community .hint { color:var(--text-secondary); font-size:13px }
.mobile-community .community .actions { gap:3px }
.mobile-community .community .actions button { font-size:12px; padding:5px; border:none }
.mobile-community .community :is(h2,p) { margin:0 }
.mobile-community a { color:var(--brand-strong); text-decoration:none }
[data-theme=dark] .mobile-community .community {--warning:#ffca8a}
.mobile-community .page-header a {display:grid;align-items:center;min-height:44px;font-size:14px}
.mobile-community .community-grid {display:flex;flex-direction:column;gap:12px}
.mobile-community :is(.community-side,.community-stream) {width:100%}
.mobile-community .community-side {border-radius:20px}
.mobile-community .community-side nav {display:flex;overflow-x:auto;padding:4px 8px;gap:4px}
.mobile-community .community .community-side nav button {flex:none;display:grid;justify-items:center;align-content:center;gap:5px;font-size:12px;min-height:56px;min-width:54px;padding:4px}
.mobile-community .community-side nav svg {color:var(--primary)}
.mobile-community .community-stream {gap:12px}
.mobile-community .community .community-stream>section:first-child {padding:8px 10px;gap:8px}
.mobile-community .community-tabs {flex:1;gap:4px}
.mobile-community .community .community-tabs button {flex:1;font-size:14px;white-space:nowrap}
.mobile-community .community-tabs strong {flex-basis:100%;font-size:13px;margin:6px}
.mobile-community .community .filters {display:grid;grid-template-columns:minmax(0,1fr) auto;gap:7px}
.mobile-community .community .filters :is(input,button,select) {font-size:13px;padding:5px;width:100%;background:var(--surface-muted)}
.mobile-community .community .filters .primary {background:var(--brand-strong);width:auto;padding-inline:14px}
.mobile-community .community .filters .row button {width:auto;overflow-wrap:anywhere}
.mobile-community .filters button svg {display:none}
.mobile-community .community .filters select {max-width:94px}
.mobile-community .community .meta {gap:6px;font-size:12px}
.mobile-community .community .avatar {width:32px;height:32px;border-radius:50%;color:var(--primary);background:var(--primary-soft)}
.mobile-community .meta .profile-link {max-width:55%;overflow:hidden;white-space:nowrap;text-overflow:ellipsis;font-size:14px}
.mobile-community .community .tag {padding:3px 7px;font-size:12px;background:var(--surface-muted);border-radius:8px}
.mobile-community .community .meta button.plain-button {padding:0 3px;font-size:12px;min-height:44px;color:var(--muted)}
.mobile-community .community .copy {line-height:1.8;font-size:15px}
.mobile-community .community .summary {background:var(--primary-soft);color:var(--primary);padding:10px 12px;border-radius:16px;font-size:13px}
.mobile-community .summary:has(+ .preview-list) {border-radius:16px 16px 0 0}
.mobile-community .community .summary button {font-size:13px;color:var(--primary);font-weight:600;padding-inline:8px}
.mobile-community .community .actions {display:grid;grid-template-columns:repeat(3,minmax(0,1fr));border-top:1px solid var(--border);padding-top:6px}
.mobile-community .community .actions button {font-size:13px;padding:2px;gap:3px}
.mobile-community .community .actions [aria-pressed=true] {background:var(--primary-soft);color:var(--primary)}
.mobile-community .community .discussion {padding-top:8px}
.mobile-community .community .comment {padding:10px;background:var(--surface-muted);border:0;border-radius:14px}
.mobile-community .community .plan-block {padding:12px;line-height:1.7;font-size:14px}
.mobile-community .community .plan-block .plan-row {display:grid;grid-template-columns:repeat(2,minmax(0,1fr));align-items:start}
.mobile-community .community .plan-block .plan-row .item {grid-column:1/-1;display:flex}
.mobile-community .community .plan-block [aria-live] {display:grid;gap:8px}
.mobile-community .community .plan-block input[type=checkbox] {height:20px;width:20px;accent-color:var(--primary)}
.mobile-community .community>form fieldset {grid-template-columns:minmax(0,1fr)}
.mobile-community .community>form fieldset> :is(input,textarea,select) {width:100%;background:var(--surface-muted);font-size:16px;line-height:1.6}
.mobile-community .community>form .plan-row {display:grid;grid-template-columns:repeat(2,minmax(0,1fr));background:var(--surface-muted);border:0;padding:12px;border-radius:14px}
.mobile-community .community>form .plan-row :is(.item-title,button) {grid-column:1/-1}
.mobile-community .community>form .plan-row :is(input,select) {width:100%;font-size:15px}
.mobile-community .community>form .row.end {padding-top:10px;border-top:1px solid var(--border)}
.mobile-community .community>form .row.end button {flex:auto}
.mobile-community .community-side nav {justify-content:space-between}
.mobile-community .community article>.meta {display:grid;grid-template-columns:32px minmax(0,1fr) auto auto;gap:2px 6px}
.mobile-community article>.meta .avatar {grid-row:1/3}
.mobile-community article>.meta .profile-link {grid-column:2;max-width:100%}
.mobile-community article>.meta .profile-link+span {grid-row:2;grid-column:2;overflow-wrap:anywhere}
.mobile-community article>.meta .aside {grid-row:1/3;grid-column:4}
.mobile-community article>.meta .tag {grid-column:3;grid-row:1}
.mobile-community article>.meta .featured {grid-row:2;grid-column:3}
.mobile-community .community .actions {grid-template-columns:1fr 1fr 1.55fr}
.mobile-community .square-banner {width:100%;box-sizing:border-box}
.mobile-community .community .community-tabs button {flex:none;font-size:13px;min-height:34px;padding:5px}
.mobile-community .community .topic-board .topic-list button {border:0;background:var(--primary-soft);color:var(--primary);font-size:13px;padding:4px 8px;min-height:32px;flex:none}
.mobile-community .community .meta .follow {font-size:12px;padding:3px 6px;min-height:28px}
.mobile-community .community article>.row.meta {display:flex;gap:6px;align-items:center}
.mobile-community .community article>.meta .tag {font-size:11px;line-height:1.6}
.mobile-community .community article>.meta .aside {font-size:12px;min-height:30px;padding:0}
.mobile-community .community .community-card .post-image.zoom {background:#051813de}
.mobile-community .community .photo-actions button {padding:4px;flex:1}
.mobile-community .community .kinds button {font-size:13px;padding:5px 9px;min-height:36px}
.mobile-community .community .kinds button[aria-pressed=true] {color:var(--primary);background:var(--primary-soft);border-color:currentColor}
.mobile-community .community .filters .row {display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1fr)}
.mobile-community .community .filters .row select {width:100%;max-width:none;min-height:36px}
.mobile-community .community .filters .row button {grid-column:1/-1}
.mobile-community .community .square-banner .row button {font-size:14px;min-height:38px}
.mobile-community .community .community-side nav button {min-height:48px}
</style>
