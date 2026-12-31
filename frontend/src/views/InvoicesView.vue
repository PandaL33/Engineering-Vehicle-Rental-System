<template>
  <section class="page">
    <header class="page-header">
      <div>
        <h2>銷售訂單 / 發票</h2>
        <p class="hint">報價通過 → 銷售訂單（AP-9，金額差異必須為 0）→ 一鍵開票 → 銷售簽名 → AP-10 取號。</p>
      </div>
      <div class="filters">
        <el-input v-model="previewOrderId" placeholder="訂單 ID 對賬" style="width: 280px" />
        <el-button :loading="previewing" @click="onPreview">三層對賬</el-button>
        <el-button :loading="loading" @click="loadAll">重新整理</el-button>
      </div>
    </header>

    <el-alert v-if="error" type="error" :closable="false" :title="error" />
    <el-alert
      v-if="preview"
      :type="preview.consistent ? 'success' : 'error'"
      :closable="true"
      :title="`報價 ${preview.quotationTotal ?? '-'} / 銷售訂單 ${preview.salesOrderTotal ?? '-'} / 發票 ${preview.invoiceTotal ?? '-'}`"
      :description="preview.problems.join('；')"
    />

    <el-tabs v-model="tab">
      <el-tab-pane label="銷售訂單" name="so">
        <el-table :data="salesOrders" stripe>
          <el-table-column prop="soNo" label="單號" width="160" />
          <el-table-column prop="orderNo" label="訂單" width="140" />
          <el-table-column prop="quoteNo" label="來源報價" width="160" />
          <el-table-column prop="total" label="合計" width="120" />
          <el-table-column prop="status" label="狀態" width="110" />
          <el-table-column label="操作" width="260">
            <template #default="{ row }">
              <el-button v-if="row.status === 'DRAFT'" size="small" @click="onSubmitSo(row)">
                提交審核
              </el-button>
              <template v-if="row.status === 'PENDING' && canApproveSo">
                <el-button size="small" type="success" @click="onReviewSo(row, 'APPROVED')">通過</el-button>
                <el-button size="small" type="danger" @click="onReviewSo(row, 'REJECTED')">駁回</el-button>
              </template>
              <el-button
                v-if="row.status === 'APPROVED' && canCreateInvoice"
                size="small"
                type="primary"
                @click="onCreateInvoice(row)"
              >
                開票
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="發票" name="invoice">
        <el-table :data="invoices" stripe>
          <el-table-column prop="invoiceNo" label="發票號" width="170">
            <template #default="{ row }">{{ row.invoiceNo || '（待取號）' }}</template>
          </el-table-column>
          <el-table-column prop="orderNo" label="訂單" width="140" />
          <el-table-column prop="customerName" label="客戶" width="160" />
          <el-table-column prop="total" label="合計" width="120" />
          <el-table-column prop="status" label="狀態" width="130" />
          <el-table-column label="簽名版本" width="110">
            <template #default="{ row }">
              {{ row.signatures.length > 0 ? row.signatures[0].invoiceVersion : '未簽名' }}
            </template>
          </el-table-column>
          <el-table-column label="操作" width="300">
            <template #default="{ row }">
              <el-button v-if="row.status === 'DRAFT'" size="small" @click="onSign(row)">
                銷售簽名
              </el-button>
              <template v-if="row.status === 'PENDING_REVIEW' && canApproveInvoice">
                <el-button size="small" type="success" @click="onApproveInvoice(row)">審核通過</el-button>
                <el-button size="small" type="danger" @click="onRejectInvoice(row)">駁回</el-button>
              </template>
              <el-button
                v-if="(row.status === 'DRAFT' || row.status === 'ISSUED') && canVoid"
                size="small"
                type="warning"
                @click="onVoid(row)"
              >
                作廢
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  approveInvoice,
  createInvoice,
  fetchInvoices,
  fetchReconcilePreview,
  fetchSalesOrders,
  messageOf,
  reviewInvoice,
  reviewSalesOrder,
  signInvoice,
  submitSalesOrder,
  uploadPhoto,
  voidInvoice,
  type InvoiceView,
  type ReconcilePreview,
  type SalesOrderView
} from '@/api/m4'
import { compressPhoto } from '@/utils/image'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const tab = ref('so')
const salesOrders = ref<SalesOrderView[]>([])
const invoices = ref<InvoiceView[]>([])
const loading = ref(false)
const error = ref('')
const previewing = ref(false)
const previewOrderId = ref('')
const preview = ref<ReconcilePreview | null>(null)

