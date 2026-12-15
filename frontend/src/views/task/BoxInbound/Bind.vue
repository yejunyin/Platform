<template>
  <div class="box-inbound-bind-page">
    <!-- ===== 顶部: 入库单选择 / 基本信息 ===== -->
    <el-card class="panel top-panel" shadow="never">
      <div class="top-content">
        <div class="back-btn">
          <el-button @click="goBack">
            <el-icon><ArrowLeft /></el-icon>返回创建页
          </el-button>
        </div>

        <div class="select-area">
          <span class="select-label">入库单：</span>
          <el-select
            v-model="selectedInboundId"
            filterable
            placeholder="选择入库单 或 输入入库单号/生产订单号搜索"
            style="width: 500px"
            @change="loadInboundDetail"
            @visible-change="handleSelectVisible"
          >
            <el-option
              v-for="item in inboundList"
              :key="item.id"
              :value="item.id"
              :label="`${item.billNo} - ${item.productionNo} - ${item.productName || ''} (${item.boundCount}/${item.boxCount})`"
            />
          </el-select>
          <el-button :loading="loadingList" @click="refreshList">
            <el-icon><Refresh /></el-icon>
          </el-button>
        </div>

        <div class="status-area" v-if="currentInbound">
          <el-tag :type="statusTagType(currentInbound.status)" effect="dark" size="large">
            {{ statusText(currentInbound.status) }}
          </el-tag>
        </div>
      </div>
    </el-card>

    <!-- ===== 入库单基本信息 ===== -->
    <el-card v-if="currentInbound" class="panel info-panel" shadow="never">
      <template #header>
        <div class="panel-header">
          <span class="panel-title">入库单基本信息</span>
          <div class="panel-header-right">
            <el-button :loading="printingSummary" @click="handlePrintSummary">
              <el-icon><Printer /></el-icon>打印汇总标签
            </el-button>
            <el-button :loading="printingAllDetail" type="primary" @click="handlePrintDetailAll">
              <el-icon><Printer /></el-icon>打印全部明细标签
            </el-button>
          </div>
        </div>
      </template>
      <el-descriptions :column="6" border size="small">
        <el-descriptions-item label="入库单号">
          <b>{{ currentInbound.billNo }}</b>
        </el-descriptions-item>
        <el-descriptions-item label="生产订单号">{{ currentInbound.productionNo }}</el-descriptions-item>
        <el-descriptions-item label="产品编码">{{ currentInbound.productCode }}</el-descriptions-item>
        <el-descriptions-item label="产品名称">{{ currentInbound.productName }}</el-descriptions-item>
        <el-descriptions-item label="订单总量">
          <span class="mono">{{ currentInbound.orderTotalQty }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="每箱数量">
          <span class="mono">{{ currentInbound.boxQtyPer }}</span>
        </el-descriptions-item>
        <el-descriptions-item label="总箱数">
          <el-tag size="small">{{ currentInbound.boxCount }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="已绑箱">
          <el-tag :type="currentInbound.boundCount >= currentInbound.boxCount ? 'success' : 'warning'" size="small">
            {{ currentInbound.boundCount }} / {{ currentInbound.boxCount }}
          </el-tag>
        </el-descriptions-item>
      </el-descriptions>
    </el-card>

    <!-- ===== 绑定操作区 ===== -->
    <el-card v-if="currentInbound" class="panel bind-panel" shadow="never">
      <template #header>
        <div class="panel-header">
          <span class="panel-title">三步连扫：料箱 → 条码（自动绑定） → 库位（自动推送）</span>
        </div>
      </template>

      <div class="scan-area">
        <div class="scan-row">
          <span class="scan-label">①料箱编码：</span>
          <el-input
            ref="boxInputRef"
            v-model="scanBoxCode"
            placeholder="扫料箱编码（回车暂存）"
            size="large"
            clearable
            @keyup.enter="handleBoxScan"
            class="scan-input"
          />
          <el-tag v-if="scanBoxCode" type="primary" effect="dark" class="held-tag">
            已暂存：{{ scanBoxCode }}
          </el-tag>
        </div>
        <div class="scan-row">
          <span class="scan-label">②条码：</span>
          <el-input
            ref="barcodeInputRef"
            v-model="scanBarcode"
            placeholder="扫产品条码（回车自动匹配装箱明细并绑定料箱）"
            size="large"
            clearable
            @keyup.enter="handleBarcodeScan"
            class="scan-input"
          />
        </div>
        <div class="scan-row">
          <span class="scan-label">③库位：</span>
          <el-input
            ref="locationInputRef"
            v-model="scanSourceLocation"
            placeholder="扫 PDA 库位码（回车自动推送到 WMS）"
            size="large"
            clearable
            @keyup.enter="handleLocationScan"
            class="scan-input"
          />
        </div>

        <!-- 连扫提示 -->
        <div class="auto-tip">
          <el-alert type="info" :closable="false" show-icon>
            <template #title>
              <b>三步连扫：</b>①料箱 → ②条码（自动绑定） → ③库位（自动推送刚绑定的箱到 WMS）。推送完成后清空，等待下一轮。
            </template>
          </el-alert>
        </div>
      </div>

      <!-- 绑定 & 推送进度 -->
      <div class="progress-area">
        <div class="progress-text">
          绑定：{{ currentInbound.boundCount }} / {{ currentInbound.boxCount }}
          <span class="divider">|</span>
          已推送：<b class="text-pushed">{{ pushedCount }}</b> / {{ currentInbound.boxCount }}
          <span v-if="nextUnboundBox" class="next-tip">
            → 下一个待绑定：<b>第 {{ nextUnboundBox }} 箱</b>
          </span>
          <span v-if="nextBoundNotPushedBox" class="next-tip-push">
            → 下一个待推送：<b class="text-pushable">第 {{ nextBoundNotPushedBox }} 箱</b>
          </span>
        </div>
        <el-progress
          :percentage="Math.round((pushedCount / currentInbound.boxCount) * 100)"
          :status="pushedCount >= currentInbound.boxCount ? 'success' : ''"
          :stroke-width="14"
        />
      </div>
    </el-card>

    <!-- ===== 装箱明细表格（每行可单独推送） ===== -->
    <el-card v-if="currentInbound" class="panel detail-panel" shadow="never">
      <template #header>
        <div class="panel-header">
          <span class="panel-title">② 装箱明细（每行可单独推送）</span>
          <div class="panel-header-right">
            <el-tag v-if="notPushedBoundCount > 0" type="warning">
              {{ notPushedBoundCount }} 箱已绑定待推送
            </el-tag>
            <el-tag v-else-if="currentInbound.boundCount > 0" type="success">全部已推送</el-tag>
            <el-tag v-else type="info">暂无绑定</el-tag>
          </div>
        </div>
      </template>

      <el-table
        :data="currentInbound.details || []"
        border
        stripe
        height="420"
        size="small"
      >
        <el-table-column label="箱序号" prop="boxNo" width="80" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.pushed === 1 ? 'primary' : row.boxCode ? 'success' : 'info'" effect="plain">
              #{{ row.boxNo }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="料箱编码" width="160">
          <template #default="{ row }">
            <el-input
              v-if="!row.boxCode"
              v-model="row._editBoxCode"
              placeholder="待绑定"
              size="small"
              clearable
              @keyup.enter="manualBindBox(row)"
            />
            <span v-else class="bound-box">{{ row.boxCode }}</span>
          </template>
        </el-table-column>
        <el-table-column label="条码" width="160">
          <template #default="{ row }">
            <code class="barcode">{{ row.barcode }}</code>
          </template>
        </el-table-column>
        <el-table-column label="物料编码" prop="materialCode" width="140" />
        <el-table-column label="物料名称" prop="materialName" min-width="200" show-overflow-tooltip />
        <el-table-column label="数量" prop="goodQty" width="100" align="right">
          <template #default="{ row }">
            <span class="mono">{{ row.goodQty }}</span>
          </template>
        </el-table-column>
        <el-table-column label="单位" prop="unitCode" width="70" />
        <el-table-column label="WMS推送状态" width="180" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.pushed === 1" type="success" size="small" effect="light">已推送 WMS</el-tag>
            <el-tag v-else-if="row.boxCode" type="warning" size="small" effect="light">已绑定待推送</el-tag>
            <el-tag v-else type="info" size="small" effect="light">未绑定</el-tag>
            <div v-if="row.pushed === 1 && row.sourceLocation" class="sub-text" style="margin-top: 2px">
              库位: {{ row.sourceLocation }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" align="center" fixed="right">
          <template #default="{ row }">
            <el-button
              link
              type="primary"
              size="small"
              :loading="printingBox === (row as BoxInboundDetail).boxNo"
              @click="handlePrintDetail(row as BoxInboundDetail)"
            >
              <el-icon><Printer /></el-icon>打印标签
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- ===== 底部操作栏 ===== -->
    <div v-if="currentInbound" class="footer-bar">
      <el-button @click="goBack">返回创建页</el-button>
    </div>

    <!-- ===== 空状态 ===== -->
    <el-empty v-if="!currentInbound" description="请选择或创建一个按箱入库单">
      <el-button type="primary" @click="goBack">去创建入库单</el-button>
    </el-empty>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, nextTick } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Tickets, Plus, Refresh, Connection, ArrowLeft, Printer } from '@element-plus/icons-vue'
import { boxInboundApi, type BoxInboundHead, type BoxInboundDetail } from '@/api/boxInbound'

const router = useRouter()
const route = useRoute()

// ============ 状态 ============
const selectedInboundId = ref<string | null>(null)
const inboundList = ref<BoxInboundHead[]>([])
const loadingList = ref(false)
const currentInbound = ref<BoxInboundHead | null>(null)
const pushingBox = ref<number | null>(null)
const printingSummary = ref(false)
const printingAllDetail = ref(false)
const printingBox = ref<number | null>(null)

// 扫描
const scanBoxCode = ref('')
const scanBarcode = ref('')
const scanSourceLocation = ref('')
const boundBoxNo = ref<number | null>(null)  // ②扫完条码绑定后记住的那箱，③扫完库位自动推

// 输入框 ref
const boxInputRef = ref()
const barcodeInputRef = ref()
const locationInputRef = ref()

// ============ 计算属性 ============
const details = computed<BoxInboundDetail[]>(() => currentInbound.value?.details || [])

const unboundList = computed(() => details.value.filter(d => !d.boxCode))

const nextUnboundBox = computed(() => unboundList.value.length > 0 ? unboundList.value[0].boxNo : null)

const notPushedBoundList = computed(() => details.value.filter(d => d.boxCode && d.pushed !== 1))

const notPushedBoundCount = computed(() => notPushedBoundList.value.length)

const nextBoundNotPushedBox = computed(() => notPushedBoundList.value.length > 0 ? notPushedBoundList.value[0].boxNo : null)

const pushedCount = computed(() => details.value.filter(d => d.pushed === 1).length)

// ============ 生命周期 ============
onMounted(async () => {
  const queryId = route.query.id
  await refreshList()
  if (queryId) {
    // route.query.id 可能是 string | string[]，统一取第一个字符串
    selectedInboundId.value = Array.isArray(queryId) ? queryId[0] : queryId
    await loadInboundDetail()
  }
  await nextTick()
  boxInputRef.value?.focus()
})

// ============ 方法 ============
async function refreshList() {
  loadingList.value = true
  try {
    const res = await boxInboundApi.page(1, 50, { keyword: '' })
    inboundList.value = res.data.records || []
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || '加载列表失败')
  } finally {
    loadingList.value = false
  }
}

