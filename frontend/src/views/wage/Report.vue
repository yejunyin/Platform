<template>
  <div class="page-container">
    <div class="card-box">
      <div class="industrial-panel__title">
        <span class="industrial-panel__bar" />
        生产汇报单查询
        <span class="crud-tip">输入汇报单编号，实时从金蝶查询明细</span>
      </div>

      <el-tabs v-model="activeTab" class="main-tabs" @tab-change="onTabChange">
        <!-- ========== 页签1：汇报单查询 ========== -->
        <el-tab-pane label="汇报单查询" name="query">
          <div class="toolbar">
            <el-input
              ref="billNoInputRef"
              v-model="query.billNo"
              placeholder="扫码或输入汇报单编号，回车自动报工"
              clearable
              class="ipt kw"
              @keyup.enter="onScanOrEnter"
            />
            <el-button class="btn-primary" :loading="loading" @click="load">仅查询</el-button>
            <el-button class="btn-success" :disabled="rows.length === 0 || reporting" :loading="reporting" @click="onOneClickReport">
              一键报工
            </el-button>
            <span class="hint" v-if="rows.length > 0">共 {{ rows.length }} 条分录</span>
          </div>

          <template v-if="rows.length > 0">
            <div class="report-header">
              <div class="header-item"><span class="label">汇报单编号</span><span class="value">{{ header.reportBillNo }}</span></div>
              <div class="header-item"><span class="label">汇报日期</span><span class="value">{{ header.reportDate }}</span></div>
              <div class="header-item"><span class="label">生产订单号</span><span class="value">{{ header.moBillNo }}</span></div>
              <div class="header-item"><span class="label">车间</span><span class="value">{{ header.workshop || '—' }}</span></div>
              <div class="header-item">
                <span class="label">单据状态</span>
                <span :class="['status-tag', docStatusClass(header.docStatus)]">{{ header.docStatus || '—' }}</span>
              </div>
            </div>

            <el-table :data="rows" v-loading="loading" border stripe class="data-table">
              <el-table-column label="物料编码" prop="materialCode" width="140" />
              <el-table-column label="物料名称" prop="materialName" min-width="220" show-overflow-tooltip>
                <template #default="{ row }">{{ row.materialName || '—' }}</template>
              </el-table-column>
              <el-table-column label="数量" prop="reportQty" width="110" align="right">
                <template #default="{ row }">{{ fmt(row.reportQty) }}</template>
              </el-table-column>
              <el-table-column label="单位" prop="unitName" width="80">
                <template #default="{ row }">{{ row.unitName || '—' }}</template>
              </el-table-column>
              <el-table-column label="车间" prop="workshop" width="140">
                <template #default="{ row }">{{ row.workshop || '—' }}</template>
              </el-table-column>
            </el-table>
          </template>

          <el-empty v-else-if="searched && !loading" description="未查询到该汇报单，请确认编号是否正确" />
          <el-empty v-else description="请输入汇报单编号后点击查询" />

          <!-- 当天报工历史（默认展示） -->
          <div class="today-history">
            <div class="today-title">
              <span>今日报工（{{ todayStr }}）</span>
              <span class="count-tag">{{ todayHistoryRows.length }} 张</span>
            </div>
            <el-table :data="todayHistoryRows" v-loading="todayHistoryLoading" border stripe class="data-table" max-height="280">
              <el-table-column label="汇报单编号" min-width="180">
                <template #default="{ row }">
                  <span class="bill-no" @click="viewInQuery(row.billNo)">{{ row.billNo }}</span>
                </template>
              </el-table-column>

              <el-table-column label="物料编码" min-width="200">
                <template #default="{ row }">
                  <template v-if="row.materialCodes && row.materialCodes.length > 0">
                    <div class="mat-names">
                      <span v-for="(code, i) in row.materialCodes" :key="code" class="mat-name-item">
                        {{ code }}
                      </span>
                    </div>
                  </template>
                  <span v-else class="mat-empty">—</span>
                </template>
              </el-table-column>

              <el-table-column label="物料名称" min-width="240">
                <template #default="{ row }">
                  <template v-if="row.materialNames && row.materialNames.length > 0">
                    <div class="mat-names">
                      <span v-for="(name, i) in row.materialNames" :key="i" class="mat-name-item">
                        {{ name || row.materialCodes?.[i] || '' }}
                      </span>
                    </div>
                  </template>
                  <span v-else class="mat-empty">—</span>
                </template>
              </el-table-column>

              <el-table-column label="产品数量" width="110" align="right">
                <template #default="{ row }">
                  <template v-if="row.materialQtys && row.materialQtys.length > 0">
                    <div class="mat-names">
                      <span v-for="(qty, i) in row.materialQtys" :key="i" class="mat-name-item">
                        {{ fmt(qty) }}
                      </span>
                    </div>
                  </template>
                  <span v-else class="mat-empty">—</span>
                </template>
              </el-table-column>

              <el-table-column label="计件复核条数" prop="paystatCount" width="110" align="right">
                <template #default="{ row }">{{ row.paystatCount ?? 0 }}</template>
              </el-table-column>
              <el-table-column label="操作人" prop="operator" width="100">
                <template #default="{ row }">{{ row.operator || '—' }}</template>
              </el-table-column>
              <el-table-column label="报工时间" prop="createTime" width="170">
                <template #default="{ row }">{{ row.createTime || '—' }}</template>
              </el-table-column>
              <el-table-column label="备注" prop="remark" min-width="200" show-overflow-tooltip>
                <template #default="{ row }">{{ row.remark || '—' }}</template>
              </el-table-column>
            </el-table>
            <el-empty v-if="!todayHistoryLoading && todayHistoryRows.length === 0" description="今日暂无报工记录" :image-size="60" />
          </div>
        </el-tab-pane>

        <!-- ========== 页签2：历史报工 ========== -->
        <el-tab-pane label="历史报工" name="history">
          <div class="toolbar">
            <el-input
              v-model="historyQuery.keyword"
              placeholder="输入汇报单编号搜索"
              clearable
              class="ipt kw"
              @keyup.enter="loadHistory"
            />
            <el-button class="btn-primary" :loading="historyLoading" @click="loadHistory">查询</el-button>
            <el-button @click="onResetHistory">重置</el-button>
          </div>

          <el-table :data="historyRows" v-loading="historyLoading" border stripe class="data-table">
            <el-table-column label="汇报单编号" prop="billNo" min-width="180">
              <template #default="{ row }">
                <span class="bill-no" @click="viewInQuery(row.billNo)">{{ row.billNo }}</span>
              </template>
            </el-table-column>

            <el-table-column label="物料编码" min-width="200">
              <template #default="{ row }">
                <template v-if="row.materialCodes && row.materialCodes.length > 0">
                  <div class="mat-names">
                    <span v-for="(code, i) in row.materialCodes" :key="code" class="mat-name-item">
                      {{ code }}
                    </span>
                  </div>
                </template>
                <span v-else class="mat-empty">—</span>
              </template>
            </el-table-column>

            <el-table-column label="物料名称" min-width="240">
              <template #default="{ row }">
                <template v-if="row.materialNames && row.materialNames.length > 0">
                  <div class="mat-names">
                    <span v-for="(name, i) in row.materialNames" :key="i" class="mat-name-item">
                      {{ name || row.materialCodes?.[i] || '' }}
                    </span>
                  </div>
                </template>
                <span v-else class="mat-empty">—</span>
              </template>
            </el-table-column>

            <el-table-column label="产品数量" width="110" align="right">
              <template #default="{ row }">
                <template v-if="row.materialQtys && row.materialQtys.length > 0">
                  <div class="mat-names">
                    <span v-for="(qty, i) in row.materialQtys" :key="i" class="mat-name-item">
                      {{ fmt(qty) }}
                    </span>
                  </div>
                </template>
                <span v-else class="mat-empty">—</span>
              </template>
            </el-table-column>

            <el-table-column label="计件复核条数" prop="paystatCount" width="110" align="right">
              <template #default="{ row }">{{ row.paystatCount ?? 0 }}</template>
            </el-table-column>
            <el-table-column label="操作人" prop="operator" width="100">
              <template #default="{ row }">{{ row.operator || '—' }}</template>
            </el-table-column>
            <el-table-column label="报工时间" prop="createTime" width="170">
              <template #default="{ row }">{{ row.createTime || '—' }}</template>
            </el-table-column>
            <el-table-column label="备注" prop="remark" min-width="200" show-overflow-tooltip>
              <template #default="{ row }">{{ row.remark || '—' }}</template>
            </el-table-column>
          </el-table>

          <el-pagination
            v-model:current-page="historyPage.pageNum"
            v-model:page-size="historyPage.pageSize"
            :total="historyPage.total"
            :page-sizes="[10, 20, 50, 100]"
            layout="total, sizes, prev, pager, next, jumper"
            class="pagination"
            @size-change="loadHistory"
            @current-change="loadHistory"
          />
        </el-tab-pane>
      </el-tabs>
    </div>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, computed, watch, onMounted, nextTick } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  queryReportByBillNo,
  doReport,
  queryReportHistory,
  type ReportRow,
  type ReportHistoryItem,
} from '@/api/wage/report'

