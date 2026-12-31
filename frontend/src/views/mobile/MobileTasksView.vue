<template>
  <div>
    <div class="queue" v-if="queue > 0">
      <span>有 {{ queue }} 條離線施工單待同步</span>
      <el-button size="small" type="primary" :loading="syncing" @click="onFlush">立即同步</el-button>
    </div>

    <div class="toolbar">
      <h3>我的任務</h3>
      <el-button size="small" :loading="loading" @click="load">重新整理</el-button>
    </div>

    <el-empty v-if="!loading && tasks.length === 0" description="目前沒有可填寫的施工任務" />

    <div v-for="task in tasks" :key="task.assignmentId" class="card">
      <div class="row">
        <span class="order">{{ task.orderNo }}</span>
        <el-tag size="small" :type="statusType(task.reviewStatus)">
          {{ statusLabel(task.reviewStatus) }}
        </el-tag>
      </div>
      <div class="line">日期：{{ task.workDate }} {{ task.timeFrom || '' }} - {{ task.timeTo || '' }}</div>
      <div class="line">客戶：{{ task.customerName }}</div>
      <div class="line">地盤：{{ task.siteName }}</div>
      <div class="line">泵車：{{ task.pumpNo }}</div>
      <div class="actions">
        <router-link
          :to="{
            path: `/m/worksheet/${task.assignmentId}`,
            query: { orderId: task.orderId, worksheetId: task.worksheetId || undefined }
          }"
        >
          <el-button size="small" type="primary">
            {{ task.worksheetId ? '查看 / 補充' : '填寫施工單' }}
          </el-button>
        </router-link>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { fetchMyTasks, messageOf, type MobileTaskView } from '@/api/m4'
import { flushQueue, queueSize } from '@/utils/offlineQueue'

const tasks = ref<MobileTaskView[]>([])
const loading = ref(false)
const syncing = ref(false)
const queue = ref(queueSize())

onMounted(load)

async function load(): Promise<void> {
  loading.value = true
  queue.value = queueSize()
  try {
    tasks.value = await fetchMyTasks()
  } catch (error) {
    ElMessage.error(messageOf(error))
  } finally {
    loading.value = false
  }
}

async function onFlush(): Promise<void> {
  syncing.value = true
  try {
    const flushed = await flushQueue()
    queue.value = queueSize()
    ElMessage.success(`已同步 ${flushed} 條施工單`)
    await load()
  } catch (error) {
    ElMessage.error(messageOf(error))
  } finally {
    syncing.value = false
  }
}

function statusLabel(status?: string | null): string {
  switch (status) {
    case 'DRAFT':
      return '草稿'
    case 'PENDING':
      return '待審核'
    case 'APPROVED':
      return '已審核'
    case 'REJECTED':
      return '已駁回'
    default:
      return '未填寫'
  }
}

function statusType(status?: string | null): 'success' | 'warning' | 'danger' | 'info' {
  if (status === 'APPROVED') {
    return 'success'
  }
  if (status === 'PENDING') {
    return 'warning'
  }
  if (status === 'REJECTED') {
    return 'danger'
  }
  return 'info'
}
</script>

<style scoped>
.queue {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  margin-bottom: 12px;
  background: #fef3c7;
  border-radius: 8px;
  font-size: 13px;
}

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.card {
  margin-top: 12px;
  padding: 12px;
  background: #fff;
  border-radius: 10px;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.08);
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.order {
  font-weight: 600;
}

.line {
  margin-top: 6px;
  font-size: 13px;
  color: #4b5563;
}

.actions {
  margin-top: 10px;
  text-align: right;
}
</style>
