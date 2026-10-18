<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const router = useRouter()

const form = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
const submitting = ref(false)
const errorMessage = ref('')
const successMessage = ref('')

async function submit() {
  errorMessage.value = ''
  successMessage.value = ''
  if (!form.oldPassword || !form.newPassword) {
    errorMessage.value = '请输入原密码和新密码'
    return
  }
  if (form.newPassword !== form.confirmPassword) {
    errorMessage.value = '两次输入的新密码不一致'
    return
  }
  submitting.value = true
  try {
    // 与 Web 端一致：PUT /user/password；改密成功后旧会话失效，回登录页。
    await auth.authedRequest('/user/password', {
      method: 'PUT',
      body: JSON.stringify({ oldPassword: form.oldPassword, newPassword: form.newPassword }),
    })
    successMessage.value = '密码已修改，请重新登录'
    await auth.logout()
    setTimeout(() => router.replace('/login'), 1200)
  } catch (error: any) {
    errorMessage.value = error?.message || '修改失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <header class="auth-brand">
      <h1>修改密码</h1>
      <p>修改成功后需要重新登录</p>
    </header>

    <form class="auth-card" @submit.prevent="submit">
      <label class="field">
        <span>原密码</span>
        <input v-model="form.oldPassword" type="password" autocomplete="current-password" placeholder="当前使用的密码" />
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
        {{ submitting ? '提交中…' : '确认修改' }}
      </button>

      <nav class="auth-links">
        <router-link to="/">返回首页</router-link>
      </nav>
    </form>
  </div>
</template>