// ======== 页签状态 ========
const activeTab = ref<'query' | 'history'>('query')

// ======== 页签1：汇报单查询 ========
const loading = ref(false)
const reporting = ref(false)
const searched = ref(false)
const rows = ref<ReportRow[]>([])
const query = reactive({ billNo: '' })
const billNoInputRef = ref<InstanceType<typeof import('element-plus').ElInput> | null>(null)

/** 强制让扫码输入框获得焦点（连续 nextTick 兜底，应对 el-tabs 延迟渲染） */
function focusInput() {
  nextTick(() => {
    billNoInputRef.value?.focus()
    nextTick(() => billNoInputRef.value?.focus())
  })
}

/** 页面加载时自动聚焦扫码输入框，方便扫码枪直接使用 */
onMounted(() => {
  focusInput()
  loadTodayHistory()
})

/** 切回「汇报单查询」页签时，自动聚焦扫码输入框 */
watch(activeTab, (tab) => {
  if (tab === 'query') focusInput()
})

/** 今天的日期字符串 yyyy-MM-dd */
const todayStr = new Date().toISOString().slice(0, 10)

/** 今日报工历史（默认展示） */
const todayHistoryLoading = ref(false)
const todayHistoryRows = ref<ReportHistoryItem[]>([])

async function loadTodayHistory() {
  todayHistoryLoading.value = true
  try {
    const { data } = await queryReportHistory({ createDate: todayStr, pageNum: 1, pageSize: 50 })
    todayHistoryRows.value = data?.list || []
  } catch {
    todayHistoryRows.value = []
  } finally {
    todayHistoryLoading.value = false
  }
}

