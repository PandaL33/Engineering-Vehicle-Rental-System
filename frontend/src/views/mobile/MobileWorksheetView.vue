<template>
  <div>
    <div class="toolbar">
      <h3>{{ worksheet ? worksheet.sheetNo : '填寫施工單' }}</h3>
      <el-tag v-if="worksheet" size="small" :type="statusType(worksheet.reviewStatus)">
        {{ worksheet.reviewStatus }}
      </el-tag>
    </div>

    <el-alert
      v-if="worksheet && worksheet.reviewStatus === 'REJECTED'"
      type="error"
      :closable="false"
      show-icon
      :title="`已駁回：${worksheet.rejectReason || ''}`"
    />
    <el-alert
      v-else-if="worksheet && worksheet.reviewStatus === 'PENDING'"
      type="warning"
      :closable="false"
      show-icon
      title="已提交，等待 Operation 負責人審核；審核通過後鎖定。"
    />

    <el-form label-position="top" class="form" :disabled="readOnly">
      <el-form-item label="實際泵機型號（必填）">
        <el-input v-model="pumpModel" placeholder="例如 46米泵車" />
      </el-form-item>
      <el-form-item label="進場時間">
        <el-input v-model="checkIn" type="datetime-local" />
      </el-form-item>
      <el-form-item label="出場時間">
        <el-input v-model="checkOut" type="datetime-local" />
      </el-form-item>
      <el-form-item label="工時（8h 台班，超出按 1.5 倍加班自動計算）">
        <el-input :model-value="hoursHint" disabled />
      </el-form-item>
      <el-switch v-model="manualAdjust" active-text="人工修正工時（需留痕）" />
      <template v-if="manualAdjust">
        <el-form-item label="正常工時">
          <el-input v-model.number="workHours" type="number" min="0" step="0.25" />
        </el-form-item>
        <el-form-item label="加班工時">
          <el-input v-model.number="overtimeHours" type="number" min="0" step="0.25" />
        </el-form-item>
        <el-form-item label="修正原因（必填）">
          <el-input v-model="adjustReason" placeholder="例如 現場等候 0.5h 已扣減" />
        </el-form-item>
      </template>

      <el-form-item label="材料用料">
        <div class="materials">
          <div v-for="(row, index) in materialRows" :key="index" class="material-row">
            <el-select v-model="row.materialId" placeholder="材料" class="grow">
              <el-option
                v-for="option in materials"
                :key="option.id"
                :label="`${option.name}（${option.unit}）`"
                :value="option.id"
              />
            </el-select>
            <el-input v-model.number="row.qty" type="number" min="0" step="1" class="qty" />
            <el-button text type="danger" @click="materialRows.splice(index, 1)">刪除</el-button>
          </div>
          <el-button size="small" @click="materialRows.push({ materialId: '', qty: 1 })">
            新增材料
          </el-button>
        </div>
      </el-form-item>

      <el-form-item label="施工照片（至少 1 張，自動壓縮並去除 EXIF）">
        <input type="file" accept="image/*" capture="environment" multiple @change="onPick" />
        <div class="photos">
          <img v-for="(photo, index) in photos" :key="index" :src="photo.preview" class="thumb" />
        </div>
        <div v-if="worksheet" class="line">已上傳 {{ worksheet.photos.length }} 張</div>
      </el-form-item>
    </el-form>

    <div class="actions">
      <el-button :loading="saving" :disabled="readOnly" @click="onSave">保存草稿</el-button>
      <el-button type="primary" :loading="submitting" :disabled="readOnly" @click="onSubmit">
        提交審核
      </el-button>
      <el-button v-if="worksheet && worksheet.reviewStatus === 'APPROVED'" @click="loadWorksheet">
        重新載入
      </el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  bindWorksheetPhotos,
  createWorksheet,
  fetchMaterials,
  fetchWorksheet,
  isOfflineError,
  messageOf,
  submitWorksheet,
  updateWorksheet,
  uploadPhoto,
  type MaterialOption,
  type WorksheetPayload,
  type WorksheetView
} from '@/api/m4'
import { blobToDataUrl, compressPhoto } from '@/utils/image'
import { enqueueWorksheet, queueSize } from '@/utils/offlineQueue'

interface PhotoItem {
  blob: Blob
  preview: string
}

const route = useRoute()
const router = useRouter()

const assignmentId = computed(() => String(route.params.assignmentId))
const orderId = computed(() => String(route.query.orderId || ''))
const worksheet = ref<WorksheetView | null>(null)
const materials = ref<MaterialOption[]>([])
const pumpModel = ref('')
const checkIn = ref('')
const checkOut = ref('')
const manualAdjust = ref(false)
const workHours = ref<number | null>(null)
const overtimeHours = ref<number | null>(null)
const adjustReason = ref('')
const materialRows = ref<{ materialId: string; qty: number }[]>([])
const photos = ref<PhotoItem[]>([])
const saving = ref(false)
const submitting = ref(false)

const readOnly = computed(() => {
  const status = worksheet.value?.reviewStatus
  return status === 'PENDING' || status === 'APPROVED'
})

const hoursHint = computed(() => {
  if (manualAdjust.value) {
    return `人工修正：${workHours.value ?? 0}h 正常 + ${overtimeHours.value ?? 0}h 加班`
  }
  return '依進出場時間自動計算'
})

onMounted(async () => {
  try {
    materials.value = await fetchMaterials()
  } catch {
    materials.value = []
  }
  const worksheetId = route.query.worksheetId
  if (typeof worksheetId === 'string' && worksheetId) {
    await loadWorksheet(worksheetId)
  }
})

