<template>
  <div class="box-inbound-create-page">
    <el-tabs v-model="activeTab" type="card">
      <!-- ===== Tab 1: 创建入库单 ===== -->
      <el-tab-pane label="① 创建入库单" name="create">
        <!-- ===== 步骤 1: 扫描/输入生产订单号 ===== -->
        <el-card class="panel search-panel" shadow="never">
          <template #header>
            <div class="panel-header">
              <span class="panel-title">扫描 / 输入生产订单号</span>
            </div>
          </template>
          <div class="search-bar">
            <el-input
              v-model="productionNo"
              placeholder="请扫描或输入生产订单号（如 WORK20261128）"
              clearable
              @keyup.enter="queryOrder"
              class="search-input"
              size="large"
            >
              <template #prefix>
                <el-icon><Tickets /></el-icon>
              </template>
            </el-input>
            <el-button type="primary" :loading="querying" @click="queryOrder" size="large">
              <el-icon><Search /></el-icon>查询
            </el-button>
          </div>
        </el-card>

        <!-- ===== 步骤 2: 显示生产订单信息 + 输入每箱数量 ===== -->
        <el-card v-if="orderInfo" class="panel order-panel" shadow="never">
          <template #header>
            <div class="panel-header">
              <span class="panel-title">生产订单信息 & 设置每箱数量</span>
            </div>
          </template>

          <el-descriptions :column="4" border class="order-info" size="default">
            <el-descriptions-item label="生产订单号">
              <b>{{ orderInfo.billNo }}</b>
            </el-descriptions-item>
            <el-descriptions-item label="产品编码">
              {{ orderInfo.productCode }}
            </el-descriptions-item>
            <el-descriptions-item label="产品名称">
              {{ orderInfo.productName }}
            </el-descriptions-item>
            <el-descriptions-item label="生产数量">
              <span class="mono highlight">{{ orderInfo.orderQty }}</span>
              <span class="unit">{{ orderInfo.unitName }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="车间">{{ orderInfo.workshop || '—' }}</el-descriptions-item>
            <el-descriptions-item label="订单日期">{{ orderInfo.orderDate || '—' }}</el-descriptions-item>
            <el-descriptions-item label="订单状态">
              <el-tag :type="statusTagType(orderInfo.status)">{{ orderInfo.status || '—' }}</el-tag>
            </el-descriptions-item>
          </el-descriptions>

          <div class="box-setting">
            <div class="setting-row">
              <span class="setting-label">每箱数量：</span>
              <el-input-number
                v-model="boxQtyPer"
                :min="1"
                :max="orderInfo.orderQty || 99999"
                :step="10"
                size="large"
              />
              <span class="setting-unit">{{ orderInfo.unitName }}</span>
              <span class="setting-calc">
                预计生成
                <el-tag type="warning" size="large" class="calc-tag">{{ estimatedBoxCount }}</el-tag>
                箱
              </span>
            </div>
          </div>

          <div class="action-bar">
            <el-button type="primary" size="large" :loading="creating" @click="handleCreate">
              <el-icon><Plus /></el-icon>生成装箱明细
            </el-button>
            <el-button size="large" @click="resetAll">
              <el-icon><Refresh /></el-icon>重置
            </el-button>
          </div>
        </el-card>

        <!-- ===== 步骤 3: 创建成功后的预览 ===== -->
        <el-card v-if="createdInbound" class="panel preview-panel" shadow="never">
          <template #header>
            <div class="panel-header">
              <span class="panel-title">装箱明细预览（共 {{ createdInbound.boxCount }} 箱）</span>
              <div class="panel-header-right">
                <el-tag type="success">入库单号：{{ createdInbound.billNo }}</el-tag>
                <el-button type="primary" size="small" @click="goToBind(createdInbound.id)">
                  <el-icon><Connection /></el-icon>去绑箱 →
                </el-button>
              </div>
            </div>
          </template>

          <el-table
            :data="createdInbound.details || []"
            border
            stripe
            size="small"
            height="500"
          >
            <el-table-column label="箱序号" prop="boxNo" width="80" align="center">
              <template #default="{ row }">
                <el-tag size="small" :type="row.boxCode ? 'success' : 'info'">第 {{ row.boxNo }} 箱</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="条码" prop="barcode" width="160">
              <template #default="{ row }">
                <code class="barcode">{{ row.barcode }}</code>
              </template>
            </el-table-column>
            <el-table-column label="料箱编码" width="160">
              <template #default="{ row }">
                <span v-if="row.boxCode" class="bound-box">{{ row.boxCode }}</span>
                <span v-else class="unbound">未绑定</span>
              </template>
            </el-table-column>
            <el-table-column label="物料编码" prop="materialCode" width="140" />
            <el-table-column label="物料名称" prop="materialName" min-width="200" show-overflow-tooltip />
            <el-table-column label="数量" prop="goodQty" width="100" align="right">
              <template #default="{ row }">
                <span class="mono">{{ row.goodQty }}</span>
              </template>
            </el-table-column>
            <el-table-column label="单位" prop="unitCode" width="80" />
            <el-table-column label="生产日期" width="120">
              <template #default="{ row }">
                {{ formatDate(row.productionDate) }}
              </template>
            </el-table-column>
            <el-table-column label="状态" width="100" align="center">
              <template #default="{ row }">
                <el-tag v-if="row.boxCode" type="success" size="small">已绑定</el-tag>
                <el-tag v-else type="info" size="small">未绑定</el-tag>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-tab-pane>

      <!-- ===== Tab 2: 历史记录 ===== -->
      <el-tab-pane label="② 历史记录" name="history">
        <el-card class="panel history-panel" shadow="never">
          <!-- 搜索/筛选 -->
          <div class="history-filter">
            <el-input
              v-model="historyKeyword"
              placeholder="搜索入库单号 / 生产订单号 / 产品编码"
              clearable
              @keyup.enter="loadHistory"
              class="filter-input"
              style="width: 320px"
            >
              <template #prefix><el-icon><Search /></el-icon></template>
            </el-input>
            <el-select
              v-model="historyStatus"
              placeholder="全部状态"
              clearable
              style="width: 150px"
            >
              <el-option label="待装箱" value="draft" />
              <el-option label="绑箱中" value="binding" />
              <el-option label="已绑箱" value="bound" />
              <el-option label="已推送WMS" value="pushed" />
              <el-option label="推送失败" value="failed" />
            </el-select>
            <el-button type="primary" :loading="historyLoading" @click="loadHistory">
              查询
            </el-button>
            <el-button @click="resetHistory">重置</el-button>
          </div>

          <!-- 历史记录表格 -->
          <el-table
            :data="historyList"
            border
            stripe
            height="calc(100vh - 360px)"
            size="default"
            style="margin-top: 12px"
          >
            <el-table-column label="入库单号" prop="billNo" width="240">
              <template #default="{ row }">
                <el-link type="primary" :underline="false">{{ row.billNo }}</el-link>
              </template>
            </el-table-column>
            <el-table-column label="生产订单号" prop="productionNo" width="200" />
            <el-table-column label="产品" min-width="240">
              <template #default="{ row }">
                <div>{{ row.productName || '—' }}</div>
                <div class="sub-text">{{ row.productCode }}</div>
              </template>
            </el-table-column>
            <el-table-column label="箱数 / 已绑" width="140" align="center">
              <template #default="{ row }">
                <span class="mono">{{ row.boundCount ?? 0 }}</span> / {{ row.boxCount ?? 0 }}
              </template>
            </el-table-column>
            <el-table-column label="每箱数量" prop="boxQtyPer" width="100" align="center">
              <template #default="{ row }"><span class="mono">{{ row.boxQtyPer }}</span></template>
            </el-table-column>
            <el-table-column label="状态" width="130" align="center">
              <template #default="{ row }">
                <el-tag :type="historyStatusType(row.status)" effect="light">{{ historyStatusText(row.status) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="创建时间" width="170">
              <template #default="{ row }">
                {{ (row.createTime || '').replace('T', ' ').slice(0, 19) }}
              </template>
            </el-table-column>
            <el-table-column label="WMS推送状态" width="160" align="center">
              <template #default="{ row }">
                <template v-if="getPushTotal(row as BoxInboundHead) === 0">
                  <el-tag type="info" effect="light">无明细</el-tag>
                </template>
                <template v-else>
                  <el-tag
                    :type="getPushTagType(row as BoxInboundHead)"
                    effect="light"
                  >
                    {{ getPushText(row as BoxInboundHead) }}
                  </el-tag>
                  <div v-if="row.wmsTaskNo" class="sub-text" style="margin-top: 2px">
                    {{ row.wmsTaskNo }}
                  </div>
                </template>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="200" align="center" fixed="right">
              <template #default="{ row }">
                <el-button
                  link
                  type="primary"
                  :loading="printingId === row.id"
                  @click="handlePrintSummary(row as BoxInboundHead)"
                >
                  打印汇总
                </el-button>
                <el-button type="primary" link @click="goToBind(row.id)">
                  继续操作
                </el-button>
              </template>
            </el-table-column>
          </el-table>

          <!-- 分页 -->
          <div class="history-pagination">
            <el-pagination
              v-model:current-page="historyPageNum"
              v-model:page-size="historyPageSize"
              :page-sizes="[10, 20, 50]"
              :total="historyTotal"
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="loadHistory"
              @current-change="loadHistory"
            />
          </div>
        </el-card>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Tickets, Plus, Refresh, Connection, Printer } from '@element-plus/icons-vue'
import { boxInboundApi, type ProductionOrder, type BoxInboundHead } from '@/api/boxInbound'

const router = useRouter()

// ============ 页签 ============
const activeTab = ref('create')

// ============ Tab1: 创建入库单 ============
const productionNo = ref('')
const querying = ref(false)
const creating = ref(false)
const orderInfo = ref<ProductionOrder | null>(null)
const boxQtyPer = ref(20)
const createdInbound = ref<BoxInboundHead | null>(null)

const estimatedBoxCount = computed(() => {
  if (!orderInfo.value?.orderQty || !boxQtyPer.value || boxQtyPer.value <= 0) return 0
  return Math.ceil(orderInfo.value.orderQty / boxQtyPer.value)
})

async function queryOrder() {
  if (!productionNo.value.trim()) {
    ElMessage.warning('请输入生产订单号')
    return
  }
  querying.value = true
  try {
    const res = await boxInboundApi.queryProductionOrder(productionNo.value.trim())
    orderInfo.value = res.data
    createdInbound.value = null
    if (orderInfo.value?.orderQty) {
      boxQtyPer.value = Math.max(1, Math.round(orderInfo.value.orderQty / 10))
    }
    ElMessage.success('查询成功')
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e.message || '查询失败')
  } finally {
    querying.value = false
  }
}

async function handleCreate() {
  if (!orderInfo.value) {
    ElMessage.warning('请先查询生产订单')
    return
  }
  if (!boxQtyPer.value || boxQtyPer.value <= 0) {
    ElMessage.warning('每箱数量必须大于0')
    return
  }

  // 确认弹窗：显示拆分参数，避免误操作
  try {
    await ElMessageBox.confirm(
      `<div style="line-height: 1.8">
        <div><b>生产订单号：</b>${orderInfo.value.billNo || productionNo.value.trim()}</div>
        <div><b>产品：</b>${orderInfo.value.productName || '—'} <span style="color:#999;font-size:12px">(${orderInfo.value.productCode || ''})</span></div>
        <div><b>订单总量：</b>${orderInfo.value.orderQty} ${orderInfo.value.unitName || ''}</div>
        <div><b>每箱数量：</b>${boxQtyPer.value}</div>
        <div><b>预计拆分：</b><span style="color:#e6a23c;font-weight:600">${estimatedBoxCount.value} 箱</span></div>
        <div style="color:#999;font-size:12px;margin-top:8px">创建后可在「历史记录」中继续绑箱和推送 WMS</div>
      </div>`,
      '确认生成装箱明细',
      {
        type: 'warning',
        confirmButtonText: '确认生成',
        cancelButtonText: '取消',
        dangerouslyUseHTMLString: true
      }
    )
  } catch {
    return
  }

  creating.value = true
  try {
    const res = await boxInboundApi.create({
      productionNo: productionNo.value.trim(),
      boxQtyPer: boxQtyPer.value
    })
    createdInbound.value = res.data
    ElMessage.success(`已生成 ${createdInbound.value.boxCount} 箱，入库单号：${createdInbound.value.billNo}`)
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e.message || '创建失败')
  } finally {
    creating.value = false
  }
}

