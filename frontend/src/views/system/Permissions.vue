<template>
  <div class="permissions-page">
    <div class="page-header">
      <div>
        <h2 class="page-title">权限配置</h2>
        <p class="page-desc">按「大目录」为分割点（工作台 / 任务中心 / 质量管理 / 工资核算 / 系统管理），配置各角色可访问的业务模块。</p>
      </div>
      <div class="page-actions">
        <el-button @click="loadAll">
          <el-icon><RefreshLeft /></el-icon>刷新
        </el-button>
        <el-button type="primary" :icon="Plus" @click="openAddRole">
          新增角色
        </el-button>
        <el-button type="success" :loading="saving" @click="handleSaveMatrix">
          <el-icon><Check /></el-icon>保存权限
        </el-button>
      </div>
    </div>

    <div class="matrix-card" v-loading="loading">
      <el-table
        :data="roles"
        border stripe
        class="perm-table"
        :header-cell-style="{ background: '#0d1a2e', color: '#e6ecf5', textAlign: 'center' }"
        :cell-style="{ textAlign: 'center' }"
        empty-text="暂无角色，请先新增"
      >
        <el-table-column label="角色" width="220" fixed>
          <template #default="{ row }">
            <div class="role-cell">
              <el-tag :type="roleTagType(row.roleKey)" effect="dark" size="small">
                {{ row.label }}
              </el-tag>
              <div class="role-meta">
                <span class="mono role-key">{{ row.roleKey }}</span>
                <el-tag v-if="row.builtin === 1" size="small" type="info" effect="plain">内置</el-tag>
              </div>
              <div v-if="row.description" class="role-desc">{{ row.description }}</div>
            </div>
          </template>
        </el-table-column>
        <el-table-column
          v-for="domain in DOMAINS"
          :key="domain.key"
          :label="`${domain.label}`"
          min-width="140"
        >
          <template #default="{ row }">
            <el-checkbox-group v-model="matrix[row.roleKey]">
              <el-checkbox
                :value="domain.key"
                :disabled="domain.key === 'dashboard' || row.roleKey === 'admin'"
              >
                <span class="domain-label">{{ domain.label }}</span>
              </el-checkbox>
            </el-checkbox-group>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.builtin !== 1"
              link type="danger" size="small"
              @click="handleDeleteRole(row as RoleRow)"
            >
              删除
            </el-button>
            <span v-else style="color:#6b7a90;font-size:12px">不可删</span>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div class="info-card">
      <h3 class="info-title"><el-icon><InfoFilled /></el-icon>说明</h3>
      <ul class="info-list">
        <li>权限以「大目录」为分割点，即顶级路由（/dashboard、/task、/qms、/wage、/system）。</li>
        <li><strong>工作台（dashboard）</strong>是所有角色的默认权限，不可取消。</li>
        <li>admin 角色拥有全部目录权限且不可取消；内置角色（admin/manager/operator/viewer/guest）不可删除。</li>
        <li>自定义角色通过顶部「新增角色」添加，保存后会写入后端 sys_role 表；配置的权限写入 sys_role_permission。</li>
        <li>删除角色前需确保 sys_user 中没有用户正在使用该角色。</li>
      </ul>
    </div>

    <!-- 新增角色弹窗 -->
    <el-dialog v-model="dialogVisible" title="新增角色" width="460px" @close="resetForm">
      <el-form ref="addFormRef" :model="addForm" :rules="addRules" label-width="100px">
        <el-form-item label="角色标识" prop="roleKey">
          <el-input
            v-model="addForm.roleKey"
            placeholder="英文小写字母开头，如 warehouse_manager"
            maxlength="32"
          >
            <template #append>3-32 位</template>
          </el-input>
          <div class="form-tip">用于数据库存储，创建后不可修改。</div>
        </el-form-item>
        <el-form-item label="角色名称" prop="label">
          <el-input v-model="addForm.label" placeholder="中文显示名，如 仓库管理员" maxlength="32" />
        </el-form-item>
        <el-form-item label="角色描述">
          <el-input
            v-model="addForm.description"
            type="textarea"
            :rows="2"
            placeholder="选填，描述这个角色的职责"
            maxlength="128"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleAddRole">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { RefreshLeft, Check, InfoFilled, Plus } from '@element-plus/icons-vue'
import { DOMAINS } from '@/config/permissions'
import { permissionApi } from '@/api/permission'
import { roleApi, type RoleRow } from '@/api/role'

const loading = ref(false)
const saving = ref(false)
const submitting = ref(false)

const roles = ref<RoleRow[]>([])
const matrix = reactive<Record<string, string[]>>({})

const dialogVisible = ref(false)
const addFormRef = ref<FormInstance>()
const addForm = reactive({ roleKey: '', label: '', description: '' })
const addRules: FormRules = {
  roleKey: [
    { required: true, message: '请输入角色标识', trigger: 'blur' },
    { pattern: /^[a-z][a-z0-9_]{2,31}$/, message: '必须为 3-32 位英文小写字母开头，可含数字/下划线', trigger: 'blur' },
  ],
  label: [{ required: true, message: '请输入角色名称', trigger: 'blur' }],
}