async function loadWorksheet(id?: string): Promise<void> {
  const target = id || worksheet.value?.id
  if (!target) {
    return
  }
  try {
    worksheet.value = await fetchWorksheet(target)
    hydrate(worksheet.value)
  } catch (error) {
    ElMessage.error(messageOf(error))
  }
}

function hydrate(view: WorksheetView): void {
  pumpModel.value = view.pumpModelActual
  checkIn.value = toLocalInput(view.checkInAt)
  checkOut.value = toLocalInput(view.checkOutAt)
  manualAdjust.value = view.adjusted
  workHours.value = view.workHours
  overtimeHours.value = view.overtimeHours
  adjustReason.value = view.adjustReason || ''
  materialRows.value = view.materials.map((item) => ({
    materialId: item.materialId,
    qty: item.qty
  }))
}

function payload(): WorksheetPayload {
  return {
    orderId: orderId.value,
    assignmentId: assignmentId.value,
    pumpModelActual: pumpModel.value,
    checkInAt: toIso(checkIn.value),
    checkOutAt: toIso(checkOut.value),
    materials: materialRows.value.filter((row) => row.materialId && row.qty > 0)
  }
}

function adjustFields(): { workHours?: number; overtimeHours?: number; adjustReason?: string } {
  if (!manualAdjust.value) {
    return {}
  }
  return {
    workHours: workHours.value ?? undefined,
    overtimeHours: overtimeHours.value ?? undefined,
    adjustReason: adjustReason.value
  }
}

async function onPick(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files ?? [])
  for (const file of files) {
    const compressed = await compressPhoto(file)
    const preview = URL.createObjectURL(compressed)
    photos.value.push({ blob: compressed, preview })
  }
  input.value = ''
}

async function onSave(): Promise<void> {
  saving.value = true
  try {
    if (worksheet.value) {
      worksheet.value = await updateWorksheet(worksheet.value.id, {
        ...payload(),
        ...adjustFields()
      })
    } else {
      worksheet.value = await createWorksheet(payload(), crypto.randomUUID())
      await router.replace({
        path: `/m/worksheet/${assignmentId.value}`,
        query: { orderId: orderId.value, worksheetId: worksheet.value.id }
      })
    }
    await uploadPendingPhotos()
    ElMessage.success('已保存草稿')
  } catch (error) {
    if (isOfflineError(error) && !worksheet.value) {
      await queueOffline()
    } else {
      ElMessage.error(messageOf(error))
    }
  } finally {
    saving.value = false
  }
}

async function onSubmit(): Promise<void> {
  if (!pumpModel.value.trim()) {
    ElMessage.warning('請填寫實際泵機型號')
    return
  }
  if (photos.value.length === 0 && (worksheet.value?.photos.length ?? 0) === 0) {
    ElMessage.warning('至少需要 1 張施工照片')
    return
  }
  submitting.value = true
  try {
    if (!worksheet.value) {
      worksheet.value = await createWorksheet(payload(), crypto.randomUUID())
    } else if (!readOnly.value) {
      worksheet.value = await updateWorksheet(worksheet.value.id, {
        ...payload(),
        ...adjustFields()
      })
    }
    await uploadPendingPhotos()
    worksheet.value = await submitWorksheet(worksheet.value.id, crypto.randomUUID())
    ElMessage.success('已提交，等待 Operation 負責人審核')
    await router.replace({
      path: `/m/worksheet/${assignmentId.value}`,
      query: { orderId: orderId.value, worksheetId: worksheet.value.id }
    })
  } catch (error) {
    if (isOfflineError(error)) {
      await queueOffline()
    } else {
      ElMessage.error(messageOf(error))
    }
  } finally {
    submitting.value = false
  }
}

async function uploadPendingPhotos(): Promise<void> {
  if (!worksheet.value || photos.value.length === 0) {
    return
  }
  const ids: string[] = []
  for (const photo of photos.value) {
    ids.push(await uploadPhoto(photo.blob))
  }
  worksheet.value = await bindWorksheetPhotos(worksheet.value.id, ids)
  photos.value = []
}

async function queueOffline(): Promise<void> {
  const queuedPhotos = []
  for (const photo of photos.value.slice(0, 3)) {
    queuedPhotos.push({ type: 'image/jpeg', dataUrl: await blobToDataUrl(photo.blob) })
  }
  enqueueWorksheet({
    key: `${assignmentId.value}-${Date.now()}`,
    payload: payload(),
    photos: queuedPhotos,
    createRequestId: crypto.randomUUID(),
    submitRequestId: crypto.randomUUID()
  })
  ElMessage.warning(`目前離線：已加入待同步隊列（共 ${queueSize()} 條），連網後在「我的任務」同步`)
}

function toIso(value: string): string | null {
  if (!value) {
    return null
  }
  return new Date(value).toISOString()
}

function toLocalInput(value?: string | null): string {
  if (!value) {
    return ''
  }
  const date = new Date(value)
  const pad = (n: number): string => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(
    date.getMinutes()
  )}`
}

function statusType(status: string): 'success' | 'warning' | 'danger' | 'info' {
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
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.form {
  margin-top: 12px;
  padding: 12px;
  background: #fff;
  border-radius: 10px;
}

.materials {
  width: 100%;
}

.material-row {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 8px;
}

.grow {
  flex: 1;
}

.qty {
  width: 88px;
}

.photos {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 8px;
}

.thumb {
  width: 72px;
  height: 72px;
  object-fit: cover;
  border-radius: 6px;
}

.line {
  margin-top: 6px;
  font-size: 12px;
  color: #6b7280;
}

.actions {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 52px;
  display: flex;
  gap: 8px;
  justify-content: flex-end;
  padding: 8px 12px;
  background: #fff;
  border-top: 1px solid #e5e7eb;
}
</style>