/**
 * 扫码枪/回车触发：查询 → 成功则自动一键报工（跳过确认弹窗）
 * 手工点"仅查询"按钮则只查不报工
 */
async function onScanOrEnter() {
  const billNo = query.billNo.trim()
  if (!billNo) return
  loading.value = true
  searched.value = true
  try {
    const { data } = await queryReportByBillNo(billNo)
    rows.value = data || []
    if (rows.value.length === 0) {
      ElMessage.info('未查询到该汇报单')
      return
    }
    // 查询成功 → 直接自动执行一键报工（静默，无弹窗）
    await doReportSilently(billNo)
  } catch (e: any) {
    ElMessage.error('查询失败：' + (e?.message || e))
    rows.value = []
  } finally {
    loading.value = false
    // 扫码完成后清空输入框并重新聚焦，准备下一张单
    query.billNo = ''
    focusInput()
  }
}

/** 静默一键报工（无确认弹窗，扫码自动流程使用） */
async function doReportSilently(billNo: string) {
  reporting.value = true
  try {
    const { data } = await doReport(billNo)
    const count = data?.payStatCount ?? 0
    ElMessage.success(`自动报工完成：${billNo} → ${count} 条复核明细`)
    loadTodayHistory()
  } catch (e: any) {
    ElMessage.error('自动报工失败：' + (e?.message || e))
  } finally {
    reporting.value = false
  }
}

// ======== 页签2：历史报工 ========
const historyLoading = ref(false)
const historyRows = ref<ReportHistoryItem[]>([])
const historyQuery = reactive({ keyword: '' })
const historyPage = reactive({ pageNum: 1, pageSize: 20, total: 0 })

// ======== 查询页签逻辑 ========
const header = computed(() => {
  if (rows.value.length === 0) return {} as ReportRow
  return rows.value[0]
})

function fmt(v?: number) {
  if (v === null || v === undefined) return '—'
  return Number(v).toFixed(2)
}

function docStatusClass(s?: string) {
  if (s === 'C' || s === '已审核') return 'ok'
  if (s === 'A' || s === '创建') return 'wait'
  if (s === 'B' || s === '审核中') return 'review'
  if (s === 'D' || s === '重新审核') return 'reject'
  return ''
}

async function load() {
  if (!query.billNo.trim()) {
    ElMessage.warning('请输入汇报单编号')
    return
  }
  loading.value = true
  searched.value = true
  try {
    const { data } = await queryReportByBillNo(query.billNo.trim())
    rows.value = data || []
    if (rows.value.length === 0) {
      ElMessage.info('未查询到该汇报单')
    }
  } catch (e: any) {
    ElMessage.error('查询失败：' + (e?.message || e))
    rows.value = []
  } finally {
    loading.value = false
  }
}

