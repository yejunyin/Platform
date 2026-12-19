import request from '@/utils/request'
import type { WagePrice, WagePriceImportResult } from './types'

const BASE = '/wage/price'

export interface PriceQuery {
  processName?: string
  status?: string
  keyword?: string
}

export function listPrice(params?: PriceQuery) {
  return request.get<unknown, R<WagePrice[]>>(BASE, { params })
}

/** 复核弹窗用：查询某物料所有当前有效单价 */
export function listPriceCandidates(materialCode: string) {
  return request.get<unknown, R<WagePrice[]>>(`${BASE}/candidates`, { params: { materialCode } })
}

export function savePrice(data: Partial<WagePrice>) {
  if (data.id) {
    return request.put<unknown, R<WagePrice>>(`${BASE}/${data.id}`, data)
  }
  return request.post<unknown, R<WagePrice>>(BASE, data)
}

export function deletePrice(id: string) {
  return request.delete<unknown, R<boolean>>(`${BASE}/${id}`)
}

/** Excel 批量导入（前端已解析为 JSON 数组） */
export function importPrices(rows: Partial<WagePrice>[]) {
  return request.post<unknown, R<WagePriceImportResult>>(`${BASE}/import`, rows)
}
