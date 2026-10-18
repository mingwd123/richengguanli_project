<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const router = useRouter()

const form = reactive({ email: '', code: '', newPassword: '', confirmPassword: '' })
const sendingCode = ref(false)
const countdown = ref(0)
const submitting = ref(false)
const errorMessage = ref('')
const successMessage = ref('')
let countdownTimer: ReturnType<typeof setInterval> | null = null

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
    const result = await auth.sendEmailCode({ email: form.email.trim(), purpose: 'reset_password' })
    startCountdown(result.countdown || 60)
  } catch (error: any) {
    errorMessage.value = error?.message || '验证码发送失败'
  } finally {
    sendingCode.value = false
  }
}

async function submit() {
  errorMessage.value = ''
  successMessage.value = ''
  if (!form.email.trim() || !form.code.trim() || !form.newPassword) {
    errorMessage.value = '请填写邮箱、验证码和新密码'
    return
  }
  if (form.newPassword !== form.confirmPassword) {
    errorMessage.value = '两次输入的密码不一致'
    return
  }
  submitting.value = true
  try {
    await auth.resetPassword({ email: form.email.trim(), code: form.code.trim(), newPassword: form.newPassword })
    successMessage.value = '密码已重置，请使用新密码登录'
    setTimeout(() => router.replace('/login'), 1200)
  } catch (error: any) {
    errorMessage.value = error?.message || '重置失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <header class="auth-brand">
      <h1>忘记密码</h1>
      <p>通过邮箱验证码重置密码</p>
    </header>

    <form class="auth-card" @submit.prevent="submit">
      <label class="field">
        <span>邮箱</span>
        <input v-model="form.email" type="email" autocomplete="email" placeholder="注册时使用的邮箱" />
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
        <span>新密码</span>
        <input v-model="form.newPassword" type="password" autocomplete="new-password" placeholder="至少 8 位" />
      </label>
      <label class="field">
        <span>确认新密码</span>
        <input v-model="form.confirmPassword" type="password" autocomplete="new-password" placeholder="再次输入新密码" />
      </label>

      <p v-if="errorMessage" class="form-error" role="alert">{{ errorMessage }}</p>
      <p v-if="successMessage" class="form-success" role="status">{{ successMessage }}</p>

      <button class="primary-button" type="submit" :disabled="submitting">
        {{ submitting ? '提交中…' : '重置密码' }}
      </button>

      <nav class="auth-links">
        <router-link to="/login">返回登录</router-link>
      </nav>
    </form>
  </div>
</template>