function handleSelectVisible(visible: boolean) {
  if (visible) refreshList()
}

async function loadInboundDetail() {
  if (!selectedInboundId.value) {
    currentInbound.value = null
    return
  }
  try {
    const res = await boxInboundApi.getById(selectedInboundId.value)
    currentInbound.value = res.data
    if (currentInbound.value.details) {
      currentInbound.value.details.forEach(d => {
        (d as any)._editBoxCode = d.boxCode || ''
      })
      // 自动回填上次推送时存的 sourceLocation（重试推送不用重扫）
      const firstWithLoc = currentInbound.value.details.find(
        (d: any) => d.sourceLocation && d.sourceLocation.trim()
      )
      if (firstWithLoc && !scanSourceLocation.value) {
        scanSourceLocation.value = (firstWithLoc as any).sourceLocation
      }
    }
    ElMessage.success('加载成功')
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || '加载失败')
  }
}

// ① 扫料箱编码 → 暂存，焦点自动移到条码输入
function handleBoxScan() {
  const boxCode = scanBoxCode.value.trim()
  if (!boxCode || !currentInbound.value) return
  ElMessage.success(`料箱编码 ${boxCode} 已暂存，请扫条码`)
  nextTick(() => barcodeInputRef.value?.focus())
}

// ② 扫条码 → 匹配装箱明细 → 自动绑定暂存料箱 → 记住 boxNo → 焦点移到库位码输入
async function handleBarcodeScan() {
  const boxCode = scanBoxCode.value.trim()
  const barcode = scanBarcode.value.trim()
  if (!boxCode) {
    ElMessage.warning('请先扫料箱编码')
    scanBarcode.value = ''
    await nextTick(); boxInputRef.value?.focus()
    return
  }
  if (!barcode) return
  if (!currentInbound.value) return

  const match = details.value.find(d => d.barcode === barcode)
  if (!match) {
    ElMessage.error(`条码 ${barcode} 在本入库单中未找到对应装箱明细`)
    scanBarcode.value = ''
    await nextTick(); barcodeInputRef.value?.focus()
    return
  }
  if (match.pushed === 1) {
    ElMessage.warning(`第 ${match.boxNo} 箱已推送 WMS`)
    scanBarcode.value = ''
    await nextTick(); barcodeInputRef.value?.focus()
    return
  }

  try {
    await boxInboundApi.bindBoxCode(currentInbound.value.id, match.boxNo, boxCode)
    boundBoxNo.value = match.boxNo   // 记住，③步推送用
    ElMessage.success(`第 ${match.boxNo} 箱（${barcode}）已绑定料箱 ${boxCode}，请扫库位码推送`)
    await loadInboundDetail()
    await nextTick(); locationInputRef.value?.focus()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || '绑定失败')
    scanBarcode.value = ''
    await nextTick(); barcodeInputRef.value?.focus()
  }
}

