<template>
  <el-result icon="info" title="404 頁面不存在" sub-title="請確認網址是否正確。">
    <template #extra>
      <el-button type="primary" @click="router.push('/profile')">回首頁</el-button>
    </template>
  </el-result>
</template>

<script setup lang="ts">
import { useRouter } from 'vue-router'

const router = useRouter()
</script>
