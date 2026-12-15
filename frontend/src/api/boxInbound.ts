import request from '@/utils/request'
import type { AxiosPromise } from 'axios'

/** 金蝶 PRD_MO 查询结果 */
export interface ProductionOrder {
  billNo?: string
  productCode?: string
  productName?: string
  orderQty?: number
  yieldQty?: number
  status?: string
  workshop?: string
  orderDate?: string
  unitCode?: string
  unitName?: string
}

/** 装箱明细 */
export interface BoxInboundDetail {
  id?: string
  inboundId?: string
  boxNo: number
  boxCode?: string
  barcode?: string
  materialCode?: string
  materialName?: string
  goodQty?: number
  unitCode?: string
  batchCode?: string
  planTrackingNo?: string
  productionDate?: string
  boundTime?: string
  pushed?: number
}

/** 入库单头 */
export interface BoxInboundHead {
  id: string
  billNo: string
  productionNo: string
  productCode?: string
  productName?: string
  orderTotalQty: number
  boxQtyPer: number
  boxCount: number
  boundCount: number
  status: 'draft' | 'binding' | 'bound' | 'pushed' | 'failed'
  message?: string
  requestId?: string
  wmsTaskNo?: string
  sourceLocation?: string
  createTime?: string
  updateTime?: string
  details?: BoxInboundDetail[]
}

/** 创建入库单参数 */
export interface CreateBoxInboundParams {
  productionNo: string
  boxQtyPer: number
  sourceLocation?: string
}

/** 批量更新明细参数 */
export interface BatchUpdateDetailItem {
  boxNo: number
  boxCode?: string
  barcode?: string
}

/** 推送结果 */
export interface PushBoxResult {
  pushedCount: number
  wmsTaskNo?: string
  message?: string
}

/** BarTender 打印结果 */
export interface PrintResult {
  success: boolean
  message: string
  rawResponse?: string
}

export const boxInboundApi = {
  /** 按生产订单号查询金蝶 PRD_MO */
  queryProductionOrder(productionNo: string): AxiosPromise<ProductionOrder> {
    return request.get('/box-inbound/order/query', { params: { productionNo } })
  },

  /** 创建按箱入库单 */
  create(params: CreateBoxInboundParams): AxiosPromise<BoxInboundHead> {
    return request.post('/box-inbound/create', null, { params })
  },

  /** 绑定料箱编码 */
  bindBoxCode(inboundId: string, boxNo: number, boxCode: string): AxiosPromise<BoxInboundDetail> {
    return request.post('/box-inbound/' + inboundId + '/bind-box', null, { params: { boxNo, boxCode } })
  },

  /** 更新条码 */
  bindBarcode(inboundId: string, boxNo: number, barcode: string): AxiosPromise<BoxInboundDetail> {
    return request.post('/box-inbound/' + inboundId + '/bind-barcode', null, { params: { boxNo, barcode } })
  },

  /** 扫来源库位码回写到入库单（推送前采集） */
  updateSourceLocation(inboundId: string, sourceLocation: string): AxiosPromise<BoxInboundHead> {
    return request.post('/box-inbound/' + inboundId + '/source-location', null, { params: { sourceLocation } })
  },

  /** 解绑料箱（清空料箱编码） */
  unbindBox(inboundId: string, boxNo: number): AxiosPromise<BoxInboundDetail> {
    return request.post('/box-inbound/' + inboundId + '/unbind/' + boxNo)
  },

  /** 批量更新装箱明细 */
  batchUpdate(inboundId: string, updates: BatchUpdateDetailItem[]): AxiosPromise<number> {
    return request.post('/box-inbound/' + inboundId + '/batch-update', updates)
  },

  /** 推送单个箱到 WMS（每次推送必须带来源库位） */
  pushSingleBox(inboundId: string, boxNo: number, sourceLocation: string): AxiosPromise<PushBoxResult> {
    return request.post('/box-inbound/' + inboundId + '/push/box/' + boxNo, null, { params: { sourceLocation } })
  },

  /** 批量推送已绑定未推送的箱到 WMS（每次推送必须带来源库位） */
  pushBoundBoxes(inboundId: string, sourceLocation: string): AxiosPromise<PushBoxResult> {
    return request.post('/box-inbound/' + inboundId + '/push/bound', null, { params: { sourceLocation } })
  },

  /** 分页查询入库单列表 */
  page(pageNum = 1, pageSize = 20, params?: { status?: string; keyword?: string }): AxiosPromise<{ records: BoxInboundHead[]; total: number }> {
    return request.get('/box-inbound/page', { params: { pageNum, pageSize, ...params } })
  },

  /** 查单条入库单详情 */
  getById(id: string): AxiosPromise<BoxInboundHead> {
    return request.get('/box-inbound/' + id)
  },

  /** 查入库单的装箱明细 */
  listDetails(inboundId: string): AxiosPromise<BoxInboundDetail[]> {
    return request.get('/box-inbound/' + inboundId + '/details')
  },

  /** 打印汇总标签（一整条入库单头信息） */
  printSummary(inboundId: string): AxiosPromise<PrintResult> {
    return request.post('/box-inbound/' + inboundId + '/print-summary')
  },

  /** 打印明细标签（每行一个箱；boxNos 可选，不传则打印全部） */
  printDetail(inboundId: string, boxNos?: number[]): AxiosPromise<PrintResult> {
    return request.post('/box-inbound/' + inboundId + '/print-detail', { boxNos: boxNos || [] })
  },
}
