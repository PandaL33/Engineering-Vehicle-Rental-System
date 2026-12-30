<template>
  <div class="page-card">
    <div class="filter-bar">
      <el-select v-model="filters.deptId" clearable placeholder="部門" style="width: 160px" @change="reload">
        <el-option v-for="dept in departments" :key="dept.id" :label="dept.name" :value="dept.id" />
      </el-select>
      <el-input v-model="filters.q" placeholder="姓名 / 工號 / 手機" style="width: 220px" clearable @keyup.enter="reload" />
      <el-select v-model="filters.status" clearable placeholder="狀態" style="width: 130px" @change="reload">
        <el-option label="啟用" value="ACTIVE" />
        <el-option label="停用" value="DISABLED" />
        <el-option label="鎖定" value="LOCKED" />
      </el-select>
      <el-button type="primary" @click="reload">查詢</el-button>
      <el-button @click="openCreate">新增用戶</el-button>
    </div>

    <el-table v-loading="loading" :data="users" border>
      <el-table-column prop="employeeNo" label="工號" width="100" />
      <el-table-column prop="name" label="姓名" width="130" />
      <el-table-column prop="deptName" label="部門" width="130" />
      <el-table-column prop="position" label="崗位" width="120" />
      <el-table-column prop="level" label="層級" width="110" />
      <el-table-column prop="phone" label="手機" width="130" />
      <el-table-column label="狀態" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="角色" min-width="180">
        <template #default="{ row }">
          <el-tag v-for="code in row.roleCodes" :key="code" size="small" class="role-tag">{{ code }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="220" fixed="right">
        <template #default="{ row }">
          <div class="table-actions">
            <el-button text type="primary" @click="openEdit(row)">編輯</el-button>
            <el-button text type="primary" @click="openRoles(row)">角色</el-button>
            <el-button text type="warning" @click="openReset(row)">重置密碼</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>

    <el-pagination
      v-model:current-page="page"
      v-model:page-size="pageSize"
      :total="total"
      :page-sizes="[10, 20, 50]"
      layout="total, sizes, prev, pager, next"
      class="pager"
      @change="load"
    />

    <el-dialog v-model="dialogVisible" :title="editing ? '編輯用戶' : '新增用戶'" width="560px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="工號" prop="employeeNo">
          <el-input v-model="form.employeeNo" :disabled="editing" />
        </el-form-item>
        <el-form-item label="姓名" prop="name">
          <el-input v-model="form.name" />
        </el-form-item>
        <el-form-item label="手機" prop="phone">
          <el-input v-model="form.phone" />
        </el-form-item>
        <el-form-item label="Email">
          <el-input v-model="form.email" />
        </el-form-item>
        <el-form-item v-if="!editing" label="初始密碼" prop="password">
          <el-input v-model="form.password" type="password" show-password />
        </el-form-item>
        <el-form-item label="部門" prop="deptId">
          <el-select v-model="form.deptId" style="width: 100%">
            <el-option v-for="dept in departments" :key="dept.id" :label="`${dept.code} ${dept.name}`" :value="dept.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="崗位">
          <el-select v-model="form.position" clearable style="width: 100%">
            <el-option v-for="item in positions" :key="item.code" :label="item.labelZhHant" :value="item.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="層級">
          <el-select v-model="form.level" style="width: 100%">
            <el-option label="成員" value="MEMBER" />
            <el-option label="部門負責人" value="DEPT_HEAD" />
            <el-option label="管理者" value="ADMIN" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!editing" label="角色">
          <el-select v-model="form.roleIds" multiple style="width: 100%">
            <el-option v-for="role in roles" :key="role.id" :label="`${role.code} ${role.name}`" :value="role.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="editing" label="狀態">
          <el-select v-model="form.status" style="width: 100%">
            <el-option label="啟用" value="ACTIVE" />
            <el-option label="停用" value="DISABLED" />
            <el-option label="鎖定" value="LOCKED" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="rolesDialogVisible" title="指派角色" width="460px">
      <el-select v-model="selectedRoleIds" multiple style="width: 100%">
        <el-option v-for="role in roles" :key="role.id" :label="`${role.code} ${role.name}`" :value="role.id" />
      </el-select>
      <template #footer>
        <el-button @click="rolesDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitRoles">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="resetDialogVisible" title="重置密碼" width="420px">
      <el-input v-model="newPassword" type="password" show-password placeholder="至少 10 位" />
      <template #footer>
        <el-button @click="resetDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitReset">確定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import {
  assignRoles,
  createUser,
  dictItems,
  listDepartments,
  listRoles,
  listUsers,
  resetPassword,
  updateUser
} from '@/api/org'
import { ApiFailure } from '@/api/http'
import type { Dept, DictItem, Role, User } from '@/types'

const departments = ref<Dept[]>([])
const roles = ref<Role[]>([])
const positions = ref<DictItem[]>([])
const users = ref<User[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const loading = ref(false)
const saving = ref(false)

const filters = reactive({ deptId: '', q: '', status: '' })

const dialogVisible = ref(false)
const editing = ref(false)
const formRef = ref<FormInstance>()
const form = reactive({
  id: '',
  employeeNo: '',
  name: '',
  phone: '',
  email: '',
  password: '',
  deptId: '',
  position: '',
  level: 'MEMBER',
  status: 'ACTIVE',
  roleIds: [] as string[],
  version: 0
})

const rules: FormRules = {
  employeeNo: [{ required: true, message: '請輸入工號', trigger: 'blur' }],
  name: [{ required: true, message: '請輸入姓名', trigger: 'blur' }],
  phone: [{ required: true, message: '請輸入手機', trigger: 'blur' }],
  password: [{ required: true, min: 10, message: '初始密碼至少 10 位', trigger: 'blur' }],
  deptId: [{ required: true, message: '請選擇部門', trigger: 'change' }]
}

const rolesDialogVisible = ref(false)
const selectedRoleIds = ref<string[]>([])
const editingUserId = ref('')

const resetDialogVisible = ref(false)
const newPassword = ref('')

async function load(): Promise<void> {
  loading.value = true
  try {
    const result = await listUsers({
      deptId: filters.deptId || undefined,
      q: filters.q || undefined,
      status: filters.status || undefined,
      page: page.value,
      pageSize: pageSize.value
    })
    users.value = result.items
    total.value = result.total
  } catch (error) {
    ElMessage.error(error instanceof ApiFailure ? error.message : '載入失敗')
  } finally {
    loading.value = false
  }
}

function reload(): void {
  page.value = 1
  void load()
}

async function loadOptions(): Promise<void> {
  try {
    const [deptList, roleList, positionList] = await Promise.all([
      listDepartments(true),
      listRoles(),
      dictItems('POSITION')
    ])
    departments.value = deptList
    roles.value = roleList
    positions.value = positionList
  } catch (error) {
    ElMessage.error(error instanceof ApiFailure ? error.message : '選項載入失敗')
  }
}

function openCreate(): void {
  editing.value = false
  Object.assign(form, {
    id: '',
    employeeNo: '',
    name: '',
    phone: '',
    email: '',
    password: '',
    deptId: departments.value[0]?.id ?? '',
    position: '',
    level: 'MEMBER',
    status: 'ACTIVE',
    roleIds: [],
    version: 0
  })
  dialogVisible.value = true
}

function openEdit(row: User): void {
  editing.value = true
  Object.assign(form, {
    id: row.id,
    employeeNo: row.employeeNo,
    name: row.name,
    phone: row.phone,
    email: row.email ?? '',
    password: '',
    deptId: row.deptId,
    position: row.position ?? '',
    level: row.level,
    status: row.status,
    roleIds: row.roleIds,
    version: row.version
  })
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
      await updateUser(form.id, {
        name: form.name,
        phone: form.phone,
        email: form.email || null,
        deptId: form.deptId,
        position: form.position || null,
        level: form.level,
        status: form.status,
        version: form.version
      })
    } else {
      await createUser({
        employeeNo: form.employeeNo,
        name: form.name,
        phone: form.phone,
        email: form.email || null,
        password: form.password,
        deptId: form.deptId,
        position: form.position || null,
        level: form.level,
        roleIds: form.roleIds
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

function openRoles(row: User): void {
  editingUserId.value = row.id
  selectedRoleIds.value = [...row.roleIds]
  rolesDialogVisible.value = true
}

async function submitRoles(): Promise<void> {
  saving.value = true
  try {
    await assignRoles(editingUserId.value, selectedRoleIds.value)
    rolesDialogVisible.value = false
    ElMessage.success('角色已更新')
    await load()
  } catch (error) {
    ElMessage.error(error instanceof ApiFailure ? error.message : '更新失敗')
  } finally {
    saving.value = false
  }
}

function openReset(row: User): void {
  editingUserId.value = row.id
  newPassword.value = ''
  resetDialogVisible.value = true
}

async function submitReset(): Promise<void> {
  if (newPassword.value.length < 10) {
    ElMessage.warning('密碼至少 10 位')
    return
  }
  saving.value = true
  try {
    await resetPassword(editingUserId.value, newPassword.value)
    resetDialogVisible.value = false
    ElMessage.success('密碼已重置')
  } catch (error) {
    ElMessage.error(error instanceof ApiFailure ? error.message : '重置失敗')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  await loadOptions()
  await load()
})
</script>

<style scoped>
.pager {
  margin-top: 12px;
  justify-content: flex-end;
}

.role-tag {
  margin: 0 4px 4px 0;
}
</style>
