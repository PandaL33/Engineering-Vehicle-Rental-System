<template>
  <div class="page-card">
    <div class="split">
      <div class="left">
        <h3>角色</h3>
        <el-table
          v-loading="loading"
          :data="roles"
          highlight-current-row
          border
          height="520"
          @current-change="onSelect"
        >
          <el-table-column prop="code" label="代碼" width="150" />
          <el-table-column prop="name" label="名稱" min-width="120" />
          <el-table-column prop="permissionCount" label="權限" width="70" />
          <el-table-column prop="userCount" label="人數" width="70" />
        </el-table>
      </div>

      <div class="right">
        <h3>
          權限配置
          <span v-if="selected" class="sub">— {{ selected.code }}</span>
        </h3>
        <el-empty v-if="!selected" description="請先選擇左側角色" />
        <template v-else>
          <el-table :data="matrix" border height="470">
            <el-table-column label="啟用" width="70">
              <template #default="{ row }">
                <el-switch v-model="row.enabled" />
              </template>
            </el-table-column>
            <el-table-column prop="module" label="模組" width="80" />
            <el-table-column prop="code" label="權限碼" width="160" />
            <el-table-column prop="label" label="說明" min-width="140" />
            <el-table-column label="數據範圍" width="190">
              <template #default="{ row }">
                <el-select v-model="row.scope" :disabled="!row.enabled" size="small">
                  <el-option v-for="scope in row.allowedScopes" :key="scope" :label="scope" :value="scope" />
                </el-select>
              </template>
            </el-table-column>
          </el-table>
          <div class="footer">
            <el-button type="primary" :loading="saving" @click="save">保存權限</el-button>
            <span class="hint">範圍越大可見資料越多；ALL 僅建議管理者使用。</span>
          </div>
        </template>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { listRoles, permissionCatalog, rolePermissions, saveRolePermissions } from '@/api/org'
import { ApiFailure } from '@/api/http'
import type { CatalogItem, PermissionItem, Role } from '@/types'

interface MatrixRow extends CatalogItem {
  enabled: boolean
  scope: string
}

const roles = ref<Role[]>([])
const catalog = ref<CatalogItem[]>([])
const matrix = ref<MatrixRow[]>([])
const selected = ref<Role | null>(null)
const loading = ref(false)
const saving = ref(false)

async function load(): Promise<void> {
  loading.value = true
  try {
    const [roleList, catalogList] = await Promise.all([listRoles(), permissionCatalog()])
    roles.value = roleList
    catalog.value = catalogList
  } catch (error) {
    ElMessage.error(error instanceof ApiFailure ? error.message : '載入失敗')
  } finally {
    loading.value = false
  }
}

async function onSelect(row: Role | null): Promise<void> {
  if (!row) {
    return
  }
  selected.value = row
  try {
    const granted = await rolePermissions(row.id)
    const byCode = new Map<string, PermissionItem>()
    granted.forEach((item) => byCode.set(item.permCode, item))
    matrix.value = catalog.value.map((entry) => {
      const current = byCode.get(entry.code)
      return {
        ...entry,
        enabled: current !== undefined,
        scope: current?.scope ?? entry.allowedScopes[entry.allowedScopes.length - 1]
      }
    })
  } catch (error) {
    ElMessage.error(error instanceof ApiFailure ? error.message : '權限載入失敗')
  }
}

async function save(): Promise<void> {
  if (!selected.value) {
    return
  }
  const permissions: PermissionItem[] = matrix.value
    .filter((row) => row.enabled)
    .map((row) => ({ permCode: row.code, scope: row.scope }))
  saving.value = true
  try {
    await saveRolePermissions(selected.value.id, permissions)
    ElMessage.success('權限已保存')
    await load()
  } catch (error) {
    ElMessage.error(error instanceof ApiFailure ? error.message : '保存失敗')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.split {
  display: flex;
  gap: 16px;
  align-items: flex-start;
}

.left {
  width: 440px;
}

.right {
  flex: 1;
  min-width: 0;
}

.sub {
  font-weight: normal;
  color: #6b7280;
  font-size: 13px;
}

.footer {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 12px;
}

.hint {
  color: #909399;
  font-size: 12px;
}
</style>
