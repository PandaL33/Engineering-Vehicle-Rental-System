<template>
  <div class="login-page">
    <el-card class="login-card">
      <h2>工程車租賃管理系統</h2>
      <p class="hint">泵車租賃 / 混凝土泵送業務管理</p>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" @submit.prevent>
        <el-form-item label="手機號或工號" prop="login">
          <el-input v-model="form.login" autocomplete="username" placeholder="例：90000001" />
        </el-form-item>
        <el-form-item label="密碼" prop="password">
          <el-input v-model="form.password" type="password" show-password autocomplete="current-password" />
        </el-form-item>
        <el-button type="primary" :loading="auth.loading" class="submit" @click="onSubmit">登入</el-button>
      </el-form>
      <div class="demo">
        <div>演示帳號（口令均為 Evr@2026!）：</div>
        <div>管理員 90000001 ／ 營運主管 90000002 ／ 營業代表 90000004</div>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { ApiFailure } from '@/api/http'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

const formRef = ref<FormInstance>()
const form = reactive({ login: '', password: '' })
const rules: FormRules = {
  login: [{ required: true, message: '請輸入帳號', trigger: 'blur' }],
  password: [{ required: true, message: '請輸入密碼', trigger: 'blur' }]
}

async function onSubmit(): Promise<void> {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  try {
    await auth.signIn(form.login.trim(), form.password)
    const redirect = (route.query.redirect as string) || '/profile'
    await router.push(redirect)
  } catch (error) {
    ElMessage.error(error instanceof ApiFailure ? error.message : '登入失敗')
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #1f2d3d, #3b5471);
}

.login-card {
  width: 380px;
}

h2 {
  margin: 0 0 4px;
  font-size: 20px;
}

.hint {
  margin: 0 0 16px;
  color: #6b7280;
  font-size: 13px;
}

.submit {
  width: 100%;
}

.demo {
  margin-top: 16px;
  font-size: 12px;
  line-height: 1.6;
  color: #909399;
}
</style>
