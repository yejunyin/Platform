<template>
  <div class="page-container">
    <div class="card-box">
      <div class="industrial-panel__title">
        <span class="industrial-panel__bar" />
        单价工序资料
        <span class="crud-tip">按「物料 + 工序」直接定价；一个物料可对应一个单价；生效/失效日期为空表示长期有效</span>
      </div>

      <div class="toolbar">
        <el-input v-model="query.keyword" placeholder="物料代码" clearable class="ipt kw" @keyup.enter="load" />
        <el-select v-model="query.processName" placeholder="工序" clearable class="ipt">
          <el-option v-for="p in processList" :key="p.id" :label="p.processName" :value="p.processName" />
        </el-select>
        <el-select v-model="query.status" placeholder="状态" clearable class="ipt st">
          <el-option label="启用" value="启用" />
          <el-option label="停用" value="停用" />
        </el-select>
        <el-button class="btn-primary" @click="load">查询</el-button>
        <el-button class="btn-primary" @click="openAdd">新增单价</el-button>
        <el-button :loading="exporting" @click="onExport">导出</el-button>
      </div>

      <el-table :data="pagedList" v-loading="loading" border stripe class="data-table" :height="tableHeight">
        <el-table-column label="物料编码" prop="materialCode" width="160" />
        <el-table-column label="工序" prop="processName" width="120">
          <template #default="{ row }">{{ row.processName || '—' }}</template>
        </el-table-column>
        <el-table-column label="单价(元)" prop="unitPrice" width="120" align="right">
          <template #default="{ row }">{{ fmt(row.unitPrice) }}</template>
        </el-table-column>
        <el-table-column label="生效日期" prop="effectiveDate" width="120">
          <template #default="{ row }">{{ row.effectiveDate || '—' }}</template>
        </el-table-column>
        <el-table-column label="失效日期" prop="expiryDate" width="120">
          <template #default="{ row }">{{ row.expiryDate || '长期' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <span :class="['status-tag', row.status === '启用' ? 'on' : 'off']">{{ row.status || '启用' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="160" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row as WagePrice)">编辑</el-button>
            <el-button link type="danger" @click="onDelete(row as WagePrice)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-wrap">
        <el-pagination
          v-model:current-page="page.current"
          v-model:page-size="page.size"
          :page-sizes="[20, 50, 100]"
          :total="list.length"
          layout="total, sizes, prev, pager, next"
          background
        />
      </div>

      <el-dialog v-model="dialog.visible" :title="dialog.isEdit ? '编辑单价' : '新增单价'" width="500px" append-to-body>
        <el-form :model="form" label-width="110px">
          <el-form-item label="物料编码" required>
            <el-input v-model="form.materialCode" placeholder="必填，单价匹配键" class="full" />
          </el-form-item>
          <el-form-item label="工序">
            <el-select v-model="form.processName" placeholder="选择工序（可空）" filterable class="full" clearable>
              <el-option v-for="p in processList" :key="p.id" :label="p.processName" :value="p.processName" />
            </el-select>
          </el-form-item>
          <el-form-item label="单价(元)" required>
            <el-input-number v-model="form.unitPrice" :min="0" :step="0.01" :precision="4" class="full" />
          </el-form-item>
          <el-form-item label="生效日期">
            <el-date-picker v-model="form.effectiveDate" type="date" value-format="YYYY-MM-DD" placeholder="空=立即生效" class="full" />
          </el-form-item>
          <el-form-item label="失效日期">
            <el-date-picker v-model="form.expiryDate" type="date" value-format="YYYY-MM-DD" placeholder="空=长期有效" class="full" />
          </el-form-item>
          <el-form-item label="状态">
            <el-radio-group v-model="form.status">
              <el-radio value="启用">启用</el-radio>
              <el-radio value="停用">停用</el-radio>
            </el-radio-group>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="dialog.visible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="onSave">保存</el-button>
        </template>
      </el-dialog>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listPrice, savePrice, deletePrice } from '@/api/wage/price'
import { listProcess } from '@/api/wage/process'
import type { WagePrice, WageProcess } from '@/api/wage/types'

onMounted(() => {
  loadProcessOptions()
  load()
})

const loading = ref(false)
const saving = ref(false)
const exporting = ref(false)
const list = ref<WagePrice[]>([])
const page = reactive({ current: 1, size: 20 })
const tableHeight = ref(window.innerHeight * 0.8)
const onResize = () => (tableHeight.value = window.innerHeight * 0.8)
onMounted(() => window.addEventListener('resize', onResize))
onBeforeUnmount(() => window.removeEventListener('resize', onResize))

