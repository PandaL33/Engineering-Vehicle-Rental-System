<template>
  <el-container class="layout">
    <el-aside width="220px" class="aside">
      <div class="brand">工程車租賃</div>
      <el-menu :default-active="activePath" router>
        <el-menu-item v-for="menu in menus" :key="menu.path" :index="menu.path">
          {{ menu.label }}
        </el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <span class="who">
          {{ auth.user?.name }}（{{ auth.user?.deptName }} / {{ auth.user?.level }}）
        </span>
        <el-button text type="primary" @click="onSignOut">登出</el-button>
      </el-header>
      <el-main>
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const menus = computed(() => auth.user?.menus ?? [])
const activePath = computed(() => route.path)

async function onSignOut(): Promise<void> {
  await auth.signOut()
  await router.push('/login')
}
</script>

<style scoped>
.layout {
  min-height: 100vh;
}

.aside {
  background: #1f2d3d;
  color: #fff;
}

.brand {
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
  letter-spacing: 2px;
  color: #fff;
}

.aside :deep(.el-menu) {
  background: transparent;
  border-right: none;
}

.aside :deep(.el-menu-item) {
  color: #cbd5e1;
}

.aside :deep(.el-menu-item.is-active) {
  color: #fff;
  background: #2b3a4d;
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: #fff;
  border-bottom: 1px solid #e5e7eb;
}

.who {
  font-size: 14px;
  color: #4b5563;
}
</style>
