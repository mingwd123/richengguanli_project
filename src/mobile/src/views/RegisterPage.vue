<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import AuthBrand from '@/components/AuthBrand.vue'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const router = useRouter()

const defaultTimezone = Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Shanghai'

const form = reactive({ email: '', code: '', nickname: '', phone: '', password: '', confirmPassword: '' })
const registrationEnabled = ref(true)
const sendingCode = ref(false)
const countdown = ref(0)
const visible = ref(false)
const submitting = ref(false)
const errorMessage = ref('')
let countdownTimer: ReturnType<typeof setInterval> | null = null

onMounted(async () => {
  try {
    const status = await auth.fetchRegistrationStatus()
    registrationEnabled.value = status.registrationEnabled
  } catch {
    // 状态查询失败时保持可填写，提交时由后端拦截。
  }
})

function startCountdown(seconds: number) {
  countdown.value = seconds
  if (countdownTimer) clearInterval(countdownTimer)
  countdownTimer = setInterval(() => {
    countdown.value -= 1
    if (countdown.value <= 0 && countdownTimer) clearInterval(countdownTimer)
  }, 1000)
}

async function sendCode() {
  errorMessage.value = ''
  if (!form.email.trim()) {
    errorMessage.value = '请先输入邮箱'
    return
  }
  sendingCode.value = true
  try {
    const result = await auth.sendEmailCode({ email: form.email.trim(), purpose: 'register' })
    startCountdown(result.countdown || 60)
  } catch (error: any) {
    errorMessage.value = error?.message || '验证码发送失败'
  } finally {
    sendingCode.value = false
  }
}

async function submit() {
  errorMessage.value = ''
  if (!registrationEnabled.value) return
  if (!form.email.trim() || !form.code.trim() || !form.password) {
    errorMessage.value = '请填写邮箱、验证码和密码'
    return
  }
  if (form.password !== form.confirmPassword) {
    errorMessage.value = '两次输入的密码不一致'
    return
  }
  submitting.value = true
  try {
    await auth.register({
      email: form.email.trim(),
      code: form.code.trim(),
      password: form.password,
      phone: form.phone.trim() || undefined,
      nickname: form.nickname.trim() || undefined,
      timezone: defaultTimezone,
    })
    await router.replace('/')
  } catch (error: any) {
    errorMessage.value = error?.message || '注册失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <AuthBrand register />

    <p v-if="!registrationEnabled" class="form-error" role="alert">当前暂未开放注册，请联系管理员</p>

    <form v-else class="auth-card" @submit.prevent="submit">
      <label class="field">
        <span>邮箱</span>
        <input v-model="form.email" type="email" autocomplete="email" placeholder="name@example.com" />
      </label>
      <label class="field">
        <span>验证码</span>
        <div class="code-row">
          <input v-model="form.code" type="text" inputmode="numeric" placeholder="邮箱验证码" />
          <button class="ghost-button" type="button" :disabled="sendingCode || countdown > 0" @click="sendCode">
            {{ countdown > 0 ? `${countdown}s` : sendingCode ? '发送中…' : '发送验证码' }}
          </button>
        </div>
      </label>
      <label class="field">
        <span>昵称（可选）</span>
        <input v-model="form.nickname" type="text" autocomplete="nickname" placeholder="怎么称呼你" />
      </label>
      <label class="field">
        <span class="password-label">密码<button type="button" :aria-pressed="visible" @click.prevent="visible = !visible">{{ visible ? '隐藏密码' : '显示密码' }}</button></span>
        <input v-model="form.password" :type="visible ? 'text' : 'password'" autocomplete="new-password" placeholder="至少 8 位" />
      </label>
      <label class="field">
        <span>确认密码</span>
        <input v-model="form.confirmPassword" :type="visible ? 'text' : 'password'" autocomplete="new-password" placeholder="再次输入密码" />
      </label>

      <p v-if="errorMessage" class="form-error" role="alert">{{ errorMessage }}</p>

      <button class="primary-button" type="submit" :disabled="submitting">
        {{ submitting ? '注册中…' : '注册并登录' }}
      </button>

      <nav class="auth-links">
        <router-link to="/login">已有账号，去登录</router-link>
      </nav>
    </form>
  </div>
</template>
