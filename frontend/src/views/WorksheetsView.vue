<template>
  <section class="page">
    <header class="page-header">
      <div>
        <h2>施工單</h2>
        <p class="hint">工人手機填寫 → Operation 負責人審核（AP-7）→ 審核通過鎖定；重開僅管理者。</p>
      </div>
      <div class="filters">
        <el-select v-model="status" placeholder="全部狀態" clearable style="width: 140px" @change="load">
          <el-option label="草稿" value="DRAFT" />
          <el-option label="待審核" value="PENDING" />
          <el-option label="已審核" value="APPROVED" />
          <el-option label="已駁回" value="REJECTED" />
        </el-select>
        <el-button :loading="loading" @click="load">重新整理</el-button>
      </div>
    </header>

    <el-alert v-if="error" type="error" :closable="false" :title="error" />

    <el-table :data="items" stripe @row-click="openDetail">
      <el-table-column prop="sheetNo" label="施工單號" width="150" />
      <el-table-column prop="orderNo" label="訂單" width="140" />
      <el-table-column prop="customerName" label="客戶" width="160" />
      <el-table-column prop="siteName" label="地盤" width="160" />
      <el-table-column label="工時" width="140">
        <template #default="{ row }">
          {{ row.workHours }}h + {{ row.overtimeHours }}h 加班
          <el-tag v-if="row.adjusted" size="small" type="warning">已修正</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="reviewStatus" label="狀態" width="110" />
      <el-table-column prop="submittedAt" label="提交時間" width="180" />
      <el-table-column label="操作" width="240">
        <template #default="{ row }">
          <el-button
            v-if="row.reviewStatus === 'PENDING' && canApprove"
            size="small"
            type="primary"
            @click.stop="onApprove(row)"
          >
            通過
          </el-button>
          <el-button
            v-if="row.reviewStatus === 'PENDING' && canApprove"
            size="small"
            type="danger"
            @click.stop="onReject(row)"
          >
            駁回
          </el-button>
          <el-button
            v-if="row.reviewStatus === 'APPROVED' && canReopen"
            size="small"
            @click.stop="onReopen(row)"
          >
            重開
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="detailVisible" title="施工單詳情" width="760px">
      <template v-if="current">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="施工單號">{{ current.sheetNo }}</el-descriptions-item>
          <el-descriptions-item label="訂單">{{ current.orderNo }}</el-descriptions-item>
          <el-descriptions-item label="泵機型號">{{ current.pumpModelActual }}</el-descriptions-item>
          <el-descriptions-item label="泵車">{{ current.pumpNo }}</el-descriptions-item>
          <el-descriptions-item label="工時">
            {{ current.workHours }}h + {{ current.overtimeHours }}h
          </el-descriptions-item>
          <el-descriptions-item label="人工修正">
            {{ current.adjusted ? current.adjustReason || '是' : '否' }}
          </el-descriptions-item>
          <el-descriptions-item label="狀態">{{ current.reviewStatus }}</el-descriptions-item>
          <el-descriptions-item label="駁回原因">{{ current.rejectReason || '-' }}</el-descriptions-item>
        </el-descriptions>

        <h4>材料明細</h4>
        <el-table :data="current.materials" size="small">
          <el-table-column prop="code" label="編號" width="110" />
          <el-table-column prop="name" label="材料" />
          <el-table-column prop="qty" label="數量" width="90" />
          <el-table-column prop="unit" label="單位" width="80" />
          <el-table-column prop="unitPrice" label="單價" width="110" />
          <el-table-column prop="amount" label="金額" width="110" />
        </el-table>

        <h4>施工照片</h4>
        <div class="photos">
          <img v-for="photo in photoUrls" :key="photo" :src="photo" class="photo" />
          <span v-if="photoUrls.length === 0" class="hint">沒有照片</span>
        </div>
      </template>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  fetchFileObjectUrl,
  fetchWorksheets,
  messageOf,
  reopenWorksheet,
  reviewWorksheet,
  type WorksheetView
} from '@/api/m4'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const items = ref<WorksheetView[]>([])
const status = ref('')
const loading = ref(false)
const error = ref('')
const detailVisible = ref(false)
const current = ref<WorksheetView | null>(null)
const photoUrls = ref<string[]>([])

const canApprove = computed(() => auth.hasPermission('worksheet:approve'))
const canReopen = computed(() => auth.hasPermission('worksheet:reopen'))

onMounted(load)

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const result = await fetchWorksheets({ status: status.value || undefined, pageSize: 50 })
    items.value = result.items
  } catch (e) {
    error.value = messageOf(e)
  } finally {
    loading.value = false
  }
}

async function openDetail(row: WorksheetView): Promise<void> {
  current.value = row
  detailVisible.value = true
  photoUrls.value = []
  for (const photo of row.photos) {
    try {
      photoUrls.value.push(await fetchFileObjectUrl(photo.id))
    } catch {
      // 单张读取失败不阻断详情
    }
  }
}

async function onApprove(row: WorksheetView): Promise<void> {
  try {
    await reviewWorksheet(row.id, 'APPROVED')
    ElMessage.success('已通過')
    await load()
  } catch (e) {
    ElMessage.error(messageOf(e))
  }
}

async function onReject(row: WorksheetView): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('請填寫駁回原因與建議調整項', '駁回施工單', {
      inputType: 'textarea',
      confirmButtonText: '確認駁回',
      cancelButtonText: '取消'
    })
    await reviewWorksheet(row.id, 'REJECTED', value)
    ElMessage.success('已駁回')
    await load()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      ElMessage.error(messageOf(e))
    }
  }
}

async function onReopen(row: WorksheetView): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('重開後版本遞增，舊審批記錄保留。請填寫原因', '重開施工單', {
      inputType: 'textarea',
      confirmButtonText: '確認重開',
      cancelButtonText: '取消'
    })
    await reopenWorksheet(row.id, value)
    ElMessage.success('已重開為草稿')
    await load()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      ElMessage.error(messageOf(e))
    }
  }
}
</script>

<style scoped>
.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 12px;
}

.filters {
  display: flex;
  gap: 8px;
}

.hint {
  margin: 4px 0 0;
  color: #6b7280;
  font-size: 12px;
}

.photos {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 8px;
}

.photo {
  width: 96px;
  height: 96px;
  object-fit: cover;
  border-radius: 6px;
}
</style>
