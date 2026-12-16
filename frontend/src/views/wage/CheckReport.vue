<template>
  <div class="check-report-page">
    <!-- 顶部：录入区 -->
    <div class="entry-panel">
      <div class="industrial-panel__title">
        <span class="industrial-panel__bar" />
        录入检验报告
        <span class="crud-tip">输入任务单号自动带出物料，一次录入累加 defect_qty</span>
      </div>

      <div class="entry-body">
        <el-form :model="form" :rules="rules" ref="formRef" label-width="100px" class="entry-form">
          <el-form-item label="生产任务单" prop="taskNo">
              <el-input
                v-model="form.taskNo"
                placeholder="输入后失焦自动带出物料"
                clearable
                @blur="onTaskNoBlur"
                @keyup.enter="onTaskNoBlur"
              >
                <template v-if="materialLoading" #suffix>
                  <el-icon class="is-loading" style="color:#409eff;"><Loading /></el-icon>
                </template>
              </el-input>
            </el-form-item>

            <el-form-item label="物料编码">
              <el-select
                v-if="materialOptions.length > 0"
                v-model="form.materialCode"
                placeholder="选择物料（留空=整单）"
                clearable
                filterable
                style="width: 100%;"
              >
                <el-option
                  v-for="m in materialOptions"
                  :key="m.materialCode"
                  :label="m.materialName ? `${m.materialCode} · ${m.materialName}` : m.materialCode"
                  :value="m.materialCode"
                />
              </el-select>
              <el-input
                v-else
                v-model="form.materialCode"
                placeholder="空=整单检验"
                clearable
              />
            </el-form-item>

            <el-form-item label="检验数量" prop="checkQty">
              <el-input-number
                v-model="form.checkQty"
                :min="0"
                :precision="2"
                :step="1"
                controls-position="right"
                style="width: 100%;"
              />
            </el-form-item>

            <el-form-item label="不良数量" prop="defectQty">
              <el-input-number
                v-model="form.defectQty"
                :min="0"
                :precision="2"
                :step="1"
                controls-position="right"
                style="width: 100%;"
              />
            </el-form-item>

            <el-form-item label="检验员">
              <el-input v-model="form.checker" placeholder="默认当前登录人" clearable />
            </el-form-item>

            <el-form-item label="不良品原因">
              <el-input v-model="form.remark" placeholder="可选" clearable />
            </el-form-item>
        </el-form>

        <!-- 右侧实时计算卡 + 操作按钮 -->
        <div class="entry-side">
          <div class="live-calc-card">
            <div class="live-calc-title">实时计算预览</div>
            <div class="live-calc-grid">
              <div class="live-calc-item">
                <div class="live-calc-label">合格数量</div>
                <div class="live-calc-value good">{{ checkQualified }}</div>
              </div>
              <div class="live-calc-item">
                <div class="live-calc-label">良率</div>
                <div class="live-calc-value" :class="yieldRate < 90 ? 'danger' : 'good'">
                  {{ yieldRate.toFixed(2) }}%
                </div>
              </div>
              <div class="live-calc-item">
                <div class="live-calc-label">不良率</div>
                <div class="live-calc-value" :class="yieldRate < 90 ? 'danger' : ''">
                  {{ form.checkQty > 0 ? (100 - yieldRate).toFixed(2) : '0.00' }}%
                </div>
              </div>
              <div class="live-calc-item">
                <div class="live-calc-label">物料数量</div>
                <div class="live-calc-value">
                  {{ materialOptions.length > 0 ? materialOptions.length : 0 }}
                </div>
              </div>
            </div>
            <div v-if="(form.defectQty ?? 0) > (form.checkQty ?? 0)" class="live-calc-warn">
              ⚠ 不良数量 > 检验数量
            </div>
          </div>

          <div class="entry-actions">
            <el-button type="primary" size="large" :loading="submitting" @click="handleSubmit">
              提交检验报告
            </el-button>
            <el-button size="large" @click="handleReset">重置</el-button>
          </div>
        </div>
      </div>
    </div>

    <!-- 查询 + 列表 -->
    <div class="list-panel">
      <div class="industrial-panel__title">
        <span class="industrial-panel__bar" />
        历史记录
      </div>

      <div class="list-toolbar">
        <el-input v-model="query.taskNo" placeholder="任务单号" clearable style="width: 220px;" @keyup.enter="handleQuery" />
        <el-input v-model="query.checker" placeholder="检验员" clearable style="width: 160px;" @keyup.enter="handleQuery" />
        <el-button class="btn-primary" @click="handleQuery">查询</el-button>
        <el-button @click="handleResetQuery">重置</el-button>
        <el-button :icon="Refresh" circle @click="loadPage" />
        <span class="summary-inline">
          共 <strong>{{ pageData.total }}</strong> 条
        </span>
      </div>

      <el-table :data="pageData.list" v-loading="loading" border stripe class="data-table">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="taskNo" label="生产任务单号" width="180" />
        <el-table-column prop="materialCode" label="物料编码" width="150">
          <template #default="{ row }">{{ row.materialCode || '—' }}</template>
        </el-table-column>
        <el-table-column prop="checkQty" label="检验数量" width="100" align="right" />
        <el-table-column prop="defectQty" label="不良数量" width="100" align="right">
          <template #default="{ row }">
            <span class="defect-val" v-if="row.defectQty && Number(row.defectQty) > 0">{{ row.defectQty }}</span>
            <span v-else class="muted">0</span>
          </template>
        </el-table-column>
        <el-table-column prop="qualifiedQty" label="合格数量" width="100" align="right">
          <template #default="{ row }">{{ row.qualifiedQty ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="良率" width="120" align="right">
          <template #default="{ row }">
            <span :class="{ danger: (row.yieldRate ?? 0) < 90 }" class="yield-val">
              {{ row.yieldRate?.toFixed(2) ?? '0.00' }}%
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="checker" label="检验员" width="100">
          <template #default="{ row }">{{ row.checker || '—' }}</template>
        </el-table-column>
        <el-table-column prop="checkTime" label="检验时间" width="170" />
        <el-table-column prop="remark" label="不良品原因" min-width="160">
          <template #default="{ row }">{{ row.remark || '—' }}</template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          background
          layout="total, sizes, prev, pager, next, jumper"
          :total="pageData.total"
          v-model:current-page="pageNum"
          v-model:page-size="pageSize"
          :page-sizes="[20, 50, 100]"
          @current-change="(p: number) => { pageNum = p; loadPage() }"
          @size-change="(s: number) => { pageSize = s; pageNum = 1; loadPage() }"
        />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Refresh, Loading } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  createCheckReport,
  queryCheckReportPage,
  queryMaterialsByTaskNo,
  type CheckReportCreateRequest,
  type PageVO,
  type CheckReportItem,
  type MaterialOption,
} from '@/api/wage/checkReport'

