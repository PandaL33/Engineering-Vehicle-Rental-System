import http, { ApiFailure, type Envelope } from './http'

// ---------------- 类型（与后端 DTO 对齐） ----------------

export interface WorksheetMaterialView {
  materialId: string
  code?: string | null
  name?: string | null
  qty: number
  unit: string
  unitPrice: number
  amount: number
}

export interface WorksheetPhotoView {
  id: string
  url: string
  sha256?: string | null
}

export interface WorksheetCopyView {
  color: string
  fileId?: string | null
  handedTo?: string | null
}

export interface WorksheetView {
  id: string
  sheetNo: string
  orderId: string
  orderNo?: string | null
  customerName?: string | null
  siteName?: string | null
  assignmentId: string
  pumpNo?: string | null
  operatorName?: string | null
  pumpModelActual: string
  checkInAt?: string | null
  checkOutAt?: string | null
  workHours: number
  overtimeHours: number
  adjusted: boolean
  adjustReason?: string | null
  reviewStatus: string
  rejectReason?: string | null
  submittedAt?: string | null
  version: number
  materials: WorksheetMaterialView[]
  copies: WorksheetCopyView[]
  photos: WorksheetPhotoView[]
}

export interface MobileTaskView {
  assignmentId: string
  orderId: string
  orderNo: string
  customerName: string
  siteName: string
  workDate: string
  timeFrom?: string | null
  timeTo?: string | null
  pumpNo: string
  assignmentStatus: string
  worksheetId?: string | null
  sheetNo?: string | null
  reviewStatus?: string | null
}

export interface WorksheetPayload {
  orderId?: string
  assignmentId?: string
  pumpModelActual: string
  checkInAt?: string | null
  checkOutAt?: string | null
  materials?: { materialId: string; qty: number }[]
}

export interface BillingLineView {
  id: string
  lineNo: number
  itemType: string
  description: string
  qty: number
  unit: string
  unitPrice: number
  discountAmount: number
  amount: number
  sourceType?: string | null
  sourceId?: string | null
  priceDeviationFlag?: boolean
  ruleSnapshot?: Record<string, unknown>
  quotationLineId?: string | null
  sourceSoLineId?: string | null
}

export interface QuotationView {
  id: string
  quoteNo: string
  orderId: string
  orderNo?: string | null
  customerName?: string | null
  currency: string
  subtotal: number
  discountAmount: number
  total: number
  status: string
  approvedAt?: string | null
  version: number
  lines: BillingLineView[]
}

export interface SalesOrderView {
  id: string
  soNo: string
  orderId: string
  orderNo?: string | null
  quotationId: string
  quoteNo?: string | null
  customerName?: string | null
  currency: string
  subtotal: number
  discountAmount: number
  total: number
  status: string
  approvedAt?: string | null
  version: number
  lines: BillingLineView[]
}

export interface InvoiceSignatureView {
  id: string
  invoiceVersion: number
  signerId: string
  fileId: string
  signHash: string
  signedAt: string
}

export interface InvoiceView {
  id: string
  invoiceNo?: string | null
  invoiceSeq?: number | null
  financeSoId: string
  soNo?: string | null
  orderId: string
  orderNo?: string | null
  customerName?: string | null
  billingName: string
  billingAddress?: string | null
  currency: string
  subtotal: number
  discountAmount: number
  taxAmount: number
  total: number
  dueDate?: string | null
  status: string
  issuedAt?: string | null
  version: number
  lines: BillingLineView[]
  signatures: InvoiceSignatureView[]
}

export interface ReconcilePreview {
  orderId: string
  quotationTotal?: number | null
  salesOrderTotal?: number | null
  invoiceTotal?: number | null
  problems: string[]
  consistent: boolean
}

// ---------------- 施工單 / 移动端 ----------------

export async function fetchMyTasks(): Promise<MobileTaskView[]> {
  const { data } = await http.get<Envelope<MobileTaskView[]>>('/m/tasks')
  return data.data
}