const canApproveSo = computed(() => auth.hasPermission('finso:approve'))
const canCreateInvoice = computed(() => auth.hasPermission('invoice:create'))
const canApproveInvoice = computed(() => auth.hasPermission('invoice:approve'))
const canVoid = computed(() => auth.hasPermission('invoice:void'))

onMounted(loadAll)

async function loadAll(): Promise<void> {
  loading.value = true
  error.value = ''
  try {
    const [soResult, invoiceResult] = await Promise.all([fetchSalesOrders(), fetchInvoices()])
    salesOrders.value = soResult.items
    invoices.value = invoiceResult.items
  } catch (e) {
    error.value = messageOf(e)
  } finally {
    loading.value = false
  }
}

async function onPreview(): Promise<void> {
  if (!previewOrderId.value.trim()) {
    ElMessage.warning('請填寫訂單 ID')
    return
  }
  previewing.value = true
  try {
    preview.value = await fetchReconcilePreview(previewOrderId.value.trim())
  } catch (e) {
    ElMessage.error(messageOf(e))
  } finally {
    previewing.value = false
  }
}

async function onSubmitSo(row: SalesOrderView): Promise<void> {
  try {
    await submitSalesOrder(row.id)
    ElMessage.success('已提交審核')
    await loadAll()
  } catch (e) {
    ElMessage.error(messageOf(e))
  }
}

async function onReviewSo(row: SalesOrderView, decision: 'APPROVED' | 'REJECTED'): Promise<void> {
  try {
    let note: string | undefined
    if (decision === 'REJECTED') {
      const { value } = await ElMessageBox.prompt('請填寫駁回原因', '駁回銷售訂單', {
        inputType: 'textarea',
        confirmButtonText: '確認駁回',
        cancelButtonText: '取消'
      })
      note = value
    }
    await reviewSalesOrder(row.id, decision, note)
    ElMessage.success(decision === 'APPROVED' ? '已通過' : '已駁回')
    await loadAll()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      ElMessage.error(messageOf(e))
    }
  }
}

async function onCreateInvoice(row: SalesOrderView): Promise<void> {
  try {
    const invoice = await createInvoice(row.id)
    ElMessage.success('已開立發票草稿，請銷售簽名後提交審核')
    tab.value = 'invoice'
    await loadAll()
    preview.value = null
    previewOrderId.value = invoice.orderId
  } catch (e) {
    ElMessage.error(messageOf(e))
  }
}

async function onSign(row: InvoiceView): Promise<void> {
  const input = document.createElement('input')
  input.type = 'file'
  input.accept = 'image/*'
  input.onchange = async () => {
    const file = input.files?.[0]
    if (!file) {
      return
    }
    try {
      const compressed = await compressPhoto(file)
      const fileId = await uploadPhoto(compressed)
      await signInvoice(row.id, fileId)
      ElMessage.success('已簽名並提交財務審核')
      await loadAll()
    } catch (e) {
      ElMessage.error(messageOf(e))
    }
  }
  input.click()
}

async function onApproveInvoice(row: InvoiceView): Promise<void> {
  try {
    await approveInvoice(row.id)
    ElMessage.success('已審核通過並取號')
    await loadAll()
  } catch (e) {
    ElMessage.error(messageOf(e))
  }
}

async function onRejectInvoice(row: InvoiceView): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('請填寫駁回原因', '駁回發票', {
      inputType: 'textarea',
      confirmButtonText: '確認駁回',
      cancelButtonText: '取消'
    })
    const result = await reviewInvoice(row.id, 'REJECTED', value)
    if (result) {
      ElMessage.success('已駁回')
    }
    await loadAll()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      ElMessage.error(messageOf(e))
    }
  }
}

async function onVoid(row: InvoiceView): Promise<void> {
  try {
    const { value } = await ElMessageBox.prompt('作廢後保留原發票號，請填寫原因', '作廢發票', {
      inputType: 'textarea',
      confirmButtonText: '確認作廢',
      cancelButtonText: '取消'
    })
    await voidInvoice(row.id, value)
    ElMessage.success('已作廢（保留原號碼）')
    await loadAll()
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
</style>