const userStore = useUserStore()
const formRef = ref<FormInstance>()
const submitting = ref(false)
const loading = ref(false)
const materialLoading = ref(false)
const materialOptions = ref<MaterialOption[]>([])

const form = reactive<CheckReportCreateRequest>({
  taskNo: '',
  materialCode: '',
  checkQty: 1,
  defectQty: 0,
  checker: userStore.userInfo.realName || '',
  remark: '',
})

const rules: FormRules = {
  taskNo: [{ required: true, message: '请输入生产任务单号', trigger: 'blur' }],
  checkQty: [{ required: true, message: '请输入检验数量', trigger: 'blur' }],
  defectQty: [{ required: true, message: '请输入不良数量', trigger: 'blur' }],
}

const checkQualified = computed(() => {
  const q = Number(form.checkQty) || 0
  const d = Number(form.defectQty) || 0
  return Math.max(0, q - d).toFixed(2)
})

const yieldRate = computed(() => {
  const q = Number(form.checkQty) || 0
  const d = Number(form.defectQty) || 0
  if (q <= 0) return 0
  return (q - d) / q * 100
})

const query = reactive({ taskNo: '', checker: '' })
const pageNum = ref(1)
const pageSize = ref(20)
const pageData = reactive<PageVO<CheckReportItem>>({ list: [], total: 0, pageNum: 1, pageSize: 20, totalPages: 0 })

async function handleSubmit() {
  try {
    await formRef.value?.validate()
  } catch {
    return
  }
  if ((form.defectQty ?? 0) > (form.checkQty ?? 0)) {
    ElMessage.warning('不良数量不能大于检验数量')
    return
  }
  submitting.value = true
  try {
    await ElMessageBox.confirm(
      `提交后将写入检验报告并累加 wage_pay_stat.defect_qty，确认提交？`,
      '提交确认',
      { type: 'warning' }
    )
    await createCheckReport({
      ...form,
      materialCode: form.materialCode || null,
    })
    ElMessage.success('录入成功')
    handleReset()
    loadPage()
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e?.message || '录入失败')
  } finally {
    submitting.value = false
  }
}

function handleReset() {
  form.taskNo = ''
  form.materialCode = ''
  form.checkQty = 1
  form.defectQty = 0
  form.checker = userStore.userInfo.realName || ''
  form.remark = ''
  materialOptions.value = []
  formRef.value?.resetFields()
}

async function onTaskNoBlur() {
  const taskNo = form.taskNo?.trim()
  if (!taskNo) {
    materialOptions.value = []
    form.materialCode = ''
    return
  }
  materialLoading.value = true
  try {
    const { data } = await queryMaterialsByTaskNo(taskNo)
    const list = data || []
    materialOptions.value = list
    if (list.length === 1) {
      form.materialCode = list[0].materialCode
    } else if (list.length > 1) {
      if (!form.materialCode || !list.some(m => m.materialCode === form.materialCode)) {
        form.materialCode = ''
      }
    } else {
      form.materialCode = ''
    }
  } catch (e: any) {
    ElMessage.warning('查询物料失败：' + (e?.message || ''))
  } finally {
    materialLoading.value = false
  }
}

