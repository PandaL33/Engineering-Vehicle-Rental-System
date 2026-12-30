export interface Dept {
  id: string
  code: string
  name: string
  nameEn?: string | null
  parentId?: string | null
  sort: number
  isActive: boolean
  version: number
}

export interface User {
  id: string
  employeeNo: string
  name: string
  phone: string
  email?: string | null
  deptId: string
  deptCode?: string | null
  deptName?: string | null
  position?: string | null
  level: string
  status: string
  isExternal?: boolean
  operatorId?: string | null
  lastLoginAt?: string | null
  version: number
  roleIds: string[]
  roleCodes: string[]
}

export interface Role {
  id: string
  code: string
  name: string
  deptCode?: string | null
  isSystem: boolean
  permissionCount: number
  userCount: number
  version: number
}

export interface PermissionItem {
  permCode: string
  scope: string
  fieldPolicy?: string
}

export interface CatalogItem {
  code: string
  module: string
  label: string
  allowedScopes: string[]
}

export interface MenuItem {
  code: string
  label: string
  path: string
  perm: string
}

export interface Me {
  id: string
  employeeNo: string
  name: string
  phone: string
  email?: string | null
  deptId: string
  deptCode: string
  deptName: string
  position?: string | null
  level: string
  status: string
  operatorId?: string | null
  roles: string[]
  permissions: { code: string; scope: string }[]
  menus: MenuItem[]
}

export interface DictItem {
  id: string
  type: string
  code: string
  labelZhHant: string
  sort: number
  isActive: boolean
}

export interface PageMeta {
  page: number
  pageSize: number
  total: number
}