export async function fetchWorksheets(params: {
  status?: string
  orderId?: string
  page?: number
  pageSize?: number
}): Promise<{ items: WorksheetView[]; total: number }> {
  const { data } = await http.get<Envelope<WorksheetView[]>>('/worksheets', { params })
  return { items: data.data, total: data.meta?.total ?? data.data.length }
}

export async function fetchWorksheet(id: string): Promise<WorksheetView> {
  const { data } = await http.get<Envelope<WorksheetView>>(`/worksheets/${id}`)
  return data.data
}

export async function createWorksheet(
  payload: WorksheetPayload,
  idempotencyKey: string
): Promise<WorksheetView> {
  const { data } = await http.post<Envelope<WorksheetView>>('/worksheets', payload, {
    headers: { 'Idempotency-Key': idempotencyKey }
  })
  return data.data
}

export async function updateWorksheet(
  id: string,
  payload: Partial<WorksheetPayload> & { workHours?: number; overtimeHours?: number; adjustReason?: string }
): Promise<WorksheetView> {
  const { data } = await http.patch<Envelope<WorksheetView>>(`/worksheets/${id}`, payload)
  return data.data
}

export async function bindWorksheetPhotos(id: string, attachmentIds: string[]): Promise<WorksheetView> {
  const { data } = await http.post<Envelope<WorksheetView>>(`/worksheets/${id}/photos`, { attachmentIds })
  return data.data
}

export async function submitWorksheet(id: string, clientRequestId: string): Promise<WorksheetView> {
  const { data } = await http.post<Envelope<WorksheetView>>(`/worksheets/${id}/submit`, { clientRequestId })
  return data.data
}

export async function reviewWorksheet(
  id: string,
  decision: 'APPROVED' | 'REJECTED',
  note?: string
): Promise<WorksheetView> {
  const { data } = await http.post<Envelope<WorksheetView>>(`/worksheets/${id}/review`, { decision, note })
  return data.data
}

export async function reopenWorksheet(id: string, reason: string): Promise<WorksheetView> {
  const { data } = await http.post<Envelope<WorksheetView>>(`/worksheets/${id}/reopen`, { reason })
  return data.data
}

export interface MaterialOption {
  id: string
  code: string
  name: string
  unit: string
  price: number
}

export async function fetchMaterials(): Promise<MaterialOption[]> {
  const { data } = await http.get<Envelope<MaterialOption[]>>('/worksheets/materials')
  return data.data
}

// ---------------- 上传 ----------------

export interface PresignResponse {
  fileId: string
  fileKey: string
  uploadUrl: string
}

export async function presignUpload(mime: string, size: number): Promise<PresignResponse> {
  const { data } = await http.post<Envelope<PresignResponse>>('/files/presign', { mime, size })
  return data.data
}

export async function uploadContent(fileId: string, blob: Blob): Promise<void> {
  await http.post(`/files/${fileId}/content`, blob, {
    headers: { 'Content-Type': blob.type || 'application/octet-stream' }
  })
}

/** 拍照上报三步：签发 → 直传 → 返回 fileId。 */
export async function uploadPhoto(blob: Blob): Promise<string> {
  const presign = await presignUpload(blob.type || 'image/jpeg', blob.size)
  await uploadContent(presign.fileId, blob)
  return presign.fileId
}

/** 读取受保护附件并转成 objectURL（<img> 无法自带 Authorization）。 */
export async function fetchFileObjectUrl(fileId: string): Promise<string> {
  const response = await http.get(`/files/${fileId}/content`, { responseType: 'blob' })
  return URL.createObjectURL(response.data as Blob)
}

// ---------------- 报价 / 销售订单 / 发票 ----------------

