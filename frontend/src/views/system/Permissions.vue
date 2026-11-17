<template>
  <div class="permissions-page">
    <div class="page-header">
      <div>
        <h2 class="page-title">权限配置</h2>
        <p class="page-desc">按「大目录」为分割点（dashboard / task / qms / wage / system），配置各角色可访问的业务模块。</p>
      </div>
      <div class="page-actions">
        <el-button @click="loadMatrix">
          <el-icon><RefreshLeft /></el-icon>刷新
        </el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">
          <el-icon><Check /></el-icon>保存配置
        </el-button>
      </div>
    </div>

    <div class="matrix-card">
      <el-table
        :data="ROLES"
        border stripe
        class="perm-table"
        :header-cell-style="{ background: '#0d1a2e', color: '#e6ecf5', textAlign: 'center' }"
        :cell-style="{ textAlign: 'center' }"
      >
        <el-table-column label="角色" width="180" fixed>
          <template #default="{ row }">
            <div class="role-cell">
              <el-tag :type="roleTagType(row.key)" effect="dark" size="small">
                {{ row.label }}
              </el-tag>
              <div class="role-desc">{{ row.description }}</div>
            </div>
          </template>
        </el-table-column>
        <el-table-column
          v-for="domain in DOMAINS"
          :key="domain.key"
          :label="`${domain.label} (${domain.path})`"
          min-width="160"
        >
          <template #default="{ row }">
            <el-checkbox-group v-model="matrix[(row as any).key]">
              <el-checkbox :value="domain.key" :disabled="(row as any).key === 'admin'">
                <span class="domain-label">{{ domain.label }}</span>
              </el-checkbox>
            </el-checkbox-group>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div class="info-card">
      <h3 class="info-title"><el-icon><InfoFilled /></el-icon>说明</h3>
      <ul class="info-list">
        <li>权限以「大目录」为分割点，即顶级路由（/dashboard、/task、/qms、/wage、/system）。</li>
        <li>admin 角色拥有全部目录权限且不可取消；其他角色的权限可自由勾选。</li>
        <li>保存后会写入后端 sys_role_permission 表，已登录用户需重新登录生效。</li>
      </ul>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { RefreshLeft, Check, InfoFilled } from '@element-plus/icons-vue'
import { ROLES, DOMAINS, DEFAULT_PERMISSIONS, type PermissionMatrix } from '@/config/permissions'
import { permissionApi } from '@/api/permission'

const saving = ref(false)
const loading = ref(false)

const matrix = reactive<Record<string, string[]>>(
  JSON.parse(JSON.stringify(DEFAULT_PERMISSIONS))
)

const roleTagType = (role: string): 'success' | 'warning' | 'info' | 'danger' | undefined => {
  const map: Record<string, 'success' | 'warning' | 'info' | 'danger'> = {
    admin: 'danger', manager: 'warning', operator: 'success', viewer: 'info', guest: 'info',
  }
  return map[role]
}

const loadMatrix = async () => {
  loading.value = true
  try {
    const res = await permissionApi.matrix()
    if (res.data) {
      // 深拷贝到 reactive 对象
      Object.keys(matrix).forEach(k => { (matrix as any)[k] = [] })
      for (const [role, domains] of Object.entries(res.data)) {
        (matrix as any)[role] = [...(domains as string[])]
      }
      // admin 强制包含 system
      if (!matrix.admin.includes('system')) matrix.admin.push('system')
    }
  } finally {
    loading.value = false
  }
}

const handleSave = async () => {
  // 校验 admin 必须包含 system
  if (!matrix.admin.includes('system')) {
    matrix.admin.push('system')
  }
  saving.value = true
  try {
    await permissionApi.saveMatrix(matrix as any)
    ElMessage.success('权限配置已保存')
  } finally {
    saving.value = false
  }
}

onMounted(() => loadMatrix())
</script>

<style lang="scss" scoped>
@use '@/styles/variables.scss' as v;
.permissions-page { padding: 20px; color: #e6ecf5; }
.page-header { display: flex; justify-content: space-between; align-items: flex-end; margin-bottom: 18px; }
.page-title { font-size: 20px; font-weight: 600; margin: 0 0 6px; color: #fff; }
.page-desc { font-size: 13px; color: v.$text-secondary; margin: 0; }
.page-actions { display: flex; gap: 10px; }
.matrix-card { background: v.$panel-bg; border: 1px solid v.$border-color; border-radius: 4px; padding: 16px; margin-bottom: 16px; }
.perm-table { :deep(.el-table th.el-table__cell) { background: #0d1a2e !important; color: #e6ecf5; } }
.role-cell { display: flex; flex-direction: column; gap: 4px; align-items: flex-start; }
.role-desc { font-size: 12px; color: v.$text-secondary; }
.domain-label { font-size: 12px; color: v.$text-regular; }
.info-card { background: v.$panel-bg; border: 1px dashed v.$border-color; border-radius: 4px; padding: 14px 18px; }
.info-title { display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 600; margin: 0 0 10px; color: v.$primary-color; :deep(.el-icon) { font-size: 16px; } }
.info-list { margin: 0; padding-left: 20px; line-height: 2; font-size: 13px; color: v.$text-regular; li::marker { color: v.$primary-color; } }
</style>
