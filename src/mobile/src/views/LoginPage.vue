<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AuthBrand from '@/components/AuthBrand.vue'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

const form = reactive({ account: '', password: '' })
const visible = ref(false)
const submitting = ref(false)
const errorMessage = ref('')

async function submit() {
  errorMessage.value = ''
  if (!form.account.trim() || !form.password) {
    errorMessage.value = '请输入账号和密码'
    return
  }
  submitting.value = true
  try {
    await auth.login({ account: form.account.trim(), password: form.password })
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    await router.replace(redirect)
  } catch (error: any) {
    errorMessage.value = error?.message || '登录失败，请稍后重试'
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="auth-page">
    <AuthBrand />

    <form class="auth-card" @submit.prevent="submit">
      <label class="field">
        <span>账号</span>
        <input v-model="form.account" type="text" autocomplete="username" placeholder="邮箱或账号" />
      </label>
      <label class="field">
        <span class="password-label">密码<button type="button" :aria-pressed="visible" @click.prevent="visible = !visible">{{ visible ? '隐藏密码' : '显示密码' }}</button></span>
        <input v-model="form.password" :type="visible ? 'text' : 'password'" autocomplete="current-password" placeholder="密码" />
      </label>

      <p v-if="errorMessage" class="form-error" role="alert">{{ errorMessage }}</p>

      <button class="primary-button" type="submit" :disabled="submitting">
        {{ submitting ? '登录中…' : '登录' }}
      </button>

      <nav class="auth-links">
        <router-link to="/forgot-password">忘记密码</router-link>
        <router-link to="/register">邮箱注册</router-link>
      </nav>
    </form>
  </div>
</template>