const roleTagType = (key: string): 'primary' | 'success' | 'warning' | 'info' | 'danger' => {
  const map: Record<string, 'primary' | 'success' | 'warning' | 'info' | 'danger'> = {
    admin: 'danger', manager: 'warning', operator: 'success', viewer: 'info', guest: 'info',
  }
  return map[key] ?? 'primary'
}

const loadAll = async () => {
  loading.value = true
  try {
    // 并行拉角色列表 + 权限矩阵
    const [rolesRes, permRes] = await Promise.all([roleApi.list(), permissionApi.matrix()])
    roles.value = rolesRes.data ?? []

    // 初始化矩阵：每个角色先给空数组
    Object.keys(matrix).forEach(k => { delete (matrix as any)[k] })
    for (const r of roles.value) { matrix[r.roleKey] = [] }
    // 填充权限
    if (permRes.data) {
      for (const [role, domains] of Object.entries(permRes.data)) {
        if ((matrix as any)[role] !== undefined) {
          (matrix as any)[role] = [...(domains as string[])]
        }
      }
    }
    // admin 强制包含 system，所有角色强制包含 dashboard
    for (const key of Object.keys(matrix)) {
      if (!matrix[key].includes('dashboard')) matrix[key].push('dashboard')
    }
    if (matrix.admin && !matrix.admin.includes('system')) matrix.admin.push('system')
  } finally {
    loading.value = false
  }
}

const openAddRole = () => { dialogVisible.value = true }
const resetForm = () => { addForm.roleKey = ''; addForm.label = ''; addForm.description = ''; addFormRef.value?.clearValidate() }

const handleAddRole = async () => {
  if (!addFormRef.value) return
  await addFormRef.value.validate(async (valid) => {
    if (!valid) return
    submitting.value = true
    try {
      await roleApi.create({
        roleKey: addForm.roleKey.trim(),
        label: addForm.label.trim(),
        description: addForm.description.trim() || undefined,
      })
      ElMessage.success('角色创建成功，请在下方勾选权限')
      dialogVisible.value = false
      await loadAll()
    } catch { /* request interceptor 已弹提示 */ }
    finally { submitting.value = false }
  })
}

const handleDeleteRole = async (row: RoleRow) => {
  await ElMessageBox.confirm(
    `确定删除角色「${row.label}（${row.roleKey}）」吗？该角色已分配的所有权限也会一并清除。`,
    '删除确认',
    { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' },
  )
  try {
    await roleApi.remove(row.roleKey)
    ElMessage.success('角色已删除')
    await loadAll()
  } catch { /* request interceptor 已弹提示 */ }
}

const handleSaveMatrix = async () => {
  // 保存前强制注入 dashboard（工作台是所有角色的默认权限，不可取消）
  for (const key of Object.keys(matrix)) {
    if (!matrix[key].includes('dashboard')) matrix[key].push('dashboard')
  }
  if (matrix.admin && !matrix.admin.includes('system')) matrix.admin.push('system')
  saving.value = true
  try {
    await permissionApi.saveMatrix(matrix as any)
    ElMessage.success('权限配置已保存')
  } finally { saving.value = false }
}

onMounted(() => loadAll())
</script>

<style lang="scss" scoped>
@use '@/styles/variables.scss' as v;
.permissions-page { padding: 20px; color: #e6ecf5; }
.page-header { display: flex; justify-content: space-between; align-items: flex-end; margin-bottom: 18px; flex-wrap: wrap; gap: 10px; }
.page-title { font-size: 20px; font-weight: 600; margin: 0 0 6px; color: #fff; }
.page-desc { font-size: 13px; color: v.$text-secondary; margin: 0; }
.page-actions { display: flex; gap: 10px; }
.matrix-card { background: v.$panel-bg; border: 1px solid v.$border-color; border-radius: 4px; padding: 16px; margin-bottom: 16px; }
.perm-table { :deep(.el-table th.el-table__cell) { background: #0d1a2e !important; color: #e6ecf5; } }
.role-cell { display: flex; flex-direction: column; gap: 4px; align-items: flex-start; }
.role-meta { display: flex; align-items: center; gap: 6px; }
.role-key { font-size: 11px; color: v.$text-secondary; letter-spacing: 0.05em; }
.role-desc { font-size: 12px; color: v.$text-secondary; line-height: 1.4; max-width: 200px; }
.domain-label { font-size: 12px; color: v.$text-regular; }
.info-card { background: v.$panel-bg; border: 1px dashed v.$border-color; border-radius: 4px; padding: 14px 18px; }
.info-title { display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 600; margin: 0 0 10px; color: v.$primary-color; :deep(.el-icon) { font-size: 16px; } }
.info-list { margin: 0; padding-left: 20px; line-height: 2; font-size: 13px; color: v.$text-regular; li::marker { color: v.$primary-color; } }
.form-tip { margin-top: 4px; font-size: 12px; color: v.$text-secondary; }
</style>
