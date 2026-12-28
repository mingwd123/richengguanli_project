<script setup lang="ts">
defineProps<{ register?: boolean }>()
</script>
<template>
  <header class="auth-brand">
    <svg viewBox="0 0 390 175" preserveAspectRatio="xMidYMax slice" aria-hidden="true">
      <circle cx="298" cy="75" r="44" fill="#fff9d5" opacity=".38"/>
      <circle cx="298" cy="75" r="31" fill="#ffca79"/>
      <path fill="#9bcaba" d="M0 106Q60 69 114 108T278 91Q360 48 390 74V175H0Z"/>
      <path fill="#529f90" d="M0 135Q54 98 130 127T304 104Q370 68 390 89V175H0Z"/>
      <path fill="#21766d" d="M0 119Q30 105 130 144T324 125Q363 104 390 114V175H0Z"/>
      <path d="M-5 130Q64 127 140 149T312 137L399 106" stroke="#ffedba" stroke-width="2" stroke-dasharray="5 6" fill="none"/>
      <g fill="#fff3c9"><circle cx="65" cy="133" r="5"/><circle cx="197" cy="157" r="5"/><circle cx="312" cy="137" r="5"/></g>
      <path d="M217 58q6-3 11 3 2-7 8-7m8-13q6-2 8 3 3-6 8-6" fill="none" stroke="#487c73" stroke-width="2"/>
    </svg>
    <h1>{{ register ? '创建账号' : 'Dayliane' }}</h1>
    <p>{{ register ? '使用邮箱验证码注册' : '安排今天，也记得休息' }}</p>
  </header>
</template>
