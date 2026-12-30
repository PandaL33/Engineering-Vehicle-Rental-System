<template>
  <el-result icon="warning" title="403 無權限" sub-title="你的角色未被授予此功能或數據範圍，若需開通請聯絡管理者。">
    <template #extra>
      <el-button type="primary" @click="router.push('/profile')">回到我的資料</el-button>
    </template>
  </el-result>
</template>

<script setup lang="ts">
import { useRouter } from 'vue-router'

const router = useRouter()
</script>