async function onOneClickReport() {
  const billNo = query.billNo.trim()
  if (!billNo) return
  try {
    await ElMessageBox.confirm(
      `确认对汇报单「${billNo}」执行一键报工？将按工序→小组→组员拆分明细，单价在复核环节自动带出。`,
      '一键报工确认',
      { type: 'warning', confirmButtonText: '确认报工', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  reporting.value = true
  try {
    const { data } = await doReport(billNo)
    const count = data?.payStatCount ?? 0
    ElMessage.success(`一键报工完成，生成 ${count} 条计件复核记录（单价复核时自动带出）`)
    loadTodayHistory()
  } catch (e: any) {
    ElMessage.error('一键报工失败：' + (e?.message || e))
  } finally {
    reporting.value = false
  }
}

// ======== 历史页签逻辑 ========
async function loadHistory() {
  historyLoading.value = true
  try {
    const { data } = await queryReportHistory({
      keyword: historyQuery.keyword.trim() || undefined,
      pageNum: historyPage.pageNum,
      pageSize: historyPage.pageSize,
    })
    historyRows.value = data?.list || []
    historyPage.total = data?.total || 0
    historyPage.pageNum = data?.pageNum || 1
    historyPage.pageSize = data?.pageSize || 20
  } catch (e: any) {
    ElMessage.error('查询历史报工失败：' + (e?.message || e))
    historyRows.value = []
  } finally {
    historyLoading.value = false
  }
}

function onResetHistory() {
  historyQuery.keyword = ''
  historyPage.pageNum = 1
  loadHistory()
}

/** 点击历史记录中的汇报单编号，跳转到查询页签并自动查询 */
function viewInQuery(billNo?: string) {
  if (!billNo) return
  query.billNo = billNo
  activeTab.value = 'query'
  // 等待页签切换后再查询 + 重新聚焦扫码框
  setTimeout(() => {
    load()
    focusInput()
  }, 50)
}

/** 切换页签时加载历史数据（仅首次） */
let historyLoaded = false
function onTabChange(name: string | number) {
  if (name === 'history' && !historyLoaded) {
    loadHistory()
    historyLoaded = true
  }
}
</script>

<style scoped lang="scss">
.crud-tip {
  margin-left: 12px;
  font-size: 12px;
  color: $text-secondary;
  font-weight: normal;
}
.main-tabs {
  margin-top: -8px;
  :deep(.el-tabs__content) {
    padding-top: 16px;
  }
}
.toolbar {
  display: flex;
  gap: 10px;
  margin-bottom: 14px;
  flex-wrap: wrap;
  align-items: center;
}
.ipt { width: 160px; }
.kw { width: 240px; }
.hint {
  color: $text-secondary;
  font-size: 13px;
}

.btn-success {
  background: $success-color;
  border-color: $success-color;
  color: #fff;
  &:hover:not(:disabled) {
    opacity: 0.9;
  }
}

.report-header {
  display: flex;
  gap: 24px;
  padding: 12px 16px;
  margin-bottom: 12px;
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid $border-light;
  border-radius: 4px;
  flex-wrap: wrap;
}
.header-item {
  display: flex;
  align-items: center;
  gap: 6px;
  .label {
    color: $text-secondary;
    font-size: 12px;
  }
  .value {
    color: $text-primary;
    font-weight: 600;
  }
}

.status-tag {
  display: inline-block;
  padding: 2px 10px;
  font-size: 12px;
  border: 1px solid;
  &.ok {
    color: $success-color;
    border-color: $success-color;
    background: rgba(0, 255, 148, 0.08);
  }
  &.wait {
    color: $warning-color;
    border-color: $warning-color;
    background: rgba(255, 176, 32, 0.08);
  }
  &.review {
    color: #16b8ff;
    border-color: #16b8ff;
    background: rgba(22, 184, 255, 0.08);
  }
  &.reject {
    color: $danger-color;
    border-color: $danger-color;
    background: rgba(255, 61, 90, 0.08);
  }
}

.bill-no {
  color: var(--el-color-primary);
  cursor: pointer;
  text-decoration: underline;
  &:hover {
    opacity: 0.8;
  }
}

.mat-names {
  display: flex;
  flex-direction: column;
  gap: 1px;
  font-size: 12px;
  color: $text-primary;
  line-height: 1.5;
}
.mat-name-item {
  display: block;
}
.mat-empty {
  color: $text-secondary;
}

/* 今日报工历史 */
.today-history {
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px dashed $border-light;
}
.today-title {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
  font-size: 14px;
  font-weight: 600;
  color: $text-primary;
}
.count-tag {
  padding: 1px 10px;
  font-size: 12px;
  border-radius: 10px;
  background: rgba(64, 158, 255, 0.12);
  color: var(--el-color-primary);
}
.compact :deep(.el-table__cell) {
  padding: 3px 0;
  font-size: 12px;
}

.pagination {
  margin-top: 14px;
  display: flex;
  justify-content: flex-end;
}
</style>
