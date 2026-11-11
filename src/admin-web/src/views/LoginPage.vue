<script setup>
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Back, Hide, Lock, Monitor, Moon, Right, Sunny, User, View } from '@element-plus/icons-vue'
import { useAdminStore } from '../stores/admin'

const router = useRouter()
const store = useAdminStore()
const showPassword = ref(false)

// 管理端与用户端是两个独立应用（不同端口即不同源），这里只做入口跳转。
// 主机名统一归一到 127.0.0.1：localhost 与 127.0.0.1 是两个源，混用会让登录态对不上。
function resolveHost(hostname) {
  return hostname === 'localhost' ? '127.0.0.1' : hostname
}

const userAppUrl = computed(() => {
  const configured = String(import.meta.env.VITE_USER_BASE_URL || '').trim()
  if (configured) return `${configured.replace(/\/+$/, '')}/login`
  if (typeof window === 'undefined' || !window.location.hostname) return ''
  return `${window.location.protocol}//${resolveHost(window.location.hostname)}:5173/login`
})

async function handleLogin() {
  await store.login()
  if (store.token) {
    router.push('/')
  }
}
</script>

<template>
  <main class="login-page">
    <div class="admin-login-visual" aria-hidden="true"></div>
    <section class="admin-login-story">
      <div class="admin-login-brand"><span class="logo-mark">D</span><strong>Dayliane</strong></div>
      <div class="admin-login-copy">
        <span><el-icon><Monitor /></el-icon> Admin console</span>
        <h1>清晰掌握，<br />每一次系统运行。</h1>
        <p>集中处理用户、团队、日程和系统记录。</p>
      </div>
      <div class="admin-secure-signal"><span></span>安全访问通道</div>
    </section>
    <section class="login-panel">
      <div class="admin-login-panel-head">
        <span class="admin-login-icon"><Lock /></span>
        <div><p class="eyebrow">管理员登录</p><h2>进入管理控制台</h2></div>
      </div>
      <form class="login-form" autocomplete="off" @submit.prevent="handleLogin">
        <label>管理员账号<span class="admin-input"><el-icon><User /></el-icon><input v-model="store.loginForm.username" autocomplete="off" placeholder="请输入管理员账号" /></span></label>
        <label>密码<span class="admin-input"><el-icon><Lock /></el-icon><input v-model="store.loginForm.password" :type="showPassword ? 'text' : 'password'" autocomplete="new-password" placeholder="请输入密码" /><button type="button" :title="showPassword ? '隐藏密码' : '显示密码'" @click="showPassword = !showPassword"><el-icon><Hide v-if="showPassword" /><View v-else /></el-icon></button></span></label>
        <label class="admin-remember-toggle">
          <input v-model="store.rememberPassword" type="checkbox" @change="store.syncRememberedLogin()" />
          <span>记住密码</span>
        </label>
        <button class="primary admin-login-submit" :disabled="store.loading"><span>{{ store.loading ? '验证中...' : '登录后台' }}</span><el-icon><Right /></el-icon></button>
      </form>
      <p class="admin-login-note">仅限授权管理员访问</p>
      <div class="admin-login-footer">
        <a class="admin-back-link" :href="userAppUrl">
          <el-icon><Back /></el-icon>
          <span>返回用户端</span>
        </a>
        <button
          type="button"
          class="admin-theme-toggle"
          :title="store.theme === 'dark' ? '切换到日间模式' : '切换到夜间模式'"
          :aria-label="store.theme === 'dark' ? '切换到日间模式' : '切换到夜间模式'"
          @click="store.toggleTheme()"
        >
          <el-icon><Sunny v-if="store.theme === 'dark'" /><Moon v-else /></el-icon>
        </button>
      </div>
    </section>
    <div v-if="store.toast" class="toast">{{ store.toast }}</div>
  </main>
</template>
