<template>
  <div class="mobile">
    <header class="bar">
      <span class="title">{{ title }}</span>
      <router-link class="desktop" to="/worksheets">桌面版</router-link>
    </header>
    <main class="content">
      <router-view />
    </main>
    <nav class="tabs">
      <router-link to="/m/tasks" class="tab" :class="{ active: route.path.startsWith('/m/tasks') }">
        我的任務
      </router-link>
      <router-link
        to="/m/approvals"
        class="tab"
        :class="{ active: route.path.startsWith('/m/approvals') }"
      >
        待辦審批
      </router-link>
    </nav>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'

const route = useRoute()
const title = computed(() => (route.path.startsWith('/m/approvals') ? '待辦審批' : '施工單'))
</script>

<style scoped>
.mobile {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: #f5f6f8;
}

.bar {
  position: sticky;
  top: 0;
  z-index: 10;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px;
  background: #1f2d3d;
  color: #fff;
}

.title {
  font-size: 16px;
}

.desktop {
  color: #cbd5e1;
  font-size: 13px;
}

.content {
  flex: 1;
  padding: 12px;
  padding-bottom: 72px;
}

.tabs {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  background: #fff;
  border-top: 1px solid #e5e7eb;
}

.tab {
  flex: 1;
  text-align: center;
  padding: 14px 0;
  color: #4b5563;
  text-decoration: none;
  font-size: 14px;
}

.tab.active {
  color: #2563eb;
  font-weight: 600;
}
</style>
