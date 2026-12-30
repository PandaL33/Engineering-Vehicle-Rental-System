import axios, { type AxiosError, type InternalAxiosRequestConfig } from 'axios'
import { clearSession, getAccessToken, getRefreshToken, saveTokens } from './session'

export interface ApiErrorBody {
  code: string
  message: string
  details?: { field?: string | null; reason: string }[]
  requestId?: string
}

export interface Envelope<T> {
  data: T
  meta?: { page: number; pageSize: number; total: number }
  requestId?: string
}

/** 统一异常：页面据 code 决定提示或跳转（不要解析 message）。 */
export class ApiFailure extends Error {
  readonly code: string
  readonly status: number

  constructor(code: string, message: string, status: number) {
    super(message)
    this.code = code
    this.status = status
  }
}

const http = axios.create({ baseURL: '/api/v1', timeout: 15000 })

http.interceptors.request.use((config) => {
  const token = getAccessToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

let refreshing: Promise<string | null> | null = null

async function refreshAccessToken(): Promise<string | null> {
  const refreshToken = getRefreshToken()
  if (!refreshToken) {
    return null
  }
  try {
    const { data } = await axios.post<Envelope<{ accessToken: string; refreshToken: string }>>(
      '/api/v1/auth/refresh',
      { refreshToken }
    )
    saveTokens(data.data.accessToken, data.data.refreshToken)
    return data.data.accessToken
  } catch {
    clearSession()
    return null
  }
}

http.interceptors.response.use(
  (response) => response,
  async (error: AxiosError<ApiErrorBody>) => {
    const status = error.response?.status ?? 0
    const original = error.config as (InternalAxiosRequestConfig & { _retried?: boolean }) | undefined
    const isAuthCall = original?.url?.includes('/auth/') ?? false

    if (status === 401 && original && !original._retried && !isAuthCall) {
      original._retried = true
      refreshing = refreshing ?? refreshAccessToken()
      const token = await refreshing
      refreshing = null
      if (token) {
        original.headers.Authorization = `Bearer ${token}`
        return http(original)
      }
      clearSession()
      if (window.location.pathname !== '/login') {
        window.location.href = '/login'
      }
    }

    const body = error.response?.data
    throw new ApiFailure(
      body?.code ?? (status === 403 ? 'SEC_NO_PERMISSION' : 'SYS_500_INTERNAL'),
      body?.message ?? '網路異常，請稍後再試',
      status
    )
  }
)

export default http
