import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import * as authApi from '@/api/auth'
import { clearSession, saveTokens } from '@/api/session'
import type { Me } from '@/types'

export const useAuthStore = defineStore('auth', () => {
  const user = ref<Me | null>(null)
  const loading = ref(false)

  const isAuthenticated = computed(() => user.value !== null)
  const permissionScopes = computed<Record<string, string>>(() => {
    const map: Record<string, string> = {}
    user.value?.permissions.forEach((item) => {
      map[item.code] = item.scope
    })
    return map
  })

  function hasPermission(code: string): boolean {
    return code in permissionScopes.value
  }

  async function signIn(login: string, password: string): Promise<void> {
    loading.value = true
    try {
      const payload = await authApi.login({ login, password })
      saveTokens(payload.accessToken, payload.refreshToken)
      user.value = payload.user
    } finally {
      loading.value = false
    }
  }

  async function loadMe(): Promise<void> {
    user.value = await authApi.fetchMe()
  }

  async function signOut(): Promise<void> {
    try {
      await authApi.logout()
    } catch {
      // 注销失败不阻断本地清理
    }
    clearSession()
    user.value = null
  }

  return { user, loading, isAuthenticated, permissionScopes, hasPermission, signIn, loadMe, signOut }
})
