import {
  bindWorksheetPhotos,
  createWorksheet,
  submitWorksheet,
  uploadPhoto,
  type WorksheetPayload,
  type WorksheetView
} from '@/api/m4'
import { dataUrlToBlob } from './image'

/**
 * 施工單离线队列（localStorage 降级方案）。
 *
 * 口径：
 *  - 每条记录携带固定的 clientRequestId（建单）与 submitRequestId（提交），
 *    重连后重放命中服务端幂等键，不会重复建单/重复提交；
 *  - 照片以压缩后的 dataURL 存放（单条上限 3 张），避免超出 localStorage 配额；
 *  - 任一步失败立即停止并保留队列，不做"部分成功"的静默丢弃。
 */
export interface QueuedPhoto {
  type: string
  dataUrl: string
}

export interface QueuedWorksheet {
  key: string
  payload: WorksheetPayload
  photos: QueuedPhoto[]
  createRequestId: string
  submitRequestId: string
  createdAt: string
}

const STORAGE_KEY = 'evr.worksheet.queue.v1'
const MAX_PHOTOS = 3

export function loadQueue(): QueuedWorksheet[] {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    return raw ? (JSON.parse(raw) as QueuedWorksheet[]) : []
  } catch {
    return []
  }
}

function saveQueue(items: QueuedWorksheet[]): void {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(items))
}

export function enqueueWorksheet(item: Omit<QueuedWorksheet, 'createdAt'>): void {
  const items = loadQueue().filter((existing) => existing.key !== item.key)
  items.push({ ...item, photos: item.photos.slice(0, MAX_PHOTOS), createdAt: new Date().toISOString() })
  saveQueue(items)
}

export function removeQueued(key: string): void {
  saveQueue(loadQueue().filter((item) => item.key !== key))
}

export function queueSize(): number {
  return loadQueue().length
}

/** 重连后按入队顺序重放；返回成功条数（失败即停）。 */
export async function flushQueue(): Promise<number> {
  const items = loadQueue()
  let flushed = 0
  for (const item of items) {
    try {
      const worksheet = await replay(item)
      if (worksheet) {
        removeQueued(item.key)
        flushed += 1
      }
    } catch {
      break
    }
  }
  return flushed
}

async function replay(item: QueuedWorksheet): Promise<WorksheetView> {
  const draft = await createWorksheet(item.payload, item.createRequestId)
  const fileIds: string[] = []
  for (const photo of item.photos) {
    const blob = await dataUrlToBlob(photo.dataUrl)
    fileIds.push(await uploadPhoto(blob))
  }
  if (fileIds.length > 0) {
    await bindWorksheetPhotos(draft.id, fileIds)
  }
  return submitWorksheet(draft.id, item.submitRequestId)
}