function goToBind(id?: string) {
  if (id) {
    router.push({ path: '/task/box-inbound-bind', query: { id } })
  }
}

function resetAll() {
  productionNo.value = ''
  orderInfo.value = null
  boxQtyPer.value = 20
  createdInbound.value = null
}

// ============ Tab2: 历史记录 ============
const historyList = ref<BoxInboundHead[]>([])
const historyTotal = ref(0)
const historyPageNum = ref(1)
const historyPageSize = ref(20)
const historyLoading = ref(false)
const historyKeyword = ref('')
const historyStatus = ref('')
const printingId = ref<string | null>(null)

watch(activeTab, (v) => {
  if (v === 'history') loadHistory()
})

async function loadHistory() {
  historyLoading.value = true
  try {
    const res = await boxInboundApi.page(historyPageNum.value, historyPageSize.value, {
      keyword: historyKeyword.value.trim() || undefined,
      status: historyStatus.value || undefined
    })
    const data: any = res.data
    historyList.value = data.records || []
    historyTotal.value = data.total || 0
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || '加载历史记录失败')
  } finally {
    historyLoading.value = false
  }
}

function resetHistory() {
  historyKeyword.value = ''
  historyStatus.value = ''
  historyPageNum.value = 1
  loadHistory()
}

function historyStatusText(s?: string) {
  const map: Record<string, string> = {
    draft: '待装箱',
    binding: '绑箱中',
    bound: '已绑箱',
    pushed: '已推送WMS',
    failed: '推送失败'
  }
  return map[s || ''] || s || '—'
}

