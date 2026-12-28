<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { petEnabled,petError,petBusy,petOptions,hiddenUntil,restorePet } from '../services/catPet'
import { useAppStore } from '@web/stores/app'
import { Cat, BellRing, History, Keyboard, Layers2, ListTodo, Pin, Power, Search, SunMoon, Timer, X } from 'lucide-vue-next'
import { useDesktopShell } from '../stores/desktopShell'
import { version } from '../../package.json'
import { useFocus } from '../stores/focus'

const shell = useDesktopShell()
const store = useAppStore()
const focus = useFocus()

const shortcutDraft = ref(shell.globalShortcut.value)
watch(shell.globalShortcut, value => {
  shortcutDraft.value = value
})

const searchShortcutDraft = ref(shell.searchShortcut.value)
watch(shell.searchShortcut, value => {
  searchShortcutDraft.value = value
})

const focusClock = computed(() => {
  const total = focus.remainingSec.value
  const m = Math.floor(total / 60)
  const s = total % 60
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
})

async function enableNotifications() {
  await shell.requestNotificationPermission()
}

async function applyShortcut() {
  await shell.setGlobalShortcut(shortcutDraft.value)
}

async function applySearchShortcut() {
  await shell.setSearchShortcut(searchShortcutDraft.value)
}
</script>