export async function fetchQuotations(params?: {
  status?: string
  orderId?: string
}): Promise<{ items: QuotationView[]; total: number }> {
  const { data } = await http.get<Envelope<QuotationView[]>>('/billing/quotations', { params })
  return { items: data.data, total: data.meta?.total ?? data.data.length }
}

export async function createQuotation(orderId: string): Promise<QuotationView> {
  const { data } = await http.post<Envelope<QuotationView>>('/billing/quotations', { orderId })
  return data.data
}

export async function submitQuotation(id: string): Promise<QuotationView> {
  const { data } = await http.post<Envelope<QuotationView>>(`/billing/quotations/${id}/submit`)
  return data.data
}

export async function reviewQuotation(
  id: string,
  decision: 'APPROVED' | 'REJECTED',
  note?: string
): Promise<QuotationView> {
  const { data } = await http.post<Envelope<QuotationView>>(`/billing/quotations/${id}/review`, {
    decision,
    note
  })
  return data.data
}

export async function fetchSalesOrders(params?: {
  status?: string
  orderId?: string
}): Promise<{ items: SalesOrderView[]; total: number }> {
  const { data } = await http.get<Envelope<SalesOrderView[]>>('/billing/sales-orders', { params })
  return { items: data.data, total: data.meta?.total ?? data.data.length }
}

export async function createSalesOrder(quotationId: string): Promise<SalesOrderView> {
  const { data } = await http.post<Envelope<SalesOrderView>>('/billing/sales-orders', { quotationId })
  return data.data
}

export async function submitSalesOrder(id: string): Promise<SalesOrderView> {
  const { data } = await http.post<Envelope<SalesOrderView>>(`/billing/sales-orders/${id}/submit`)
  return data.data
}

export async function reviewSalesOrder(
  id: string,
  decision: 'APPROVED' | 'REJECTED',
  note?: string
): Promise<SalesOrderView> {
  const { data } = await http.post<Envelope<SalesOrderView>>(`/billing/sales-orders/${id}/review`, {
    decision,
    note
  })
  return data.data
}

export async function fetchInvoices(params?: {
  status?: string
  orderId?: string
}): Promise<{ items: InvoiceView[]; total: number }> {
  const { data } = await http.get<Envelope<InvoiceView[]>>('/billing/invoices', { params })
  return { items: data.data, total: data.meta?.total ?? data.data.length }
}

export async function createInvoice(financeSoId: string): Promise<InvoiceView> {
  const { data } = await http.post<Envelope<InvoiceView>>('/billing/invoices', { financeSoId })
  return data.data
}

export async function signInvoice(id: string, fileId: string): Promise<InvoiceView> {
  const { data } = await http.post<Envelope<InvoiceView>>(`/billing/invoices/${id}/sign`, { fileId })
  return data.data
}

export async function approveInvoice(id: string): Promise<InvoiceView> {
  const { data } = await http.post<Envelope<InvoiceView>>(`/billing/invoices/${id}/approve`)
  return data.data
}

export async function reviewInvoice(
  id: string,
  decision: 'APPROVED' | 'REJECTED',
  note?: string
): Promise<InvoiceView> {
  const { data } = await http.post<Envelope<InvoiceView>>(`/billing/invoices/${id}/review`, {
    decision,
    note
  })
  return data.data
}

export async function voidInvoice(id: string, reason: string): Promise<InvoiceView> {
  const { data } = await http.post<Envelope<InvoiceView>>(`/billing/invoices/${id}/void`, { reason })
  return data.data
}

export async function fetchReconcilePreview(orderId: string): Promise<ReconcilePreview> {
  const { data } = await http.get<Envelope<ReconcilePreview>>('/billing/reconcile-preview', {
    params: { orderId }
  })
  return data.data
}

export function isOfflineError(error: unknown): boolean {
  return error instanceof ApiFailure && error.status === 0
}

export function messageOf(error: unknown): string {
  return error instanceof ApiFailure ? error.message : '操作失敗，請稍後重試'
}
