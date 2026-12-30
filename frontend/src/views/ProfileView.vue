<template>
  <div class="page-card">
    <h3>我的資料</h3>
    <el-descriptions v-if="auth.user" :column="2" border>
      <el-descriptions-item label="姓名">{{ auth.user.name }}</el-descriptions-item>
      <el-descriptions-item label="工號">{{ auth.user.employeeNo }}</el-descriptions-item>
      <el-descriptions-item label="部門">{{ auth.user.deptName }}（{{ auth.user.deptCode }}）</el-descriptions-item>
      <el-descriptions-item label="崗位">{{ auth.user.position || '—' }}</el-descriptions-item>
      <el-descriptions-item label="層級">{{ auth.user.level }}</el-descriptions-item>
      <el-descriptions-item label="手機">{{ auth.user.phone }}</el-descriptions-item>
    </el-descriptions>
    <h4>角色</h4>
    <el-tag v-for="role in auth.user?.roles ?? []" :key="role" class="tag">{{ role }}</el-tag>

    <h4>權限與數據範圍</h4>
    <el-table :data="auth.user?.permissions ?? []" size="small" border>
      <el-table-column prop="code" label="權限碼" width="200" />
      <el-table-column prop="scope" label="數據範圍" width="200" />
    </el-table>
  </div>
</template>

<script setup lang="ts">
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
</script>

<style scoped>
.tag {
  margin: 0 8px 8px 0;
}
</style>