<template>
  <div v-if="shell.settingsOpen.value" class="desktop-preferences-backdrop" @click="shell.closeSettings"></div>
  <aside v-if="shell.settingsOpen.value" class="desktop-preferences" aria-label="桌面偏好">
    <header>
      <div>
        <p>Dayliane 桌面端 · v{{ version }}</p>
        <h2>桌面偏好</h2>
      </div>
      <button class="desktop-preference-close" title="关闭" aria-label="关闭" @click="shell.closeSettings"><X :size="16" /></button>
    </header>

    <section class="desktop-preference-row">
      <span class="desktop-preference-icon"><Pin :size="17" /></span>
      <div><strong>窗口置顶</strong><small>保持在其他窗口上方</small></div>
      <label class="desktop-switch">
        <input :checked="shell.alwaysOnTop.value" type="checkbox" @change="shell.setAlwaysOnTop(($event.target as HTMLInputElement).checked)" />
        <span></span>
      </label>
    </section>

    <section class="desktop-preference-row">
      <span class="desktop-preference-icon"><Power :size="17" /></span>
      <div><strong>开机自启动</strong><small>登录系统后后台待命</small></div>
      <label class="desktop-switch">
        <input :checked="shell.autostartEnabled.value" type="checkbox" :disabled="!shell.runningInTauri.value" @change="shell.setAutostart(($event.target as HTMLInputElement).checked)" />
        <span></span>
      </label>
    </section>

    <section class="desktop-preference-row">
      <span class="desktop-preference-icon"><Cat :size="17"/></span>
      <div><strong>桌面猫猫</strong><small>{{ petError || (!store.profile?'登录后可开启':'拖动小圆点移动，展开菜单可专注和休息') }}</small></div>
      <label class="desktop-switch">
        <input type="checkbox" v-model="petEnabled" aria-label="桌面猫猫" :disabled="!store.profile||!shell.runningInTauri.value||petBusy"/>
        <span></span>
      </label>
    </section>
    <section v-if="petEnabled" class="desktop-preference-slider pet-options">
      <button v-if="hiddenUntil" @click="restorePet">立即显示猫猫</button>
      <label>桌宠大小 · {{petOptions.percent}}% <input v-model.number="petOptions.percent" type="range" min="75" max="200" step="5"/></label>
      <label><input type="checkbox" v-model="petOptions.passthrough"/> 鼠标穿透 · 在这里取消可恢复互动</label>
      <label><input type="checkbox" v-model="petOptions.autoHide"/> 同屏应用全屏时自动隐藏</label>
      <label><input type="checkbox" v-model="petOptions.walk"/> 靠近桌面底部时偶尔散步</label>
    </section>
    <section class="desktop-preference-row">
      <span class="desktop-preference-icon"><ListTodo :size="17" /></span>
      <div><strong>悬浮迷你待办</strong><small>置顶小窗常驻显示今日待办</small></div>
      <label class="desktop-switch">
        <input :checked="shell.miniTodos.value" type="checkbox" :disabled="!shell.runningInTauri.value" @change="shell.setMiniTodos(($event.target as HTMLInputElement).checked)" />
        <span></span>
      </label>
    </section>

    <section class="desktop-preference-row">
      <span class="desktop-preference-icon"><SunMoon :size="17" /></span>
      <div><strong>跟随系统主题</strong><small>系统自动切换日间 / 夜间</small></div>
      <label class="desktop-switch">
        <input :checked="shell.followSystemTheme.value" type="checkbox" @change="shell.setFollowSystemTheme(($event.target as HTMLInputElement).checked)" />
        <span></span>
      </label>
    </section>

    <section class="desktop-preference-slider">
      <div class="desktop-preference-row compact">
        <span class="desktop-preference-icon"><Layers2 :size="17" /></span>
        <div><strong>界面透明度</strong><small>{{ shell.opacity.value }}%</small></div>
      </div>
      <input :value="shell.opacity.value" type="range" min="78" max="100" step="1" aria-label="界面透明度" @input="shell.setOpacity(Number(($event.target as HTMLInputElement).value))" />
    </section>

    <section class="desktop-preference-slider">
      <div class="desktop-preference-row compact">
        <span class="desktop-preference-icon"><Keyboard :size="17" /></span>
        <div><strong>快速录入快捷键</strong><small>后台唤起快捷时间轴</small></div>
      </div>
      <input
        v-model="shortcutDraft"
        class="desktop-shortcut-input"
        type="text"
        spellcheck="false"
        placeholder="Ctrl+Alt+Space"
        :disabled="!shell.runningInTauri.value"
        aria-label="快速录入快捷键"
        @keydown.enter.prevent="applyShortcut"
        @blur="applyShortcut"
      />
      <small v-if="shell.globalShortcutError.value" class="desktop-shortcut-error">{{ shell.globalShortcutError.value }}</small>
    </section>

    <section class="desktop-preference-slider">
      <div class="desktop-preference-row compact">
        <span class="desktop-preference-icon"><Search :size="17" /></span>
        <div><strong>搜索启动器快捷键</strong><small>全局唤起搜索（日程/任务/团队/通知/工单）</small></div>
      </div>
      <input
        v-model="searchShortcutDraft"
        class="desktop-shortcut-input"
        type="text"
        spellcheck="false"
        placeholder="Ctrl+Alt+K"
        :disabled="!shell.runningInTauri.value"
        aria-label="搜索启动器快捷键"
        @keydown.enter.prevent="applySearchShortcut"
        @blur="applySearchShortcut"
      />
      <small v-if="shell.searchShortcutError.value" class="desktop-shortcut-error">{{ shell.searchShortcutError.value }}</small>
    </section>

    <section class="desktop-preference-row">
      <span class="desktop-preference-icon coral"><BellRing :size="17" /></span>
      <div>
        <strong>原生通知</strong>
        <small>{{ shell.notificationPermission.value === 'granted' ? '已授权' : shell.notificationPermission.value === 'denied' ? '已拒绝' : shell.notificationPermission.value === 'unavailable' ? '仅原生应用可用' : '等待授权' }}</small>
      </div>
      <button v-if="shell.notificationPermission.value !== 'granted' && shell.runningInTauri.value" class="desktop-permission-button" @click="enableNotifications">授权</button>
      <label v-else-if="shell.notificationPermission.value === 'granted'" class="desktop-switch">
        <input :checked="shell.nativeNotificationsEnabled.value" type="checkbox" @change="shell.setNativeNotificationsEnabled(($event.target as HTMLInputElement).checked)" />
        <span></span>
      </label>
    </section>

    <section class="desktop-preference-slider">
      <div class="desktop-preference-row compact">
        <span class="desktop-preference-icon"><Timer :size="17" /></span>
        <div><strong>专注计时</strong><small>番茄钟，托盘可启动 / 暂停</small></div>
      </div>
      <div class="desktop-focus-settings">
        <label>专注
          <select :value="focus.workMinutes.value" @change="focus.setWorkMinutes(Number(($event.target as HTMLSelectElement).value))">
            <option :value="15">15 分钟</option>
            <option :value="25">25 分钟</option>
            <option :value="45">45 分钟</option>
            <option :value="60">60 分钟</option>
          </select>
        </label>
        <label>休息
          <select :value="focus.breakMinutes.value" @change="focus.setBreakMinutes(Number(($event.target as HTMLSelectElement).value))">
            <option :value="5">5 分钟</option>
            <option :value="10">10 分钟</option>
            <option :value="15">15 分钟</option>
          </select>
        </label>
      </div>
      <div class="desktop-preference-row compact focus-mute">
        <div><strong>专注时暂停提醒通知</strong><small>工作段期间不弹原生提醒</small></div>
        <label class="desktop-switch">
          <input aria-label="专注时暂停提醒通知" :checked="focus.suppressNotifications.value" type="checkbox" @change="focus.setSuppressNotifications(($event.target as HTMLInputElement).checked)" />
          <span></span>
        </label>
      </div>
      <div v-if="focus.running.value" class="desktop-focus-active">
        <span>{{ focus.phase.value === 'work' ? '专注中' : '休息中' }} {{ focusClock }}</span>
        <button type="button" class="desktop-permission-button" @click="focus.toggle()">{{ focus.paused.value ? '继续' : '暂停' }}</button>
        <button type="button" class="desktop-permission-button" @click="focus.stop()">结束</button>
      </div>
    </section>

    <section class="desktop-preference-slider">
      <div class="desktop-preference-row compact">
        <span class="desktop-preference-icon"><History :size="17" /></span>
        <div><strong>专注记录</strong><small>本地保存 · 今日 {{ focus.todayMinutes.value }} 分钟</small></div>
      </div>
      <p v-if="!focus.records.value.length" class="desktop-focus-empty">暂无专注记录</p>
      <ul v-else class="desktop-focus-records">
        <li v-for="(record, index) in focus.records.value.slice(0, 5)" :key="index">
          <span class="desktop-focus-record-title">{{ record.title }}</span>
          <span class="desktop-focus-record-meta">{{ record.actualMinutes }}/{{ record.plannedMinutes }} 分钟{{ record.finished ? '' : ' · 提前结束' }}</span>
        </li>
      </ul>
    </section>
  </aside>
</template>

<style scoped>
.pet-options{display:grid;gap:10px;padding:12px 4px;font-size:13px}
.pet-options label{display:flex;align-items:center;gap:8px}
.pet-options input{accent-color:#128772}
.pet-options input[type=range]{flex:1;min-width:0}
</style>