// ③ 扫 PDA 库位码 → 自动推送刚绑定的那箱到 WMS → 成功后清空等待下一轮
async function handleLocationScan() {
  const loc = scanSourceLocation.value.trim()
  if (!loc || !currentInbound.value) return
  if (!boundBoxNo.value) {
    ElMessage.warning('请先扫料箱和条码完成绑定')
    scanSourceLocation.value = ''
    await nextTick(); boxInputRef.value?.focus()
    return
  }

  pushingBox.value = boundBoxNo.value
  try {
    const res = await boxInboundApi.pushSingleBox(currentInbound.value.id, boundBoxNo.value, loc)
    const result = res.data
    ElMessage.success(`第 ${boundBoxNo.value} 箱推送成功！WMS任务号：${result.wmsTaskNo || '—'}`)
    // 三连扫完成，全清空等待下一轮
    scanBoxCode.value = ''
    scanBarcode.value = ''
    scanSourceLocation.value = ''
    boundBoxNo.value = null
    await loadInboundDetail()
    await nextTick(); boxInputRef.value?.focus()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || '推送失败')
    // 推送失败不清空状态，用户改好库位码可以重扫
    scanSourceLocation.value = ''
    await nextTick(); locationInputRef.value?.focus()
  } finally {
    pushingBox.value = null
  }
}

