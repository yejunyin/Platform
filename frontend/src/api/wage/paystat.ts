import request from '@/utils/request'
import type { WagePayStat } from './types'

const BASE = '/wage/paystat'

export interface PayStatQuery {
  month?: string
  groupId?: string
  keyword?: string
  /** reviewed=已复核, unreviewed=未复核, 不传=全部 */
  reviewStatus?: 'reviewed' | 'unreviewed'
}

export function listPayStat(params?: PayStatQuery) {
  return request.get<unknown, R<WagePayStat[]>>(BASE, { params })
}

export function listMonths() {
  return request.get<unknown, R<string[]>>(`${BASE}/months`)
}

/** 重新计算（策略化清除，支持月份过滤） */
export interface RecalcRequest {
  operator?: string
  /** 工资月份 YYYY-MM，不传=全部月份 */
  month?: string
  /** 是否清除已复核但未审核的明细行 */
  clearReviewed?: boolean
  /** 是否清除已审核绑定 wage_no 的明细行（会同步清理孤儿 wage_record） */
  clearAudited?: boolean
}

export function recalcPayStat(req: RecalcRequest) {
  return request.post<unknown, R<{ count: number }>>(`${BASE}/recalc`, req)
}

/** 单条复核 */
export function reviewPayStat(id: string, data: { wageMonth: string; amount?: number; remark?: string; reviewer: string; processName?: string }) {
  return request.put<unknown, R<WagePayStat>>(`${BASE}/${id}`, data)
}

/** 批量录入工资月份 */
export function batchUpdateMonth(data: { ids: string[]; wageMonth: string; remark?: string }) {
  return request.put<unknown, R<{ count: number }>>(`${BASE}/batch-month`, data)
}

/** 手动触发入库数量同步（只同步 instock_qty IS NULL 或 = 0 的行） */
export function syncInstockQty() {
  return request.post<unknown, R<{ rowsSynced: number; taskCount: number; costMs: number }>>(`${BASE}/sync-instock`)
}

/** 预览一键复核匹配数量 */
export function autoReviewPreview() {
  return request.get<unknown, R<{ matchCount: number }>>(`${BASE}/auto-review-preview`)
}

/**
 * 一键复核：自动复核所有满足条件的行
 * 条件：未复核 + 单价>0 + 入库数量已同步 + 入库数量 = 报工数量
 */
export function autoReview(reviewer: string) {
  return request.post<unknown, R<{ reviewedCount: number }>>(`${BASE}/auto-review`, null, { params: { reviewer } })
}
