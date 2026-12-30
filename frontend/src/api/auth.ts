import http, { type Envelope } from './http'
import type { Me } from '@/types'

export interface LoginPayload {
  login: string
  password: string
}

export interface AuthPayload {
  accessToken: string
  refreshToken: string
  tokenType: string
  expiresIn: number
  refreshExpiresIn: number
  user: Me
}

export async function login(payload: LoginPayload): Promise<AuthPayload> {
  const { data } = await http.post<Envelope<AuthPayload>>('/auth/login', payload)
  return data.data
}

export async function fetchMe(): Promise<Me> {
  const { data } = await http.get<Envelope<Me>>('/me')
  return data.data
}

export async function logout(): Promise<void> {
  await http.post('/auth/logout')
}
