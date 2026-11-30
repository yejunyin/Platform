import request from '@/utils/request'

const BASE = '/wage/report'

export interface ReportRow {
  reportBillNo?: string
  reportDate?: string
  moBillNo?: string
  docStatus?: string
  entrySeq?: number
  materialCode?: string
  materialName?: string
  model?: string
  orgName?: string
  unitName?: string
  reportQty?: number
  operName?: string
  stockName?: string
  workshop?: string
}

/** 历史报工记录 */
export interface ReportHistoryItem {
  id?: number
  billNo?: string
  paystatCount?: number
  remark?: string
  operator?: string
  createTime?: string
  /** 物料编码列表（后端聚合带出） */
  materialCodes?: string[]
  /** 物料名称列表（与 materialCodes 一一对应） */
  materialNames?: string[]
  /** 产品数量列表（与 materialCodes/materialNames 一一对应） */
  materialQtys?: number[]
}

/** 分页结果 */
export interface PageVO<T> {
  list: T[]
  total: number
  pageNum: number
  pageSize: number
  totalPages: number
}

/** 按汇报单编号查询金蝶生产汇报单明细 */
export function queryReportByBillNo(billNo: string) {
  return request.get<unknown, R<ReportRow[]>>(`${BASE}/query`, { params: { billNo } })
}

/** 一键报工：置完工本地 wage_material 并生成计件复核记录 */
export function doReport(billNo: string, operator?: string) {
  return request.post<unknown, R<{ payStatCount: number }>>(`${BASE}/do`, {
    billNo,
    operator: operator || '系统',
  })
}

/** 历史报工记录分页查询 */
export function queryReportHistory(params: { keyword?: string; createDate?: string; pageNum?: number; pageSize?: number }) {
  return request.get<unknown, R<PageVO<ReportHistoryItem>>>(`${BASE}/history`, { params })
}
