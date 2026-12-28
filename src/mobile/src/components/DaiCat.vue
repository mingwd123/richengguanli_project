<script setup lang="ts">
import SharedCat from '@web/components/DaiCat.vue'
defineProps<{pose:number;reaction?:'pet'|'wave'|'write'|'celebrate';studying?:boolean}>()
</script>

<template>
  <SharedCat :pose="pose" :reaction="reaction" :studying="studying"/>
</template>
