import http, { type Envelope } from './http'

export interface InboxItem {
  id: string
  instanceId: string
  orderId: string
  orderNo?: string
  nodeCode: string
  deptCode?: string
  status: string
  mode?: string
  roundNo?: number
  expectedTaskCount?: number
  slaDueAt?: string
  overdue: boolean
}

export interface TaskItem {
  id: string
  deptCode?: string
  status: string
  assigneeId?: string
  originalAssigneeId?: string
  decisionNote?: string
  decidedAt?: string
  isProxy?: boolean
  proxyReason?: string
  overdue: boolean
}

export interface InstanceView {
  id: string
  orderId: string
  orderNo?: string
  nodeCode: string
  mode: string
  status: string
  roundNo: number
  expectedTaskCount: number
  repairCount: number
  approved: number
  alive: number
  expired: number
  total: number
  tasks: TaskItem[]
}

export async function fetchInbox(): Promise<InboxItem[]> {
  const { data } = await http.get<Envelope<InboxItem[]>>('/approvals/inbox')
  return data.data
}

export async function fetchInstance(id: string): Promise<InstanceView> {
  const { data } = await http.get<Envelope<InstanceView>>(`/approvals/instances/${id}`)
  return data.data
}

export async function approveTask(id: string, proxyReason?: string): Promise<InstanceView> {
  const { data } = await http.post<Envelope<InstanceView>>(`/approvals/tasks/${id}/approve`, {
    proxyReason
  })
  return data.data
}

export async function rejectTask(id: string, note: string, proxyReason?: string): Promise<InstanceView> {
  const { data } = await http.post<Envelope<InstanceView>>(`/approvals/tasks/${id}/reject`, {
    note,
    proxyReason
  })
  return data.data
}

export async function resumeInstance(id: string, reason: string): Promise<InstanceView> {
  const { data } = await http.post<Envelope<InstanceView>>(`/approvals/instances/${id}/resume`, { reason })
  return data.data
}
