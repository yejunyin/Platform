<template>
  <div class="page-container">
    <div class="card-box">
      <div class="industrial-panel__title">
        <span class="industrial-panel__bar" />
        计件复核
        <span class="crud-tip">明细按「生产汇报单 × 物料 × 成员」生成；单价根据物料自动匹配，无单价无法复核</span>
      </div>

      <div class="toolbar">
        <el-select v-model="query.reviewStatus" placeholder="复核状态" class="ipt" @change="load">
          <el-option label="未复核" value="unreviewed" />
          <el-option label="已复核" value="reviewed" />
          <el-option label="全部" value="" />
        </el-select>
        <el-date-picker
          v-model="query.month"
          type="month"
          value-format="YYYY-MM"
          placeholder="工资月份"
          class="ipt month"
          :clearable="true"
        />
        <el-select v-model="query.groupId" placeholder="小组" clearable class="ipt">
          <el-option v-for="g in groups" :key="g.id" :label="g.groupName" :value="g.id" />
        </el-select>
        <el-input v-model="query.keyword" placeholder="姓名/工号/单号/工种/物料" clearable class="ipt kw" @keyup.enter="load" />
        <el-button class="btn-primary" @click="load">查询</el-button>
        <el-tooltip v-if="false" content="从金蝶生产汇报单（PRD_MORPT）重新生成计件明细，弹窗中可勾选是否清除已复核/已审核的旧明细" placement="bottom">
          <el-button class="btn-primary" :loading="recalcing" @click="onRecalc">重新计算</el-button>
        </el-tooltip>
        <!-- 批量录入月份按钮暂时隐藏
        <el-button class="btn-primary" :disabled="selected.size === 0" @click="openBatch">
          批量录入月份<span v-if="selected.size">（{{ selected.size }}）</span>
        </el-button>
        -->
        <el-button :loading="exporting" @click="onExport">
          导出 Excel（{{ rows.length }}）
        </el-button>
        <el-tooltip content="从金蝶同步生产入库单（PRD_INSTOCK）的 FMustQty 字段到入库数量列，只更新未同步或入库数量为 0 的行，已入库的不会覆盖" placement="bottom">
          <el-button :loading="syncing" @click="onSyncInstock">
            同步入库数量
          </el-button>
        </el-tooltip>
        <el-tooltip content="自动复核所有满足条件的工单：未复核 + 单价>0 + 入库数量已同步 + 入库数量 = 报工数量" placement="bottom">
          <el-button type="success" :loading="autoReviewing" @click="onAutoReview">
            一键复核
          </el-button>
        </el-tooltip>
      </div>

      <div class="summary-bar">
        <span class="summary-item">
          共 <strong>{{ rows.length }}</strong> 条明细
        </span>
        <span class="summary-item">
          已复核 <strong class="reviewed">{{ reviewedCount }}</strong> 条
        </span>
        <span class="summary-item">
          未复核 <strong class="unreviewed">{{ rows.length - reviewedCount }}</strong> 条
        </span>
        <span class="summary-item total">
          金额合计：<strong class="amount-total">¥ {{ fmt(totalAmount, 2) }}</strong>
          <span v-if="autoCalcAmount > 0" class="auto-calc-hint">
            （含预估 ¥ {{ fmt(autoCalcAmount, 2) }}）
          </span>
        </span>
      </div>

      <el-table
        :data="pageRows"
        v-loading="loading"
        border
        stripe
        size="small"
        class="data-table wide"
        row-key="id"
        @selection-change="onSelectionChange"
      >
        <el-table-column type="selection" width="42" reserve-selection />
        <el-table-column label="单价状态" width="90" fixed>
          <template #default="{ row }">
            <el-tag v-if="row.hasPrice === true" type="success" size="small" effect="plain">
              有单价
            </el-tag>
            <el-tag v-else type="danger" size="small" effect="plain">
              无单价
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="物料代码" prop="materialCode" width="95">
          <template #default="{ row }">{{ row.materialCode || '—' }}</template>
        </el-table-column>
        <el-table-column label="物料名称" prop="subMaterialName" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.subMaterialName || '—' }}</template>
        </el-table-column>
        <el-table-column label="员工姓名" prop="staffName" width="70" />
        <el-table-column label="单价" prop="workPrice" width="70" align="right" sortable>
          <template #default="{ row }">
            <span v-if="row.workPrice != null">{{ fmt(row.workPrice, 4) }}</span>
            <span v-else-if="row.autoPrice != null" class="auto-price">{{ fmt(row.autoPrice, 4) }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="数量" prop="qty" width="70" align="right" sortable>
          <template #default="{ row }">{{ fmt(row.qty, 2) }}</template>
        </el-table-column>
        <el-table-column label="入库数量" prop="instockQty" width="90" align="right">
          <template #default="{ row }">
            <span v-if="row.instockQty != null">{{ fmt(row.instockQty, 2) }}</span>
            <span v-else class="muted">待同步</span>
          </template>
        </el-table-column>
        <el-table-column label="个人金额" prop="amount" width="70" align="right">
          <template #default="{ row }">
            <span v-if="row.amount != null" class="amount">{{ fmt(row.amount, 2) }}</span>
            <span v-else-if="calcRowAmount(row) != null" class="amount auto-calc">{{ fmt(calcRowAmount(row), 2) }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="工序" prop="processName" width="90">
          <template #default="{ row }">{{ row.processName || '—' }}</template>
        </el-table-column>
        <el-table-column label="不良数量" prop="defectQty" width="90" align="right">
          <template #default="{ row }">
            <span v-if="row.defectQty != null && Number(row.defectQty) > 0" style="color:#f56c6c; font-weight:600;">
              {{ fmt(row.defectQty, 2) }}
            </span>
            <span v-else class="muted">0.00</span>
          </template>
        </el-table-column>
        <el-table-column label="工资月份" prop="wageMonth" width="90" />
        <el-table-column label="生产任务单号" prop="taskNo" width="150" />
        <el-table-column label="系数" prop="coef" width="70" align="right">
          <template #default="{ row }">{{ fmt(row.coef, 2) }}</template>
        </el-table-column>
        <el-table-column label="分摊比例" prop="shareRatio" width="80" align="right">
          <template #default="{ row }">{{ row.shareRatio == null ? '—' : (Number(row.shareRatio) * 100).toFixed(2) + '%' }}</template>
        </el-table-column>
        <el-table-column label="小组" prop="groupName" width="110">
          <template #default="{ row }">{{ row.groupName || '—' }}</template>
        </el-table-column>
        <el-table-column label="工号" prop="staffNo" width="100" />
        <el-table-column label="工种" prop="jobType" width="70">
          <template #default="{ row }">{{ row.jobType || '—' }}</template>
        </el-table-column>
        <el-table-column label="单位" prop="unit" width="50">
          <template #default="{ row }">{{ row.unit || '—' }}</template>
        </el-table-column>
        <el-table-column label="开工日期" prop="startTime" width="110" sortable>
          <template #default="{ row }">{{ row.startTime ? row.startTime.slice(0, 10) : '—' }}</template>
        </el-table-column>
        <el-table-column label="子项数量" prop="subQty" width="90" align="right">
          <template #default="{ row }">{{ fmt(row.subQty, 2) }}</template>
        </el-table-column>
        <el-table-column label="子项单价" prop="subPrice" width="90" align="right">
          <template #default="{ row }">
            <span v-if="row.subPrice != null">{{ fmt(row.subPrice, 4) }}</span>
            <span v-else-if="row.autoPrice != null" class="auto-price">{{ fmt(row.autoPrice, 4) }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="明细金额" prop="detailAmount" width="100" align="right">
          <template #default="{ row }">
            <span v-if="row.detailAmount != null">{{ fmt(row.detailAmount, 2) }}</span>
            <span v-else-if="calcRowDetail(row) != null" class="auto-calc">{{ fmt(calcRowDetail(row), 2) }}</span>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
        <el-table-column label="录入日期" width="100">
          <template #default="{ row }">{{ row.createTime ? row.createTime.slice(0, 10) : '—' }}</template>
        </el-table-column>
        <el-table-column label="录入人" prop="entryUser" width="90">
          <template #default="{ row }">{{ row.entryUser || '系统' }}</template>
        </el-table-column>
        <el-table-column label="复核人" prop="reviewer" width="90">
          <template #default="{ row }">{{ row.reviewer || '—' }}</template>
        </el-table-column>
        <el-table-column label="备注" prop="remark" min-width="140">
          <template #default="{ row }">{{ row.remark || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <template v-if="row.reviewer">
              <span class="muted">已复核</span>
            </template>
            <template v-else-if="row.hasPrice === false">
              <el-tooltip content="该物料无对应单价，无法复核" placement="top">
                <el-button link type="info" disabled>复核</el-button>
              </el-tooltip>
            </template>
            <template v-else>
              <el-button link type="primary" @click="openReview(row as WagePayStat)">复核</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          :page-sizes="[50, 100, 200]"
          :total="rows.length"
          layout="total, sizes, prev, pager, next, jumper"
        />
      </div>
    </div>

    <!-- 重新计算（策略化清除 + 月份过滤） -->
    <el-dialog v-model="recalcDialog.visible" title="重新计算确认" width="480px" append-to-body>
      <div class="recalc-warn">
        <el-icon class="warn-icon"><WarningFilled /></el-icon>
        <div>
          <div class="warn-title">重新计算将按当前订单、用料、单价、成员重建明细</div>
          <div class="warn-sub">未勾选的行将被保留（包括已复核修改），勾选后对应层级的行将被清除重建</div>
        </div>
      </div>
      <el-form label-width="200px" class="recalc-form">
        <el-form-item label="工资月份">
          <el-date-picker
            v-model="recalcDialog.month"
            type="month"
            value-format="YYYY-MM"
            placeholder="不选 = 全部月份"
            clearable
            style="width: 180px"
          />
        </el-form-item>
        <el-form-item label="清除范围">
          <el-checkbox v-model="recalcDialog.clearReviewed">
            重新计算已复核记录
          </el-checkbox>
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="recalcDialog.clearAudited">
            重新计算已审核记录
          </el-checkbox>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="recalcDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="recalcing" @click="confirmRecalc">确认重算</el-button>
      </template>
    </el-dialog>

    <!-- 单条复核 -->
    <el-dialog v-model="reviewDialog.visible" title="计件明细复核" width="500px" append-to-body>
      <el-form label-width="110px">
        <el-form-item label="任务单号">
          <el-input :model-value="reviewDialog.taskNo" disabled />
        </el-form-item>
        <el-form-item label="员工">
          <el-input :model-value="`${reviewDialog.staffName}（${reviewDialog.staffNo}）`" disabled />
        </el-form-item>
        <el-form-item label="物料">
          <el-input :model-value="`${reviewDialog.materialCode || ''} ${reviewDialog.materialName || ''}`" disabled />
        </el-form-item>
        <!-- 同一物料有多条不同工序单价时，让用户选工序 -->
        <el-form-item v-if="reviewDialog.candidates.length >= 2" label="工序单价">
          <div class="process-price-group">
            <el-select
              v-model="reviewDialog.selectedProcess"
              placeholder="选择工序"
              class="process-select"
              @change="onProcessChange"
            >
              <el-option
                v-for="c in reviewDialog.candidates"
                :key="c.processName || c.id"
                :label="`${c.processName || '未指定'}  ¥ ${Number(c.unitPrice).toFixed(4)}`"
                :value="c.processName || ''"
              />
            </el-select>
            <el-input
              :model-value="reviewDialog.autoPrice ? Number(reviewDialog.autoPrice).toFixed(4) : '—'"
              disabled
              class="price-input"
            >
              <template v-if="reviewDialog.autoPrice" #append>元/{{ reviewDialog.unit || '件' }}</template>
            </el-input>
          </div>
        </el-form-item>
        <el-form-item v-else label="单价">
          <el-input :model-value="reviewDialog.autoPrice ? Number(reviewDialog.autoPrice).toFixed(4) : '—'" disabled>
            <template v-if="reviewDialog.autoPrice" #append>元/{{ reviewDialog.unit || '件' }}</template>
          </el-input>
        </el-form-item>
        <el-form-item label="数量">
          <el-input :model-value="reviewDialog.subQty != null ? Number(reviewDialog.subQty).toFixed(2) : '—'" disabled />
        </el-form-item>
        <el-form-item label="明细金额（自动计算）">
          <el-input :model-value="calcDetailAmount.toFixed(2)" disabled />
        </el-form-item>
        <el-form-item label="工资月份" required>
          <el-date-picker v-model="reviewDialog.wageMonth" type="month" value-format="YYYY-MM" placeholder="选择月份" class="full" />
        </el-form-item>
        <el-form-item label="个人金额">
          <el-input-number v-model="reviewDialog.amount" :min="0" :step="0.01" :precision="2" class="full" />
          <div class="form-tip" v-if="reviewDialog.shareRatio">
            小组分摊比例 {{ (Number(reviewDialog.shareRatio) * 100).toFixed(2) }}%，
            建议金额 = 明细金额×比例
          </div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="reviewDialog.remark" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="复核人">
          <el-input :model-value="currentName" disabled />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reviewDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="acting" @click="confirmReview">确认复核</el-button>
      </template>
    </el-dialog>

    <!-- 批量录入月份 -->
    <el-dialog v-model="batchDialog.visible" title="批量录入工资月份" width="420px" append-to-body>
      <el-form label-width="90px">
        <el-form-item label="已选明细">
          <el-input :model-value="`${selected.size} 条`" disabled />
        </el-form-item>
        <el-form-item label="工资月份" required>
          <el-date-picker v-model="batchDialog.wageMonth" type="month" value-format="YYYY-MM" placeholder="选择月份" class="full" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="batchDialog.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="batchDialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="acting" @click="confirmBatch">确认</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { WarningFilled } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import { listPayStat, recalcPayStat, reviewPayStat, batchUpdateMonth, syncInstockQty, autoReview as autoReviewApi, autoReviewPreview } from '@/api/wage/paystat'
import { listGroups } from '@/api/wage/groups'
import { listPriceCandidates } from '@/api/wage/price'
import type { WageGroup, WagePayStat, WagePrice } from '@/api/wage/types'

const userStore = useUserStore()
const route = useRoute()
const currentName = userStore.userInfo.realName || userStore.userInfo.username

onMounted(() => {
  // 支持从「工资管理-查看明细」带参跳入
  if (route.query.month) {
    query.month = String(route.query.month)
  } else {
    // 默认查当月，避免全量数据查询缓慢
    const now = new Date()
    query.month = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
  }
  if (route.query.staffNo) query.keyword = String(route.query.staffNo)
  if (route.query.reviewStatus === 'reviewed' || route.query.reviewStatus === 'unreviewed') {
    query.reviewStatus = route.query.reviewStatus
  }
  loadGroups()
  load()
})

const loading = ref(false)
const acting = ref(false)
const recalcing = ref(false)
const exporting = ref(false)
const syncing = ref(false)
const autoReviewing = ref(false)
const rows = ref<WagePayStat[]>([])
const groups = ref<WageGroup[]>([])
const pageNum = ref(1)
const pageSize = ref(50)
const query = reactive({ month: '', groupId: undefined as string | undefined, keyword: '', reviewStatus: 'unreviewed' as '' | 'reviewed' | 'unreviewed' })

const selected = reactive(new Set<string>())

const pageRows = computed(() => {
  const from = (pageNum.value - 1) * pageSize.value
  return rows.value.slice(from, from + pageSize.value)
})

const reviewedCount = computed(() => rows.value.filter(r => !!r.reviewer).length)

/** 全部筛选结果的个人金额合计（优先用落库值，否则用前端兜底计算值） */
const totalAmount = computed(() => {
  let sum = 0
  for (const r of rows.value) {
    const v = r.amount != null ? r.amount : calcRowAmount(r)
    if (v != null) sum += Number(v)
  }
  return Number(sum.toFixed(2))
})

/** 其中有多少是前端预估的金额（无落库值、靠 autoPrice 兜底算出来的） */
const autoCalcAmount = computed(() => {
  let sum = 0
  for (const r of rows.value) {
    if (r.amount == null) {
      const v = calcRowAmount(r)
      if (v != null) sum += Number(v)
    }
  }
  return Number(sum.toFixed(2))
})

const reviewDialog = reactive({
  visible: false,
  id: '' as string,
  taskNo: '',
  staffName: '',
  staffNo: '',
  materialCode: '',
  materialName: '',
  unit: '',
  autoPrice: null as number | null,
  subQty: null as number | null,
  wageMonth: '',
  amount: 0,
  remark: '',
  shareRatio: null as number | null,
  /** 该物料所有候选单价（含不同工序） */
  candidates: [] as WagePrice[],
  /** 当前选中的工序名 */
  selectedProcess: '' as string,
})

const calcDetailAmount = computed(() => {
  const price = reviewDialog.autoPrice ?? 0
  const qty = reviewDialog.subQty ?? 0
  return Number((price * qty).toFixed(2))
})

const batchDialog = reactive({ visible: false, wageMonth: '', remark: '' })

const recalcDialog = reactive({ visible: false, month: '' as string, clearReviewed: false, clearAudited: false })

function fmt(v?: number | string | null, digits = 2) {
  if (v === null || v === undefined || v === '') return '—'
  return Number(v).toFixed(digits)
}

/** 有效数量：未复核行 = qty - defectQty；已复核行 = qty（原始值不变） */
function effectiveQty(row: WagePayStat): number | null {
  const raw = row.subQty ?? row.qty
  if (raw == null) return null
  if (row.reviewer) return Number(raw)
  const defect = row.defectQty != null ? Number(row.defectQty) : 0
  return Math.max(0, Number(raw) - defect)
}

/** 前端实时计算明细金额兜底：autoPrice × 有效数量 */
function calcRowDetail(row: WagePayStat): number | null {
  const price = row.autoPrice ?? row.workPrice ?? row.subPrice
  const qty = effectiveQty(row)
  if (price == null || qty == null) return null
  return Number((price * qty).toFixed(2))
}

/** 前端实时计算个人金额兜底：有分摊比例则明细金额×比例，否则直接明细金额 */
function calcRowAmount(row: WagePayStat): number | null {
  const detail = calcRowDetail(row)
  if (detail == null) return null
  if (row.shareRatio != null && Number(row.shareRatio) > 0) {
    return Number((detail * Number(row.shareRatio)).toFixed(2))
  }
  return detail
}

async function loadGroups() {
  const { data } = await listGroups()
  groups.value = data || []
}

async function load() {
  pageNum.value = 1
  loading.value = true
  try {
    const { data } = await listPayStat({
      month: query.month || undefined,
      groupId: query.groupId,
      keyword: query.keyword || undefined,
      reviewStatus: query.reviewStatus || undefined,
    })
    rows.value = data || []
  } finally {
    loading.value = false
  }
}

function onSelectionChange(sel: WagePayStat[]) {
  selected.clear()
  sel.forEach((r) => selected.add(r.id))
}

function onRecalc() {
  // 每次打开弹窗时重置复选框（默认不勾选，保守策略）
  // 月份默认空，避免误用页面筛选月份导致 wage_material 按 start_time 过滤后查不到数据
  recalcDialog.month = ''
  recalcDialog.clearReviewed = false
  recalcDialog.clearAudited = false
  recalcDialog.visible = true
}

async function confirmRecalc() {
  recalcing.value = true
  try {
    const { data } = await recalcPayStat({
      operator: currentName,
      month: recalcDialog.month || undefined,
      clearReviewed: recalcDialog.clearReviewed,
      clearAudited: recalcDialog.clearAudited,
    })
    const flags: string[] = []
    if (recalcDialog.month) flags.push(recalcDialog.month)
    if (recalcDialog.clearReviewed) flags.push('已复核')
    if (recalcDialog.clearAudited) flags.push('已审核')
    const flagMsg = flags.length ? `（${flags.join('/')}）` : '（仅清除未复核行）'
    ElMessage.success(`重新计算完成${flagMsg}，生成 ${data?.count ?? 0} 条明细`)
    recalcDialog.visible = false
    load()
  } finally {
    recalcing.value = false
  }
}

function openReview(row: WagePayStat) {
  // 防御性检查：无单价不允许复核
  if (row.hasPrice === false || row.autoPrice == null) {
    ElMessage.error('该物料无对应单价，无法复核')
    return
  }
  reviewDialog.id = row.id
  reviewDialog.taskNo = row.taskNo
  reviewDialog.staffName = row.staffName
  reviewDialog.staffNo = row.staffNo
  reviewDialog.materialCode = row.materialCode || ''
  reviewDialog.materialName = row.subMaterialName || ''
  reviewDialog.unit = row.unit || ''
  reviewDialog.autoPrice = row.autoPrice ?? null
  reviewDialog.subQty = row.subQty ?? row.qty ?? null
  reviewDialog.wageMonth = row.wageMonth || ''
  reviewDialog.shareRatio = row.shareRatio ?? null
  reviewDialog.selectedProcess = row.processName || ''
  reviewDialog.candidates = []
  // 默认个人金额 = 明细金额（未复核行自动按 数量-不良数量 计算）
  const defaultAmount = Number(((row.autoPrice ?? 0) * (effectiveQty(row) ?? 0)).toFixed(2))
  reviewDialog.amount = row.amount != null ? Number(row.amount) : defaultAmount
  reviewDialog.remark = row.remark || ''
  reviewDialog.visible = true
  // 异步拉候选单价（同一物料可能有多条不同工序单价）
  loadCandidates(row.materialCode || '', row.processName || '')
}

async function loadCandidates(materialCode: string, processName: string) {
  if (!materialCode) return
  try {
    const { data } = await listPriceCandidates(materialCode)
    const list = data || []
    reviewDialog.candidates = list
    if (list.length >= 2) {
      // 找匹配原工序的候选，找不到取第一条
      const match = list.find(c => c.processName === processName) ?? list[0]
      reviewDialog.selectedProcess = match.processName || ''
      reviewDialog.autoPrice = match.unitPrice ?? reviewDialog.autoPrice
      // 个人金额也要跟着重新算一次
      const detail = Number(((match.unitPrice ?? 0) * (reviewDialog.subQty ?? 0)).toFixed(2))
      if (reviewDialog.shareRatio != null && Number(reviewDialog.shareRatio) > 0) {
        reviewDialog.amount = Number((detail * Number(reviewDialog.shareRatio)).toFixed(2))
      } else {
        reviewDialog.amount = detail
      }
    }
  } catch (e) {
    console.warn('[计件复核] 拉取候选单价失败:', e)
  }
}

function onProcessChange(processName: string) {
  const cand = reviewDialog.candidates.find(c => c.processName === processName)
  if (!cand) return
  reviewDialog.selectedProcess = processName
  reviewDialog.autoPrice = cand.unitPrice
  // 联动重算明细金额和个人金额
  const detail = Number(((cand.unitPrice ?? 0) * (reviewDialog.subQty ?? 0)).toFixed(2))
  if (reviewDialog.shareRatio != null && Number(reviewDialog.shareRatio) > 0) {
    reviewDialog.amount = Number((detail * Number(reviewDialog.shareRatio)).toFixed(2))
  } else {
    reviewDialog.amount = detail
  }
}

async function confirmReview() {
  if (!reviewDialog.wageMonth) {
    ElMessage.warning('请选择工资月份')
    return
  }
  if (reviewDialog.autoPrice == null || Number(reviewDialog.autoPrice) <= 0) {
    ElMessage.error('单价为0或为空，无法复核，请先在单价资料中维护有效单价')
    return
  }
  acting.value = true
  try {
    await reviewPayStat(reviewDialog.id, {
      wageMonth: reviewDialog.wageMonth,
      amount: reviewDialog.amount,
      remark: reviewDialog.remark || undefined,
      reviewer: currentName,
      processName: reviewDialog.selectedProcess || undefined,
    })
    ElMessage.success('复核完成，单价已自动带出并计算')
    reviewDialog.visible = false
    load()
  } finally {
    acting.value = false
  }
}

function openBatch() {
  batchDialog.wageMonth = query.month || ''
  batchDialog.remark = ''
  batchDialog.visible = true
}

async function confirmBatch() {
  if (!batchDialog.wageMonth) {
    ElMessage.warning('请选择工资月份')
    return
  }
  acting.value = true
  try {
    const { data } = await batchUpdateMonth({
      ids: Array.from(selected),
      wageMonth: batchDialog.wageMonth,
      remark: batchDialog.remark || undefined,
    })
    ElMessage.success(`已更新 ${data?.count ?? 0} 条`)
    batchDialog.visible = false
    load()
  } finally {
    acting.value = false
  }
}

async function onSyncInstock() {
  syncing.value = true
  try {
    const { data } = await syncInstockQty()
    const rowsSynced = data?.rowsSynced ?? 0
    const taskCount = data?.taskCount ?? 0
    const costMs = data?.costMs ?? 0
    if (rowsSynced === 0) {
      ElMessage.success(`同步完成，所有行均已入库数量，无需更新`)
    } else {
      ElMessage.success(`同步完成，更新 ${rowsSynced} 行，涉及 ${taskCount} 个任务单，耗时 ${costMs}ms`)
    }
    load()
  } finally {
    syncing.value = false
  }
}

/**
 * 一键复核：自动复核满足条件的行
 * 条件：未复核 + 单价>0 + 入库数量已同步 + 入库数量 = 报工数量
 */
async function onAutoReview() {
  // 先预览匹配数量
  const { data: preview } = await autoReviewPreview()
  const matchCount = preview?.matchCount ?? 0
  if (matchCount === 0) {
    ElMessage.info('没有符合条件的工单（未复核 + 单价>0 + 入库数量=报工数量）')
    return
  }

  // 二次确认
  try {
    await ElMessageBox.confirm(
      `将自动复核 ${matchCount} 条工单（条件：未复核 + 单价>0 + 入库数量 = 报工数量），确认执行？`,
      '一键复核确认',
      { type: 'warning', confirmButtonText: '执行复核', cancelButtonText: '取消' }
    )
  } catch {
    return
  }

  autoReviewing.value = true
  try {
    const { data } = await autoReviewApi(currentName)
    const reviewed = data?.reviewedCount ?? 0
    ElMessage.success(`一键复核完成，自动复核 ${reviewed} 条`)
    load()
  } finally {
    autoReviewing.value = false
  }
}

async function onExport() {
  if (rows.value.length === 0) {
    ElMessage.warning('当前筛选结果为空，无数据可导出')
    return
  }
  exporting.value = true
  try {
    const mod = await import('xlsx')
    const XLSX = (mod.default ?? mod) as typeof import('xlsx')
    if (!XLSX || !XLSX.writeFile) {
      throw new Error('xlsx 模块加载异常')
    }
    // 表头（中文 + 列顺序与表格保持一致）
    const HEADERS = [
      '物料代码', '物料名称', '员工姓名', '单价', '数量', '入库数量', '个人金额', '工序',
      '工资月份', '生产任务单号', '小组', '工号', '工种', '单位', '开工日期',
      '子项数量', '子项单价', '明细金额', '系数', '分摊比例', '录入日期', '录入人', '复核人', '备注',
    ]
    // 把每一行 row 映射为导出值（前端兜底展示值也一起导出）
    const data = rows.value.map((r) => {
      const workPrice = r.workPrice != null ? r.workPrice : (r.autoPrice ?? '')
      const amount = r.amount != null ? r.amount : (calcRowAmount(r) ?? '')
      const subPrice = r.subPrice != null ? r.subPrice : (r.autoPrice ?? '')
      const detailAmount = r.detailAmount != null ? r.detailAmount : (calcRowDetail(r) ?? '')
      const ratio = r.shareRatio != null ? (Number(r.shareRatio) * 100).toFixed(2) + '%' : ''
      return [
        r.materialCode ?? '',
        r.subMaterialName ?? '',
        r.staffName ?? '',
        workPrice,
        r.qty ?? '',
        r.instockQty ?? '',
        amount,
        r.processName ?? '',
        r.wageMonth ?? '',
        r.taskNo ?? '',
        r.groupName ?? '',
        r.staffNo ?? '',
        r.jobType ?? '',
        r.unit ?? '',
        r.startTime ? r.startTime.slice(0, 10) : '',
        r.subQty ?? '',
        subPrice,
        detailAmount,
        r.coef ?? '',
        ratio,
        r.createTime ? r.createTime.slice(0, 10) : '',
        r.entryUser ?? '',
        r.reviewer ?? '',
        r.remark ?? '',
      ]
    })
    const ws = XLSX.utils.aoa_to_sheet([HEADERS, ...data])
    // 设置列宽（24 列，对应上面 HEADERS）
    ws['!cols'] = [
      { wch: 10 }, { wch: 18 }, { wch: 12 }, { wch: 10 }, { wch: 10 },
      { wch: 10 }, { wch: 8 }, { wch: 6 }, { wch: 10 }, { wch: 10 },
      { wch: 12 }, { wch: 12 }, { wch: 8 }, { wch: 14 }, { wch: 24 },
      { wch: 10 }, { wch: 10 }, { wch: 12 }, { wch: 8 }, { wch: 10 },
      { wch: 12 }, { wch: 10 }, { wch: 10 }, { wch: 20 },
    ]
    const wb = XLSX.utils.book_new()
    XLSX.utils.book_append_sheet(wb, ws, '计件复核明细')
    const now = new Date()
    const pad = (n: number) => String(n).padStart(2, '0')
    const fname = `计件复核明细_${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}_${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}.xlsx`
    XLSX.writeFile(wb, fname)
    ElMessage.success(`已导出 ${rows.value.length} 条明细`)
  } catch (e: unknown) {
    const msg = e instanceof Error ? e.message : String(e)
    console.error('[计件复核] 导出失败:', e)
    ElMessage.error('导出失败：' + msg)
  } finally {
    exporting.value = false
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
.toolbar {
  display: flex;
  gap: 10px;
  margin-bottom: 14px;
  flex-wrap: wrap;
}
.ipt { width: 150px; }
.month { width: 150px; }
.kw { width: 260px; }
.full { width: 100%; }
.process-price-group {
  display: flex;
  gap: 8px;
  width: 100%;
}
.process-select { flex: 1; min-width: 0; }
.price-input { flex: 0 0 160px; }
.summary-bar {
  display: flex;
  align-items: center;
  gap: 28px;
  flex-wrap: wrap;
  padding: 10px 14px;
  margin-bottom: 4px;
  background: var(--el-fill-color-light);
  border: 1px solid var(--el-border-color-lighter);
  border-bottom: none;
  border-radius: 6px 6px 0 0;
  font-size: 13px;
}
.summary-item {
  color: var(--el-text-color-regular);
}
.summary-item strong {
  color: var(--el-text-color-primary);
  font-size: 14px;
  margin: 0 2px;
}
.summary-item .reviewed { color: var(--el-color-success); }
.summary-item .unreviewed { color: var(--el-color-warning); }
.summary-item.total {
  margin-left: auto;
  font-weight: 600;
  font-size: 14px;
}
.amount-total {
  color: $warning-color;
  font-weight: 700;
  font-size: 16px;
}
.auto-calc-hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  font-weight: normal;
  font-style: italic;
  margin-left: 6px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
.wide {
  :deep(.el-table__cell) {
    padding: 4px 0;
  }
}
.amount {
  color: $warning-color;
  font-weight: 700;
}
.auto-price {
  color: var(--el-color-primary);
  font-weight: 600;
}
.auto-calc {
  color: var(--el-color-primary);
  font-weight: 600;
  font-style: italic;
}
.muted {
  color: #909399;
  font-size: 12px;
}
.form-tip {
  margin-top: 4px;
  font-size: 12px;
  color: $text-secondary;
  line-height: 1.4;
}
.recalc-warn {
  display: flex;
  gap: 12px;
  padding: 12px 14px;
  background: rgba(230, 162, 60, 0.1);
  border: 1px solid rgba(230, 162, 60, 0.4);
  border-radius: 6px;
  margin-bottom: 16px;
}
.warn-icon {
  font-size: 20px;
  color: var(--el-color-warning);
  flex-shrink: 0;
  margin-top: 1px;
}
.warn-title {
  font-weight: 600;
  font-size: 14px;
  color: var(--el-text-color-primary);
  margin-bottom: 2px;
}
.warn-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.recalc-form {
  :deep(.el-form-item) {
    margin-bottom: 10px;
  }
  :deep(.el-form-item__label) {
    font-weight: 600;
    color: var(--el-text-color-primary);
  }
}
.checkbox-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-left: 6px;
}
</style>