function historyStatusType(s?: string): 'primary' | 'success' | 'warning' | 'info' | 'danger' {
  const map: Record<string, 'primary' | 'success' | 'warning' | 'info' | 'danger'> = {
    draft: 'info',
    binding: 'warning',
    bound: 'success',
    pushed: 'primary',
    failed: 'danger'
  }
  return map[s || ''] || 'info'
}

// ============ WMS 推送状态 ============
function getPushTotal(row: BoxInboundHead): number {
  return row.details?.length ?? 0
}

function getPushCount(row: BoxInboundHead): number {
  return row.details?.filter(d => d.pushed === 1).length ?? 0
}

function getPushText(row: BoxInboundHead): string {
  const total = getPushTotal(row)
  const pushed = getPushCount(row)
  if (total === 0) return '无明细'
  if (pushed === 0) return `未推送 (${total})`
  if (pushed === total) return `全部已推送 (${total})`
  return `推送中 ${pushed}/${total}`
}

function getPushTagType(row: BoxInboundHead): 'primary' | 'success' | 'warning' | 'info' | 'danger' {
  const total = getPushTotal(row)
  const pushed = getPushCount(row)
  if (total === 0) return 'info'
  if (pushed === 0) return 'warning'
  if (pushed === total) return 'success'
  if (row.status === 'failed') return 'danger'
  return 'warning'
}

