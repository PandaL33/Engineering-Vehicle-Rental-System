import http, { type Envelope } from './http'
import type { CatalogItem, Dept, DictItem, PermissionItem, Role, User } from '@/types'

export interface DeptPayload {
  code?: string
  name: string
  nameEn?: string | null
  parentId?: string | null
  sort?: number
  isActive?: boolean
  version?: number
}

export interface UserPayload {
  employeeNo?: string
  name: string
  phone: string
  email?: string | null
  password?: string
  deptId: string
  position?: string | null
  level?: string
  status?: string
  isExternal?: boolean
  roleIds?: string[]
  version?: number
}

export async function listDepartments(activeOnly = false): Promise<Dept[]> {
  const { data } = await http.get<Envelope<Dept[]>>('/departments', { params: { activeOnly } })
  return data.data
}

export async function createDepartment(payload: DeptPayload): Promise<Dept> {
  const { data } = await http.post<Envelope<Dept>>('/departments', payload)
  return data.data
}

export async function updateDepartment(id: string, payload: DeptPayload): Promise<Dept> {
  const { data } = await http.patch<Envelope<Dept>>(`/departments/${id}`, payload)
  return data.data
}

export async function listUsers(params: {
  deptId?: string
  q?: string
  status?: string
  level?: string
  page: number
  pageSize: number
}): Promise<{ items: User[]; total: number }> {
  const { data } = await http.get<Envelope<User[]>>('/users', { params })
  return { items: data.data, total: data.meta?.total ?? 0 }
}

export async function createUser(payload: UserPayload): Promise<User> {
  const { data } = await http.post<Envelope<User>>('/users', payload)
  return data.data
}

export async function updateUser(id: string, payload: UserPayload): Promise<User> {
  const { data } = await http.patch<Envelope<User>>(`/users/${id}`, payload)
  return data.data
}

export async function assignRoles(id: string, roleIds: string[]): Promise<User> {
  const { data } = await http.put<Envelope<User>>(`/users/${id}/roles`, { roleIds })
  return data.data
}

export async function resetPassword(id: string, newPassword: string): Promise<void> {
  await http.post(`/users/${id}/reset-password`, { newPassword })
}

export async function listRoles(): Promise<Role[]> {
  const { data } = await http.get<Envelope<Role[]>>('/roles')
  return data.data
}

export async function rolePermissions(id: string): Promise<PermissionItem[]> {
  const { data } = await http.get<Envelope<PermissionItem[]>>(`/roles/${id}/permissions`)
  return data.data
}

export async function saveRolePermissions(id: string, permissions: PermissionItem[]): Promise<PermissionItem[]> {
  const { data } = await http.put<Envelope<PermissionItem[]>>(`/roles/${id}/permissions`, { permissions })
  return data.data
}

export async function permissionCatalog(): Promise<CatalogItem[]> {
  const { data } = await http.get<Envelope<CatalogItem[]>>('/permissions/catalog')
  return data.data
}

export async function dictItems(type: string): Promise<DictItem[]> {
  const { data } = await http.get<Envelope<DictItem[]>>('/dict-items', { params: { type, activeOnly: true } })
  return data.data
}
