<template>
  <div>
    <div class="toolbar">
      <h3>我的待辦</h3>
      <el-button :loading="loading" @click="load">重新整理</el-button>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      title="會簽需四部門全部通過才推進；任一駁回則整輪退回 Operation。超時任務會被升級，需管理者或本部門負責人恢復後才能繼續審批。"
    />

    <el-table :data="items" v-loading="loading" style="margin-top: 12px">
      <el-table-column prop="orderNo" label="訂單號" min-width="150" />
      <el-table-column prop="nodeCode" label="節點" width="100" />
      <el-table-column prop="deptCode" label="部門" width="100" />
      <el-table-column prop="roundNo" label="輪次" width="80" />
      <el-table-column label="SLA" width="180">
        <template #default="{ row }">
          <span :class="{ overdue: row.overdue }">
            {{ row.slaDueAt ? formatTime(row.slaDueAt) : '—' }}{{ row.overdue ? '（已超時）' : '' }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="260">
        <template #default="{ row }">
          <el-button size="small" type="primary" @click="onApprove(row)">通過</el-button>
          <el-button size="small" type="danger" @click="openReject(row)">駁回</el-button>
          <el-button size="small" text @click="openInstance(row.instanceId)">詳情</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-empty v-if="!loading && items.length === 0" description="目前沒有待審任務" />

    <el-dialog v-model="rejectVisible" title="駁回（必填原因）" width="520px">
      <el-input v-model="rejectNote" type="textarea" :rows="4" placeholder="請說明原因與建議調整項" />
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="onReject">確認駁回</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="instanceVisible" title="審批詳情" size="560px">
      <template v-if="instance">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="訂單號">{{ instance.orderNo }}</el-descriptions-item>
          <el-descriptions-item label="節點">{{ instance.nodeCode }}</el-descriptions-item>
          <el-descriptions-item label="狀態">{{ instance.status }}</el-descriptions-item>
          <el-descriptions-item label="輪次">{{ instance.roundNo }}</el-descriptions-item>
          <el-descriptions-item label="進度">
            {{ instance.approved }} / {{ instance.expectedTaskCount }}
          </el-descriptions-item>
          <el-descriptions-item label="修復次數">{{ instance.repairCount }}</el-descriptions-item>
        </el-descriptions>
        <el-table :data="instance.tasks" size="small" style="margin-top: 12px">
          <el-table-column prop="deptCode" label="部門" width="90" />
          <el-table-column prop="status" label="狀態" width="110" />
          <el-table-column prop="decisionNote" label="意見" min-width="140" />
        </el-table>
        <div v-if="instance.status === 'ESCALATED'" class="resume">
          <el-alert type="warning" :closable="false" title="該會簽缺少部門任務，已升級管理者。" />
          <el-input v-model="resumeReason" placeholder="恢復原因（必填）" style="margin-top: 8px" />
          <el-button type="primary" :loading="submitting" style="margin-top: 8px" @click="onResume">
            恢復並重派
          </el-button>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  approveTask,
  fetchInbox,
  fetchInstance,
  rejectTask,
  resumeInstance,
  type InboxItem,
  type InstanceView
} from '@/api/approvals'
import { ApiFailure } from '@/api/http'

const items = ref<InboxItem[]>([])
const loading = ref(false)
const submitting = ref(false)
const rejectVisible = ref(false)
const rejectNote = ref('')
const rejectTarget = ref<InboxItem | null>(null)
const instanceVisible = ref(false)
const instance = ref<InstanceView | null>(null)
const resumeReason = ref('')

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

async function onApprove(row: InboxItem): Promise<void> {
  try {
    await ElMessageBox.confirm(`確認通過訂單 ${row.orderNo} 的 ${row.deptCode} 會簽？`, '通過', {
      type: 'warning'
    })
  } catch {
    return
  }
  submitting.value = true
  try {
    await approveTask(row.id)
    ElMessage.success('已記錄審批')
    await load()
  } catch (error) {
    // 409 BIZ_409_COUNTERSIGN_ESCALATED：审批已记录但实例被升级，提示后刷新
    ElMessage.warning(messageOf(error))
    await load()
  } finally {
    submitting.value = false
  }
}

function openReject(row: InboxItem): void {
  rejectTarget.value = row
  rejectNote.value = ''
  rejectVisible.value = true
}

async function onReject(): Promise<void> {
  if (!rejectTarget.value || !rejectNote.value.trim()) {
    ElMessage.warning('駁回必須填寫原因')
    return
  }
  submitting.value = true
  try {
    await rejectTask(rejectTarget.value.id, rejectNote.value.trim())
    ElMessage.success('已駁回，本輪會簽已退回')
    rejectVisible.value = false
    await load()
  } catch (error) {
    ElMessage.error(messageOf(error))
  } finally {
    submitting.value = false
  }
}

async function openInstance(id: string): Promise<void> {
  try {
    instance.value = await fetchInstance(id)
    resumeReason.value = ''
    instanceVisible.value = true
  } catch (error) {
    ElMessage.error(messageOf(error))
  }
}

async function onResume(): Promise<void> {
  if (!instance.value) {
    return
  }
  if (!resumeReason.value.trim()) {
    ElMessage.warning('恢復必須填寫原因')
    return
  }
  submitting.value = true
  try {
    instance.value = await resumeInstance(instance.value.id, resumeReason.value.trim())
    ElMessage.success('已恢復並重派失聯任務')
    await load()
  } catch (error) {
    ElMessage.error(messageOf(error))
  } finally {
    submitting.value = false
  }
}

function formatTime(value: string): string {
  return new Date(value).toLocaleString()
}

function messageOf(error: unknown): string {
  return error instanceof ApiFailure ? error.message : '操作失敗，請稍後重試'
}
</script>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.overdue {
  color: #dc2626;
  font-weight: 600;
}

.resume {
  margin-top: 16px;
}
</style>