// ============ 通用 ============
function statusTagType(status?: string) {
  if (!status) return 'info'
  if (status.includes('已')) return 'success'
  if (status.includes('未') || status.includes('计划')) return 'warning'
  if (status.includes('关闭')) return 'danger'
  return 'info'
}

function formatDate(d?: string) {
  if (!d) return '—'
  return d.slice(0, 10)
}

// ============ BarTender 打印 ============
async function handlePrintSummary(row: BoxInboundHead) {
  try {
    await ElMessageBox.confirm(
      `确认打印入库单 <b>${row.billNo}</b> 的汇总标签？`,
      '打印汇总标签',
      { type: 'info', confirmButtonText: '确认打印', cancelButtonText: '取消', dangerouslyUseHTMLString: true }
    )
  } catch {
    return
  }
  printingId.value = row.id
  try {
    const res = await boxInboundApi.printSummary(row.id)
    const r = res.data
    if (r?.success) {
      ElMessage.success(`打印任务已发送到打印机`)
    } else {
      ElMessage.error(r?.message || '打印失败')
    }
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || '打印接口异常')
  } finally {
    printingId.value = null
  }
}
</script>

<style lang="scss" scoped>
.box-inbound-create-page {
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.panel {
  .panel-header {
    display: flex;
    justify-content: space-between;
    align-items: center;

    .panel-title {
      font-size: 16px;
      font-weight: 600;
    }

    .panel-header-right {
      display: flex;
      gap: 8px;
      align-items: center;
    }
  }
}

.search-bar {
  display: flex;
  gap: 12px;
  align-items: center;

  .search-input {
    flex: 1;
    max-width: 600px;
  }
}

.order-info {
  margin-bottom: 20px;

  .mono.highlight {
    font-size: 18px;
    font-weight: 600;
    color: var(--el-color-primary);
  }

  .unit {
    margin-left: 4px;
    color: var(--el-text-color-secondary);
  }
}

.box-setting {
  background: var(--el-fill-color-light);
  padding: 16px 20px;
  border-radius: 8px;
  margin-bottom: 20px;

  .setting-row {
    display: flex;
    align-items: center;
    gap: 12px;
    margin-bottom: 12px;

    &:last-child {
      margin-bottom: 0;
    }

    .setting-label {
      min-width: 120px;
      font-weight: 500;
      color: var(--el-text-color-primary);
    }

    .setting-unit {
      color: var(--el-text-color-secondary);
    }

    .setting-calc {
      margin-left: 24px;
      color: var(--el-text-color-secondary);
      font-size: 14px;

      .calc-tag {
        margin: 0 4px;
      }
    }

    .location-input {
      width: 240px;
    }
  }
}

.action-bar {
  display: flex;
  gap: 12px;
  justify-content: center;
  padding-top: 8px;
  border-top: 1px solid var(--el-border-color-lighter);
}

.barcode {
  font-family: monospace;
  background: var(--el-color-info-light-9);
  padding: 2px 6px;
  border-radius: 4px;
  font-size: 13px;
}

.bound-box {
  color: var(--el-color-success);
  font-weight: 500;
}

.unbound {
  color: var(--el-text-color-secondary);
  font-style: italic;
}

.mono {
  font-family: 'Consolas', 'Monaco', monospace;
}

/* 历史记录 */
.history-filter {
  display: flex;
  gap: 12px;
  align-items: center;
  flex-wrap: wrap;
}

.history-pagination {
  display: flex;
  justify-content: flex-end;
  padding-top: 12px;
}

.sub-text {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