async function manualBindBox(row: any) {
  if (!currentInbound.value) return
  const boxCode = (row._editBoxCode || '').trim()
  if (!boxCode) {
    ElMessage.warning('请输入料箱编码')
    return
  }
  try {
    await boxInboundApi.bindBoxCode(currentInbound.value.id, row.boxNo, boxCode)
    ElMessage.success(`第 ${row.boxNo} 箱绑定成功`)
    await loadInboundDetail()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || '绑定失败')
  }
}

// 单箱推送（每次推送必须扫库位码）
async function handlePushSingleBox(row: BoxInboundDetail) {
  if (!currentInbound.value) return
  const loc = scanSourceLocation.value.trim()
  if (!loc) {
    ElMessage.warning('请先扫来源库位码')
    await nextTick(); locationInputRef.value?.focus()
    return
  }
  pushingBox.value = row.boxNo
  try {
    const res = await boxInboundApi.pushSingleBox(currentInbound.value.id, row.boxNo, loc)
    const result = res.data
    ElMessage.success(`第 ${row.boxNo} 箱推送成功！WMS任务号：${result.wmsTaskNo || '—'}`)
    scanSourceLocation.value = ''   // 每次推送完清空，强制下次重扫
    await loadInboundDetail()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || '推送失败')
  } finally {
    pushingBox.value = null
  }
}

function goBack() {
  router.push('/task/box-inbound-create')
}

// 解绑单个箱（扫错了）
async function handleUnbindBox(row: any) {
  if (!currentInbound.value) return
  try {
    await ElMessageBox.confirm(
      `确认解绑第 ${row.boxNo} 箱（原料箱编码：${row.boxCode}）？`,
      '解绑确认',
      { type: 'warning', confirmButtonText: '确认解绑', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    await boxInboundApi.unbindBox(currentInbound.value.id, row.boxNo)
    ElMessage.success(`第 ${row.boxNo} 箱已解绑`)
    await loadInboundDetail()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || '解绑失败')
  }
}

function statusText(status?: string) {
  const map: Record<string, string> = {
    draft: '待装箱',
    binding: '绑箱中',
    bound: '已绑箱',
    pushed: '已推送WMS',
    failed: '推送失败'
  }
  return map[status || ''] || status || '—'
}

function statusTagType(status?: string) {
  const map: Record<string, string> = {
    draft: 'info',
    binding: 'warning',
    bound: 'success',
    pushed: 'primary',
    failed: 'danger'
  }
  return map[status || ''] || 'info'
}

// ============ BarTender 打印 ============
async function handlePrintSummary() {
  if (!currentInbound.value) return
  try {
    await ElMessageBox.confirm(
      `确认打印入库单 <b>${currentInbound.value.billNo}</b> 的汇总标签？`,
      '打印汇总标签',
      { type: 'info', confirmButtonText: '确认打印', cancelButtonText: '取消', dangerouslyUseHTMLString: true }
    )
  } catch {
    return
  }
  printingSummary.value = true
  try {
    const res = await boxInboundApi.printSummary(currentInbound.value.id)
    const r = res.data
    if (r?.success) {
      ElMessage.success(`打印任务已发送`)
    } else {
      ElMessage.error(r?.message || '打印失败')
    }
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || '打印接口异常')
  } finally {
    printingSummary.value = false
  }
}

