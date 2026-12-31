<template>
  <div>
    <div class="toolbar">
      <h3>待辦審批</h3>
      <el-button size="small" :loading="loading" @click="load">重新整理</el-button>
    </div>
    <el-empty v-if="!loading && items.length === 0" description="目前沒有待處理審批" />
    <div v-for="item in items" :key="item.id" class="card">
      <div class="row">
        <span class="order">{{ item.orderNo || item.orderId }}</span>
        <el-tag size="small" :type="item.overdue ? 'danger' : 'warning'">
          {{ item.nodeCode }}{{ item.overdue ? ' · 已超時' : '' }}
        </el-tag>
      </div>
      <div class="line">部門：{{ item.deptCode || '-' }} · 輪次 {{ item.roundNo }}</div>
      <div class="actions">
        <el-button size="small" type="primary" @click="onApprove(item)">通過</el-button>
        <el-button size="small" type="danger" @click="onReject(item)">駁回</el-button>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { approveTask, fetchInbox, rejectTask, type InboxItem } from '@/api/approvals'
import { messageOf } from '@/api/m4'

const items = ref<InboxItem[]>([])
const loading = ref(false)

onMounted(load)

async function load(): Promise<void> {
  loading.value = true
  try {
    items.value = await fetchInbox()
  } catch (error) {
    ElMessage.error(messageOf(error))
  } finally {
    loading.value = false
  }
}

async function onApprove(item: InboxItem): Promise<void> {
  try {
    await approveTask(item.id)
    ElMessage.success('已通過')
    await load()
  } catch (error) {
    ElMessage.error(messageOf(error))
  }
}

async function onReject(item: InboxItem): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('請填寫駁回原因與建議調整項', '駁回', {
      confirmButtonText: '確認駁回',
      cancelButtonText: '取消',
      inputType: 'textarea'
    })
    await rejectTask(item.id, value)
    ElMessage.success('已駁回')
    await load()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') {
      ElMessage.error(messageOf(error))
    }
  }
}
</script>

<style scoped>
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
