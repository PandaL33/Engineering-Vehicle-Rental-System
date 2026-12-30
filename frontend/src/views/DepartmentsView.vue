<template>
  <div class="page-card">
    <div class="filter-bar">
      <el-button type="primary" @click="openCreate">新增部門</el-button>
      <el-button @click="load">重新整理</el-button>
    </div>

    <el-table :data="tree" row-key="id" border default-expand-all>
      <el-table-column prop="code" label="代碼" width="140" />
      <el-table-column prop="name" label="名稱" width="180" />
      <el-table-column prop="nameEn" label="英文名" width="180" />
      <el-table-column prop="sort" label="排序" width="90" />
      <el-table-column label="狀態" width="100">
        <template #default="{ row }">
          <el-tag :type="row.isActive ? 'success' : 'info'">{{ row.isActive ? '啟用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="120">
        <template #default="{ row }">
          <el-button text type="primary" @click="openEdit(row)">編輯</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="editing ? '編輯部門' : '新增部門'" width="480px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="代碼" prop="code">
          <el-input v-model="form.code" :disabled="editing" placeholder="大寫字母開頭，例：OPS" />
        </el-form-item>
        <el-form-item label="名稱" prop="name">
          <el-input v-model="form.name" />
        </el-form-item>
        <el-form-item label="英文名">
          <el-input v-model="form.nameEn" />
        </el-form-item>
        <el-form-item label="上級部門">
          <el-select v-model="form.parentId" clearable placeholder="（無）" style="width: 100%">
            <el-option v-for="dept in parentOptions" :key="dept.id" :label="`${dept.code} ${dept.name}`" :value="dept.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sort" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item v-if="editing" label="狀態">
          <el-switch v-model="form.isActive" active-text="啟用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { createDepartment, listDepartments, updateDepartment } from '@/api/org'
import { ApiFailure } from '@/api/http'
import type { Dept } from '@/types'

interface DeptNode extends Dept {
  children?: DeptNode[]
}

const departments = ref<Dept[]>([])
const loading = ref(false)
const saving = ref(false)
const dialogVisible = ref(false)
const editing = ref(false)
const formRef = ref<FormInstance>()

const form = reactive({
  id: '',
  code: '',
  name: '',
  nameEn: '',
  parentId: '' as string,
  sort: 0,
  isActive: true,
  version: 0
})

const rules: FormRules = {
  code: [{ required: true, message: '請輸入代碼', trigger: 'blur' }],
  name: [{ required: true, message: '請輸入名稱', trigger: 'blur' }]
}

const tree = computed<DeptNode[]>(() => {
  const nodes = new Map<string, DeptNode>()
  departments.value.forEach((dept) => nodes.set(dept.id, { ...dept }))
  const roots: DeptNode[] = []
  nodes.forEach((node) => {
    if (node.parentId && nodes.has(node.parentId)) {
      const parent = nodes.get(node.parentId) as DeptNode
      parent.children = parent.children ?? []
      parent.children.push(node)
    } else {
      roots.push(node)
    }
  })
  return roots
})

const parentOptions = computed(() => departments.value.filter((dept) => dept.id !== form.id))

async function load(): Promise<void> {
  loading.value = true
  try {
    departments.value = await listDepartments(false)
  } catch (error) {
    ElMessage.error(error instanceof ApiFailure ? error.message : '載入失敗')
  } finally {
    loading.value = false
  }
}

function resetForm(): void {
  form.id = ''
  form.code = ''
  form.name = ''
  form.nameEn = ''
  form.parentId = ''
  form.sort = 0
  form.isActive = true
  form.version = 0
}

function openCreate(): void {
  editing.value = false
  resetForm()
  dialogVisible.value = true
}

function openEdit(row: Dept): void {
  editing.value = true
  form.id = row.id
  form.code = row.code
  form.name = row.name
  form.nameEn = row.nameEn ?? ''
  form.parentId = row.parentId ?? ''
  form.sort = row.sort
  form.isActive = row.isActive
  form.version = row.version
  dialogVisible.value = true
}

async function submit(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  saving.value = true
  try {
    if (editing.value) {
      await updateDepartment(form.id, {
        name: form.name,
        nameEn: form.nameEn || null,
        parentId: form.parentId || null,
        sort: form.sort,
        isActive: form.isActive,
        version: form.version
      })
    } else {
      await createDepartment({
        code: form.code.trim().toUpperCase(),
        name: form.name,
        nameEn: form.nameEn || null,
        parentId: form.parentId || null,
        sort: form.sort
      })
    }
    dialogVisible.value = false
    ElMessage.success('已保存')
    await load()
  } catch (error) {
    ElMessage.error(error instanceof ApiFailure ? error.message : '保存失敗')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>
