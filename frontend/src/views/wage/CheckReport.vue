<template>
  <div class="check-report-page">
    <!-- 顶部：录入区 -->
    <el-card class="entry-card" shadow="never">
      <template #header>
        <span style="font-weight: bold; font-size: 16px;">录入检验报告</span>
      </template>
      <el-form :model="form" :rules="rules" ref="formRef" label-width="100px" inline>
        <el-form-item label="生产任务单号" prop="taskNo">
          <el-input v-model="form.taskNo" placeholder="请输入任务单号" clearable style="width: 240px;" />
        </el-form-item>
        <el-form-item label="物料编码" prop="materialCode">
          <el-input v-model="form.materialCode" placeholder="可选，空=整单" clearable style="width: 180px;" />
        </el-form-item>
        <el-form-item label="检验数量" prop="checkQty">
          <el-input-number v-model="form.checkQty" :min="0" :precision="2" :step="1" controls-position="right" style="width: 160px;" />
        </el-form-item>
        <el-form-item label="不良数量" prop="defectQty">
          <el-input-number v-model="form.defectQty" :min="0" :precision="2" :step="1" controls-position="right" style="width: 160px;" />
        </el-form-item>
        <el-form-item label="检验员">
          <el-input v-model="form.checker" placeholder="可选" clearable style="width: 140px;" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" placeholder="可选" clearable style="width: 160px;" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="submitting" @click="handleSubmit">提交</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
      <div v-if="form.checkQty && form.defectQty != null" class="live-calc">
        合格数量：<b>{{ (form.checkQty - form.defectQty).toFixed(2) }}</b>
        ｜ 良率：
        <b :class="{ danger: yieldRate < 90 }">
          {{ form.checkQty > 0 ? ((form.checkQty - form.defectQty) / form.checkQty * 100).toFixed(2) : '0.00' }}%
        </b>
      </div>
    </el-card>

    <!-- 查询区 -->
    <el-card class="list-card" shadow="never">
      <div class="list-toolbar">
        <el-input v-model="query.taskNo" placeholder="按任务单号搜索" clearable style="width: 200px;" @keyup.enter="handleQuery" />
        <el-input v-model="query.checker" placeholder="按检验员搜索" clearable style="width: 160px;" @keyup.enter="handleQuery" />
        <el-button type="primary" @click="handleQuery">查询</el-button>
        <el-button @click="handleResetQuery">重置</el-button>
        <el-button :icon="Refresh" circle @click="loadPage" />
      </div>

      <el-table :data="pageData.list" v-loading="loading" border stripe style="margin-top: 12px;">
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="taskNo" label="生产任务单号" width="180" />
        <el-table-column prop="materialCode" label="物料编码" width="160">
          <template #default="{ row }">{{ row.materialCode || '—' }}</template>
        </el-table-column>
        <el-table-column prop="checkQty" label="检验数量" width="110" align="right" />
        <el-table-column prop="defectQty" label="不良数量" width="110" align="right">
          <template #default="{ row }">
            <span class="defect-val">{{ row.defectQty }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="qualifiedQty" label="合格数量" width="110" align="right" />
        <el-table-column prop="yieldRate" label="良率" width="110" align="right">
          <template #default="{ row }">
            <span :class="{ danger: (row.yieldRate ?? 0) < 90 }">{{ row.yieldRate?.toFixed(2) ?? '0.00' }}%</span>
          </template>
        </el-table-column>
        <el-table-column prop="checker" label="检验员" width="110">
          <template #default="{ row }">{{ row.checker || '—' }}</template>
        </el-table-column>
        <el-table-column prop="checkTime" label="检验时间" width="180" />
        <el-table-column prop="remark" label="备注" min-width="160">
          <template #default="{ row }">{{ row.remark || '—' }}</template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="pagination"
        background
        layout="total, sizes, prev, pager, next, jumper"
        :total="pageData.total"
        v-model:current-page="pageNum"
        v-model:page-size="pageSize"
        :page-sizes="[20, 50, 100]"
        @current-change="(p: number) => { pageNum = p; loadPage() }"
        @size-change="(s: number) => { pageSize = s; pageNum = 1; loadPage() }"
      />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import {
  createCheckReport,
  queryCheckReportPage,
  type CheckReportCreateRequest,
  type PageVO,
  type CheckReportItem,
} from '@/api/wage/checkReport'

const userStore = useUserStore()
const formRef = ref<FormInstance>()
const submitting = ref(false)
const loading = ref(false)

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
  formRef.value?.resetFields()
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
  gap: 12px;
  padding: 12px;
  height: 100%;
  box-sizing: border-box;

  .entry-card { flex: none; }
  .list-card { flex: 1; display: flex; flex-direction: column; min-height: 0; }

  .live-calc {
    margin-top: 8px;
    font-size: 13px;
    color: #606266;
    b { color: #409eff; }
    .danger { color: #f56c6c; }
  }

  .list-toolbar {
    display: flex;
    gap: 10px;
    align-items: center;
    flex-wrap: wrap;
  }

  .pagination {
    margin-top: 12px;
    justify-content: flex-end;
  }

  .defect-val {
    color: #f56c6c;
    font-weight: bold;
  }

  .danger { color: #f56c6c; font-weight: bold; }
}
</style>