async function handlePrintDetailAll() {
  if (!currentInbound.value) return
  const total = currentInbound.value.boxCount || 0
  try {
    await ElMessageBox.confirm(
      `确认一次性打印全部 <b>${total}</b> 箱的明细标签？（每箱一张）`,
      '打印全部明细标签',
      { type: 'warning', confirmButtonText: '确认打印', cancelButtonText: '取消', dangerouslyUseHTMLString: true }
    )
  } catch {
    return
  }
  printingAllDetail.value = true
  try {
    // 传空数组，后端识别为打印全部
    const res = await boxInboundApi.printDetail(currentInbound.value.id, [])
    const r = res.data
    if (r?.success) {
      ElMessage.success(`已发送 ${total} 箱明细标签到打印机`)
    } else {
      ElMessage.error(r?.message || '打印失败')
    }
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || '打印接口异常')
  } finally {
    printingAllDetail.value = false
  }
}

async function handlePrintDetail(row: BoxInboundDetail) {
  if (!currentInbound.value || row.boxNo == null) return
  printingBox.value = row.boxNo
  try {
    const res = await boxInboundApi.printDetail(currentInbound.value.id, [row.boxNo])
    const r = res.data
    if (r?.success) {
      ElMessage.success(`第 ${row.boxNo} 箱标签已发送`)
    } else {
      ElMessage.error(r?.message || '打印失败')
    }
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || '打印接口异常')
  } finally {
    printingBox.value = null
  }
}
</script>

<style lang="scss" scoped>
.box-inbound-bind-page {
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-height: calc(100vh - 120px);
}

.panel {
  .panel-header {
    display: flex;
    justify-content: space-between;
    align-items: center;

    .panel-title {
      font-size: 15px;
      font-weight: 600;
    }

    .panel-header-right {
      display: flex;
      gap: 8px;
      align-items: center;
    }
  }
}

.top-panel {
  .top-content {
    display: flex;
    align-items: center;
    gap: 16px;

    .select-area {
      display: flex;
      align-items: center;
      gap: 8px;
      flex: 1;

      .select-label {
        font-weight: 500;
        white-space: nowrap;
      }
    }

    .status-area {
      margin-left: auto;
    }
  }
}

.bind-panel {
  .scan-area {
    background: var(--el-fill-color-light);
    padding: 20px;
    border-radius: 8px;
    margin-bottom: 20px;

    .scan-row {
      display: flex;
      gap: 12px;
      align-items: center;
      margin-bottom: 16px;

      &:last-child {
        margin-bottom: 0;
      }

      .scan-label {
        width: 90px;
        font-weight: 500;
        text-align: right;
      }

      .scan-input {
        flex: 1;
        max-width: 500px;
      }
    }

    .auto-tip {
      margin-top: 12px;
    }
  }

  .progress-area {
    margin-top: 12px;

    .progress-text {
      display: flex;
      align-items: center;
      gap: 12px;
      margin-bottom: 8px;
      font-size: 14px;
      color: var(--el-text-color-primary);

      .divider {
        color: var(--el-border-color);
      }

      .next-tip {
        color: var(--el-color-primary);
      }

      .next-tip-push {
        color: var(--el-color-warning);
      }

      .text-pushed {
        color: var(--el-color-primary);
      }

      .text-pushable {
        color: var(--el-color-warning);
      }
    }
  }
}

.bound-box {
  color: var(--el-color-success);
  font-weight: 500;
}

.barcode {
  font-family: 'Consolas', 'Monaco', monospace;
  background: var(--el-color-info-light-9);
  padding: 2px 6px;
  border-radius: 4px;
  font-size: 13px;
}

.mono {
  font-family: 'Consolas', 'Monaco', monospace;
}

.footer-bar {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 16px;
  padding: 20px;
  background: var(--el-bg-color);
  border-top: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  position: sticky;
  bottom: 0;
}
</style>
