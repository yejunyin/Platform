import request from '@/utils/request'

const BASE = '/wage/check-report'

/** 检验报告条目（列表返回） */
export interface CheckReportItem {
  id?: number
  taskNo?: string
  materialCode?: string | null
  checkQty?: number
  defectQty?: number
  qualifiedQty?: number
  checker?: string
  remark?: string
  checkTime?: string
  createTime?: string
  yieldRate?: number
}

/** 录入请求 */
export interface CheckReportCreateRequest {
  taskNo: string
  materialCode?: string | null
  checkQty: number
  defectQty: number
  checker?: string
  remark?: string
}

/** 通用分页响应 */
export interface PageVO<T> {
  list: T[]
  total: number
  pageNum: number
  pageSize: number
  totalPages: number
}

/** 录入检验报告 */
export function createCheckReport(data: CheckReportCreateRequest) {
  return request.post<unknown, R<CheckReportItem>>(`${BASE}`, data)
}

/** 分页查询 */
export function queryCheckReportPage(params: {
  taskNo?: string
  checker?: string
  pageNum?: number
  pageSize?: number
}) {
  return request.get<unknown, R<PageVO<CheckReportItem>>>(`${BASE}/page`, { params })
}

/** 物料选项（按任务单号查询） */
export interface MaterialOption {
  materialCode: string
  materialName?: string
  unit?: string
  processName?: string
}

/** 按任务单号查询物料列表（自动带出 / 下拉选择用） */
export function queryMaterialsByTaskNo(taskNo: string) {
  return request.get<unknown, R<MaterialOption[]>>(`${BASE}/materials`, { params: { taskNo } })
}