const pagedList = computed(() => {
  const start = (page.current - 1) * page.size
  return list.value.slice(start, start + page.size)
})
const processList = ref<WageProcess[]>([])
const query = reactive({ processName: '', status: '', keyword: '' })
const dialog = reactive({ visible: false, isEdit: false, id: '' as string })
const form = reactive({
  materialCode: '',
  processName: '',
  unitPrice: 0,
  effectiveDate: '' as string | undefined,
  expiryDate: '' as string | undefined,
  status: '启用',
})

function fmt(v?: number) {
  return v == null ? '—' : Number(v).toFixed(4).replace(/\.?0+$/, '')
}

async function loadProcessOptions() {
  const { data } = await listProcess()
  processList.value = data || []
}

async function load() {
  loading.value = true
  try {
    const { data } = await listPrice({
      processName: query.processName || undefined,
      status: query.status || undefined,
      keyword: query.keyword || undefined,
    })
    list.value = data || []
    page.current = 1
  } finally {
    loading.value = false
  }
}

function openAdd() {
  Object.assign(form, {
    materialCode: '',
    processName: '',
    unitPrice: 0,
    effectiveDate: undefined,
    expiryDate: undefined,
    status: '启用',
  })
  dialog.isEdit = false
  dialog.id = ''
  dialog.visible = true
}

function openEdit(row: WagePrice) {
  Object.assign(form, {
    materialCode: row.materialCode,
    processName: row.processName || '',
    unitPrice: Number(row.unitPrice),
    effectiveDate: row.effectiveDate || undefined,
    expiryDate: row.expiryDate || undefined,
    status: row.status || '启用',
  })
  dialog.isEdit = true
  dialog.id = row.id
  dialog.visible = true
}

async function onSave() {
  if (!form.materialCode.trim()) {
    ElMessage.warning('请填写物料编码')
    return
  }
  saving.value = true
  try {
    await savePrice({
      id: dialog.isEdit ? dialog.id : undefined,
      materialCode: form.materialCode,
      processName: form.processName || undefined,
      unitPrice: form.unitPrice,
      effectiveDate: form.effectiveDate || undefined,
      expiryDate: form.expiryDate || undefined,
      status: form.status,
    })
    ElMessage.success('保存成功')
    dialog.visible = false
    load()
  } finally {
    saving.value = false
  }
}

async function onDelete(row: WagePrice) {
  await ElMessageBox.confirm(
    `确认删除「${row.materialCode}${row.processName ? ' · ' + row.processName : ''}」单价记录？`,
    '删除确认',
    { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' },
  )
  await deletePrice(row.id)
  ElMessage.success('已删除')
  load()
}

async function onExport() {
  if (list.value.length === 0) {
    ElMessage.warning('当前查询结果为空，无数据可导出')
    return
  }
  exporting.value = true
  try {
    const mod = await import('xlsx')
    const XLSX = (mod.default ?? mod) as typeof import('xlsx')
    if (!XLSX || !XLSX.writeFile) throw new Error('xlsx 模块加载异常')
    const HEADERS = ['物料编码', '工序', '单价(元)', '生效日期', '失效日期', '状态']
    const data = list.value.map((r) => [
      r.materialCode ?? '',
      r.processName ?? '',
      r.unitPrice ?? '',
      r.effectiveDate ?? '',
      r.expiryDate ?? '长期',
      r.status ?? '启用',
    ])
    const ws = XLSX.utils.aoa_to_sheet([HEADERS, ...data])
    ws['!cols'] = [{ wch: 20 }, { wch: 14 }, { wch: 12 }, { wch: 14 }, { wch: 14 }, { wch: 8 }]
    const wb = XLSX.utils.book_new()
    XLSX.utils.book_append_sheet(wb, ws, '单价工序资料')
    const now = new Date()
    const pad = (n: number) => String(n).padStart(2, '0')
    const fname = `单价工序资料_${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}_${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}.xlsx`
    XLSX.writeFile(wb, fname)
    ElMessage.success(`已导出 ${list.value.length} 条记录`)
  } catch (e: unknown) {
    const msg = e instanceof Error ? e.message : String(e)
    console.error('[单价工序资料] 导出失败:', e)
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
.ipt { width: 160px; }
.kw { width: 220px; }
.full { width: 100%; }
.status-tag {
  display: inline-block;
  padding: 2px 10px;
  font-size: 12px;
  border: 1px solid;
}
.status-tag.on {
  color: $success-color;
  border-color: $success-color;
  background: rgba(0, 255, 148, 0.08);
}
.status-tag.off {
  color: $text-secondary;
  border-color: $border-light;
  background: rgba(122, 141, 166, 0.08);
}
.pagination-wrap {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}
</style>
