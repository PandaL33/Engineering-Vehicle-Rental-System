<template>
  <section class="page">
    <header class="page-header">
      <div>
        <h2>報價單</h2>
        <p class="hint">基於全部已審施工單生成；協議價命中會標記偏差；提交後走 AP-8 單審。</p>
      </div>
      <div class="filters">
        <el-input v-model="orderId" placeholder="訂單 ID" style="width: 300px" />
        <el-button type="primary" :loading="creating" @click="onCreate">生成報價</el-button>
        <el-button :loading="loading" @click="load">重新整理</el-button>
      </div>
    </header>

    <el-alert v-if="error" type="error" :closable="false" :title="error" />

    <el-table :data="items" stripe @row-click="openDetail">
      <el-table-column prop="quoteNo" label="報價單號" width="160" />
      <el-table-column prop="orderNo" label="訂單" width="140" />
      <el-table-column prop="customerName" label="客戶" width="160" />
      <el-table-column prop="subtotal" label="小計" width="120" />
      <el-table-column prop="total" label="合計" width="120" />
      <el-table-column label="偏差行" width="100">
        <template #default="{ row }">{{ deviationCount(row) }}</template>
      </el-table-column>
      <el-table-column prop="status" label="狀態" width="110" />
      <el-table-column label="操作" width="240">
        <template #default="{ row }">
          <el-button
            v-if="row.status === 'DRAFT'"
            size="small"
            type="primary"
            @click.stop="onSubmit(row)"
          >
            提交審核
          </el-button>
          <el-button
            v-if="row.status === 'PENDING' && canApprove"
            size="small"
            type="success"
            @click.stop="onReview(row, 'APPROVED')"
          >
            通過
          </el-button>
          <el-button
            v-if="row.status === 'PENDING' && canApprove"
            size="small"
            type="danger"
            @click.stop="onReview(row, 'REJECTED')"
          >
            駁回
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="detailVisible" title="報價明細" width="820px">
      <template v-if="current">
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item label="報價單號">{{ current.quoteNo }}</el-descriptions-item>
          <el-descriptions-item label="訂單">{{ current.orderNo }}</el-descriptions-item>
          <el-descriptions-item label="合計">{{ current.currency }} {{ current.total }}</el-descriptions-item>
        </el-descriptions>
        <el-table :data="current.lines" size="small" class="lines">
          <el-table-column prop="lineNo" label="#" width="50" />
          <el-table-column prop="itemType" label="項目" width="140" />
          <el-table-column prop="description" label="說明" />
          <el-table-column prop="qty" label="數量" width="90" />
          <el-table-column prop="unit" label="單位" width="70" />
          <el-table-column prop="unitPrice" label="單價" width="110" />
          <el-table-column prop="amount" label="金額" width="110" />
          <el-table-column label="偏差" width="80">
            <template #default="{ row }">
              <el-tag v-if="row.priceDeviationFlag" size="small" type="warning">協議價</el-tag>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createQuotation,
  fetchQuotations,
  messageOf,
  reviewQuotation,
  submitQuotation,
  type QuotationView
} from '@/api/m4'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const items = ref<QuotationView[]>([])
const orderId = ref('')
const loading = ref(false)
const creating = ref(false)
const error = ref('')
const detailVisible = ref(false)
const current = ref<QuotationView | null>(null)

const canApprove = computed(() => auth.hasPermission('quotation:approve'))

onMounted(load)

async function load(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const result = await fetchQuotations()
    items.value = result.items
  } catch (e) {
    error.value = messageOf(e)
  } finally {
    loading.value = false
  }
}

async function onCreate(): Promise<void> {
  if (!orderId.value.trim()) {
    ElMessage.warning('請填寫訂單 ID')
    return
  }
  creating.value = true
  try {
    const created = await createQuotation(orderId.value.trim())
    ElMessage.success(`已生成 ${created.quoteNo}`)
    orderId.value = ''
    await load()
  } catch (e) {
    ElMessage.error(messageOf(e))
  } finally {
    creating.value = false
  }
}

async function onSubmit(row: QuotationView): Promise<void> {
  try {
    await submitQuotation(row.id)
    ElMessage.success('已提交審核')
    await load()
  } catch (e) {
    ElMessage.error(messageOf(e))
  }
}

async function onReview(row: QuotationView, decision: 'APPROVED' | 'REJECTED'): Promise<void> {
  try {
    let note: string | undefined
    if (decision === 'REJECTED') {
      const { value } = await ElMessageBox.prompt('請填寫駁回原因', '駁回報價', {
        inputType: 'textarea',
        confirmButtonText: '確認駁回',
        cancelButtonText: '取消'
      })
      note = value
    }
    await reviewQuotation(row.id, decision, note)
    ElMessage.success(decision === 'APPROVED' ? '已通過' : '已駁回')
    await load()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      ElMessage.error(messageOf(e))
    }
  }
}

function openDetail(row: QuotationView): void {
  current.value = row
  detailVisible.value = true
}

function deviationCount(row: QuotationView): number {
  return row.lines.filter((line) => line.priceDeviationFlag).length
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

.lines {
  margin-top: 12px;
}
</style>