function handleQuery() { pageNum.value = 1; loadPage() }
function handleResetQuery() { query.taskNo = ''; query.checker = ''; pageNum.value = 1; loadPage() }

async function loadPage() {
  loading.value = true
  try {
    const res = await queryCheckReportPage({
      taskNo: query.taskNo || undefined,
      checker: query.checker || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
    })
    Object.assign(pageData, res.data)
  } catch (e: any) {
    ElMessage.error(e?.message || '查询失败')
  } finally {
    loading.value = false
  }
}

onMounted(loadPage)
</script>

<style scoped lang="scss">
.check-report-page {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 14px;
  height: 100%;
  box-sizing: border-box;
  overflow: hidden;
}

/* ========== 录入区 ========== */
.entry-panel {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 16px 20px 20px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.04);
}

.industrial-panel__title {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  padding-bottom: 12px;
  margin-bottom: 16px;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.industrial-panel__bar {
  width: 3px;
  height: 18px;
  background: var(--el-color-primary);
  border-radius: 2px;
}

.crud-tip {
  margin-left: auto;
  font-size: 12px;
  font-weight: normal;
  color: var(--el-text-color-secondary);
}

.entry-body {
  display: grid;
  grid-template-columns: 1fr 420px;
  gap: 32px;
  align-items: start;
}

/* 表单：label 在左、input 在右，每行一个字段共 6 行 */
.entry-form {
  :deep(.el-form-item) {
    margin-bottom: 12px;
  }
  :deep(.el-form-item__label) {
    font-weight: 500;
    font-size: 13px;
    color: var(--el-text-color-regular);
  }
  :deep(.el-input),
  :deep(.el-select),
  :deep(.el-input-number) {
    width: 100%;
  }
}

/* ========== 右侧实时卡 ========== */
.entry-side {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.live-calc-card {
  background: linear-gradient(135deg, #f0f9ff 0%, #fef9f3 100%);
  border: 1px solid #e4eefb;
  border-radius: 10px;
  padding: 20px;
}

.live-calc-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  margin-bottom: 16px;
  display: flex;
  align-items: center;
  gap: 8px;

  &::before {
    content: '';
    width: 4px;
    height: 16px;
    background: var(--el-color-primary);
    border-radius: 2px;
  }
}

.live-calc-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.live-calc-item {
  background: #fff;
  border-radius: 8px;
  padding: 14px 14px;
  border: 1px solid var(--el-border-color-lighter);
  min-height: 80px;
  display: flex;
  flex-direction: column;
  justify-content: center;
}

.live-calc-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-bottom: 6px;
}

.live-calc-value {
  font-size: 26px;
  font-weight: 700;
  line-height: 1.1;

  &.good { color: #67c23a; }
  &.danger { color: #f56c6c; }
}

.live-calc-warn {
  margin-top: 12px;
  padding: 10px 12px;
  background: rgba(245, 108, 108, 0.1);
  border-radius: 6px;
  font-size: 13px;
  color: #f56c6c;
  font-weight: 600;
}

.entry-actions {
  display: flex;
  flex-direction: column;
  gap: 10px;

  :deep(.el-button) {
    width: 100%;
    height: 44px;
    font-size: 15px;
  }
}

/* ========== 列表区 ========== */
.list-panel {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  padding: 14px 16px 16px;
  min-height: 0;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.04);
}

.list-toolbar {
  display: flex;
  gap: 10px;
  align-items: center;
  flex-wrap: wrap;
  margin-bottom: 12px;
}

.summary-inline {
  margin-left: auto;
  font-size: 13px;
  color: var(--el-text-color-secondary);

  strong {
    color: var(--el-text-color-primary);
    font-size: 14px;
    margin: 0 2px;
  }
}

.data-table {
  flex: 1;
  :deep(.el-table__cell) {
    padding: 4px 0;
  }
}

.defect-val {
  color: #f56c6c;
  font-weight: 700;
}

.yield-val {
  font-weight: 600;
  &.danger { color: #f56c6c; }
  &:not(.danger) { color: #67c23a; }
}

.muted {
  color: #c0c4cc;
}

.danger {
  color: #f56c6c;
  font-weight: bold;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}

/* ========== 响应式 ========== */
@media (max-width: 1280px) {
  .entry-body { grid-template-columns: 1fr 360px; }
  .live-calc-value { font-size: 22px; }
}
@media (max-width: 1024px) {
  .entry-body { grid-template-columns: 1fr; }
  .entry-body > *:first-child { width: 100%; }
}
</style>
