<template>
  <div class="users-page">
    <div class="page-header">
      <div>
        <h2 class="page-title">用户管理</h2>
        <p class="page-desc">维护系统账号、分配角色、重置密码。所有数据来自后端 sys_user 表。</p>
      </div>
      <div class="page-actions">
        <el-input
          v-model="form.keyword"
          placeholder="搜索工号 / 姓名"
          clearable
          style="width: 200px"
          @keyup.enter="loadPage"
        >
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-select v-model="form.role" placeholder="角色" clearable style="width: 160px" @change="loadPage">
          <el-option v-for="r in roles" :key="r.roleKey" :label="r.label" :value="r.roleKey" />
        </el-select>
        <el-select v-model="form.status" placeholder="状态" clearable style="width: 120px" @change="loadPage">
          <el-option label="启用" :value="1" />
          <el-option label="停用" :value="0" />
        </el-select>
        <el-button type="primary" @click="openCreate">
          <el-icon><Plus /></el-icon>新增用户
        </el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="list" border stripe class="user-table">
      <el-table-column prop="username" label="工号" width="140" fixed />
      <el-table-column prop="realName" label="姓名" width="120" />
      <el-table-column label="角色" width="120">
        <template #default="{ row }">
          <el-tag :type="roleTagType(row.role)" effect="dark" size="small">
            {{ roleLabel(row.role) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="status" label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.status === 1 ? 'success' : 'danger'" effect="plain" size="small">
            {{ row.status === 1 ? '启用' : '停用' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="createTime" label="创建时间" width="180" />
      <el-table-column prop="updateTime" label="更新时间" width="180" />
      <el-table-column label="操作" width="280" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openEdit(row as UserRow)">编辑</el-button>
          <el-button link type="warning" size="small" @click="handleResetPwd(row as UserRow)">重置密码</el-button>
          <el-button link type="danger" size="small" @click="handleDelete(row as UserRow)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="pagination-wrap">
      <el-pagination
        v-model:current-page="form.pageNum"
        v-model:page-size="form.pageSize"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next, jumper"
        @size-change="loadPage"
        @current-change="loadPage"
      />
    </div>

    <!-- 新增 / 编辑弹窗 -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="520px" @close="resetForm">
      <el-form :model="editForm" :rules="editRules" ref="editRef" label-width="90px">
        <el-form-item label="工号" prop="username">
          <el-input v-model="editForm.username" :disabled="!!editForm.id" placeholder="员工工号，如 LB202604035" />
        </el-form-item>
        <el-form-item label="姓名" prop="realName">
          <el-input v-model="editForm.realName" placeholder="真实姓名" />
        </el-form-item>
        <el-form-item v-if="!editForm.id" label="初始密码" prop="password">
          <el-input v-model="editForm.password" placeholder="默认 123.321（BCrypt 存储）" />
        </el-form-item>
        <el-form-item label="角色" prop="role">
          <el-select v-model="editForm.role" style="width: 100%">
            <el-option v-for="r in roles" :key="r.roleKey" :label="r.label" :value="r.roleKey" />
          </el-select>
        </el-form-item>
        <el-form-item label="邮箱">
          <el-input v-model="editForm.email" placeholder="选填" />
        </el-form-item>
        <el-form-item label="手机">
          <el-input v-model="editForm.phone" placeholder="选填" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="editForm.statusActive" active-value="1" inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox, FormInstance, FormRules } from 'element-plus'
import { Search, Plus } from '@element-plus/icons-vue'
import { userApi, type UserRow } from '@/api/user'
import { roleApi, type RoleRow } from '@/api/role'

const loading = ref(false)
const saving = ref(false)
const list = ref<UserRow[]>([])
const total = ref(0)
const roles = ref<RoleRow[]>([])

const form = reactive({
  pageNum: 1,
  pageSize: 20,
  keyword: '',
  status: undefined as number | undefined,
  role: '' as string | undefined,
})

const dialogVisible = ref(false)
const editRef = ref<FormInstance>()
const editForm = reactive({
  id: null as number | null,
  username: '',
  realName: '',
  password: '123.321',
  role: '',
  email: '',
  phone: '',
  statusActive: '1',
})

const editRules: FormRules = {
  username: [{ required: true, message: '工号不能为空' }],
  realName: [{ required: true, message: '姓名不能为空' }],
  role: [{ required: true, message: '请选择角色' }],
}

const dialogTitle = () => (editForm.id ? '编辑用户' : '新增用户')

const roleLabel = (roleKey: string) => roles.value.find(r => r.roleKey === roleKey)?.label ?? roleKey
const roleTagType = (roleKey: string): 'primary' | 'success' | 'warning' | 'info' | 'danger' => {
  const map: Record<string, 'primary' | 'success' | 'warning' | 'info' | 'danger'> = {
    admin: 'danger', manager: 'warning', operator: 'success', viewer: 'info', guest: 'info',
  }
  return map[roleKey] ?? 'primary'
}

const loadRoles = async () => {
  try {
    const res = await roleApi.list()
    roles.value = res.data ?? []
  } catch { /* ignore */ }
}

const loadPage = async () => {
  loading.value = true
  try {
    const res = await userApi.page({
      pageNum: form.pageNum,
      pageSize: form.pageSize,
      keyword: form.keyword || undefined,
      status: form.status,
      role: form.role || undefined,
    })
    list.value = res.data?.list ?? []
    total.value = res.data?.total ?? 0
  } finally {
    loading.value = false
  }
}

const resetForm = () => {
  editForm.id = null
  editForm.username = ''
  editForm.realName = ''
  editForm.password = '123.321'
  editForm.role = 'operator'
  editForm.email = ''
  editForm.phone = ''
  editForm.statusActive = '1'
  editRef.value?.clearValidate()
}

const openCreate = () => { resetForm(); dialogVisible.value = true }

const openEdit = (row: UserRow) => {
  editForm.id = row.id
  editForm.username = row.username
  editForm.realName = row.realName
  editForm.role = row.role
  editForm.email = row.email ?? ''
  editForm.phone = row.phone ?? ''
  editForm.statusActive = row.status == 1 ? '1' : '0'
  dialogVisible.value = true
}

const submitForm = async () => {
  if (!editRef.value) return
  await editRef.value.validate(async (valid) => {
    if (!valid) return
    saving.value = true
    try {
      if (editForm.id) {
        await userApi.update(editForm.id, {
          realName: editForm.realName,
          role: editForm.role,
          email: editForm.email,
          phone: editForm.phone,
          status: Number(editForm.statusActive),
        })
        ElMessage.success('更新成功')
      } else {
        await userApi.create({
          username: editForm.username,
          realName: editForm.realName,
          password: editForm.password,
          role: editForm.role,
          email: editForm.email,
          phone: editForm.phone,
          status: Number(editForm.statusActive),
        })
        ElMessage.success('新增成功')
      }
      dialogVisible.value = false
      loadPage()
    } finally {
      saving.value = false
    }
  })
}

const handleDelete = async (row: UserRow) => {
  await ElMessageBox.confirm(`确定要删除用户「${row.realName}」(${row.username}) 吗？`, '删除确认', {
    confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning',
  })
  await userApi.remove(row.id)
  ElMessage.success('已删除')
  loadPage()
}

const handleResetPwd = async (row: UserRow) => {
  await ElMessageBox.confirm(
    `确定要把「${row.realName}」的密码重置为 123.321 吗？`, '重置密码',
    { confirmButtonText: '重置', cancelButtonText: '取消', type: 'warning' }
  )
  await userApi.resetPassword(row.id)
  ElMessage.success('密码已重置为 123.321')
}

onMounted(async () => { await loadRoles(); await loadPage() })
</script>

<style lang="scss" scoped>
@use '@/styles/variables.scss' as v;
.users-page { padding: 20px; color: #e6ecf5; }
.page-header { display: flex; justify-content: space-between; align-items: flex-end; margin-bottom: 18px; flex-wrap: wrap; gap: 12px; }
.page-title { font-size: 20px; font-weight: 600; margin: 0 0 6px; color: #fff; }
.page-desc { font-size: 13px; color: v.$text-secondary; margin: 0; }
.page-actions { display: flex; gap: 10px; align-items: center; }
.user-table { :deep(.el-table th.el-table__cell) { background: #0d1a2e !important; color: #e6ecf5; } }
.pagination-wrap { margin-top: 14px; display: flex; justify-content: flex-end; }
</style>
