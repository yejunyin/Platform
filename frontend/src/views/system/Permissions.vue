<template>
  <div class="permissions-page">
    <div class="page-header">
      <div>
        <h2 class="page-title">权限配置</h2>
        <p class="page-desc">按「大目录 → 子目录」两级粒度，逐个角色配置可访问的业务模块。</p>
      </div>
      <div class="page-actions">
        <el-button @click="loadAll">
          <el-icon><RefreshLeft /></el-icon>刷新
        </el-button>
        <el-button type="primary" :icon="Plus" @click="openAddRole">
          新增角色
        </el-button>
      </div>
    </div>

    <!-- 角色列表卡片 -->
    <div class="roles-grid" v-loading="loading">
      <div
        v-for="row in roles"
        :key="row.roleKey"
        class="role-card"
      >
        <div class="rc-head">
          <el-tag :type="roleTagType(row.roleKey)" effect="dark" size="default">
            {{ row.label }}
          </el-tag>
          <div class="rc-meta">
            <span class="mono rc-key">{{ row.roleKey }}</span>
            <el-tag v-if="row.builtin === 1" size="small" type="info" effect="plain">内置</el-tag>
          </div>
        </div>
        <div v-if="row.description" class="rc-desc">{{ row.description }}</div>

        <div class="rc-perm-summary">
          <span class="rc-summary-label">已分配权限：</span>
          <el-tag size="small" type="success" effect="plain">
            {{ (matrix[row.roleKey] || []).length }} 项
          </el-tag>
          <div class="rc-summary-doms">
            <template v-for="domain in DOMAINS" :key="domain.key">
              <el-tag
                v-if="hasAnySubOfDomain(row.roleKey, domain.key)"
                size="small"
                effect="light"
                class="rc-dom-tag"
              >
                {{ domain.label }}
              </el-tag>
            </template>
          </div>
        </div>

        <div class="rc-actions">
          <el-button type="primary" :icon="Lock" @click="openPermDialog(row as RoleRow)">
            配置权限
          </el-button>
          <el-button
            v-if="row.builtin !== 1"
            link type="danger"
            @click="handleDeleteRole(row as RoleRow)"
          >
            删除角色
          </el-button>
          <span v-else class="rc-builtin-tip">内置角色不可删除</span>
        </div>
      </div>

      <el-empty v-if="!loading && roles.length === 0" description="暂无角色，请先新增" />
    </div>

    <!-- 说明卡片 -->
    <div class="info-card">
      <h3 class="info-title"><el-icon><InfoFilled /></el-icon>说明</h3>
      <ul class="info-list">
        <li>权限以「大目录 → 子目录」两级为粒度，可精确控制每个角色能看到的具体页面。</li>
        <li><strong>工作台（dashboard）</strong>是所有角色的默认权限，不可取消。</li>
        <li>admin 角色拥有全部权限且不可取消；内置角色（admin/manager/operator/viewer/guest）不可删除。</li>
        <li>侧边栏顶级菜单的可见性取决于该大目录下是否至少有一个子目录被勾选。</li>
      </ul>
    </div>

    <!-- 配置权限弹窗 -->
    <el-dialog
      v-model="permDialogVisible"
      :title="permDialogTitle"
      width="680px"
      top="6vh"
      class="perm-dialog"
      @close="closePermDialog"
    >
      <div class="perm-dialog-content" v-loading="permDialogLoading">
        <!-- 角色信息 -->
        <div class="pd-role-info" v-if="currentRole">
          <el-tag :type="roleTagType(currentRole.roleKey)" effect="dark" size="default">
            {{ currentRole.label }}
          </el-tag>
          <span class="mono pd-role-key">{{ currentRole.roleKey }}</span>
          <span v-if="currentRole.builtin === 1" class="pd-builtin-tag">内置角色</span>
        </div>

        <!-- 按大目录分组的权限树 -->
        <div class="perm-tree">
          <div
            v-for="domain in DOMAINS"
            :key="domain.key"
            class="perm-domain-block"
            :class="{ 'is-expanded': expandedDomains.has(domain.key) }"
          >
            <!-- 大目录行 -->
            <div class="pd-domain-row" @click="toggleDomain(domain.key)">
              <el-icon class="pd-arrow" :class="{ 'is-open': expandedDomains.has(domain.key) }">
                <ArrowRight />
              </el-icon>
              <el-icon class="pd-domain-icon"><component :is="domain.icon" /></el-icon>
              <span class="pd-domain-label">{{ domain.label }}</span>
              <span class="pd-domain-count">
                {{ selectedSubCountOfDomain(currentRole?.roleKey || '', domain.key) }}
                /
                {{ SUBDOMAINS_BY_DOMAIN[domain.key].length }}
              </span>
              <el-checkbox
                class="pd-domain-checkbox"
                :model-value="isDomainFullySelected(currentRole?.roleKey || '', domain.key)"
                :indeterminate="isDomainPartiallySelected(currentRole?.roleKey || '', domain.key)"
                :disabled="isDomainDisabled(currentRole?.roleKey || '', domain.key)"
                @change="(val: boolean) => setDomainAll(domain.key, val)"
                @click.stop
              >
                全选
              </el-checkbox>
            </div>

            <!-- 子目录：flex-wrap 换行平铺 -->
            <div
              v-if="expandedDomains.has(domain.key)"
              class="pd-sub-list"
            >
              <el-checkbox-group v-model="currentSubs" class="pd-sub-group">
                <el-checkbox
                  v-for="sub in SUBDOMAINS_BY_DOMAIN[domain.key]"
                  :key="sub.key"
                  :value="sub.key"
                  :disabled="isSubDomainDisabled(sub.key, currentRole)"
                  class="pd-sub-checkbox"
                >
                  <span class="pd-sub-label" :title="sub.label">{{ sub.label }}</span>
                </el-checkbox>
              </el-checkbox-group>
            </div>
          </div>
        </div>
      </div>

      <template #footer>
        <el-button @click="permDialogVisible = false">取消</el-button>
        <el-button type="success" :loading="permDialogSaving" @click="handleSaveRolePerm">
          <el-icon><Check /></el-icon>保存权限
        </el-button>
      </template>
    </el-dialog>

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
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { RefreshLeft, Plus, InfoFilled, Lock, Check, ArrowRight } from '@element-plus/icons-vue'
import { DOMAINS, SUBDOMAINS_BY_DOMAIN, SUB_DOMAINS, savePermissionMatrix } from '@/config/permissions'
import { permissionApi } from '@/api/permission'
import { roleApi, type RoleRow } from '@/api/role'
import type { SubDomainKey, DomainKey } from '@/config/permissions'

const loading = ref(false)
const submitting = ref(false)

const roles = ref<RoleRow[]>([])
/** 矩阵：roleKey → SubDomainKey[] */
const matrix = reactive<Record<string, SubDomainKey[]>>({})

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

// ====== 配置权限弹窗 ======
const permDialogVisible = ref(false)
const permDialogLoading = ref(false)
const permDialogSaving = ref(false)
const currentRole = ref<RoleRow | null>(null)
/** 当前弹窗里正在编辑的子目录数组（直接绑定 checkbox-group） */
const currentSubs = ref<SubDomainKey[]>([])
/** 哪些大目录是展开状态（默认全部展开） */
const expandedDomains = reactive<Set<DomainKey>>(new Set(DOMAINS.map(d => d.key)))

const permDialogTitle = computed(() => {
  if (!currentRole.value) return '配置权限'
  return `配置权限 —— ${currentRole.value.label}（${currentRole.value.roleKey}）`
})

const roleTagType = (key: string): 'primary' | 'success' | 'warning' | 'info' | 'danger' => {
  const map: Record<string, 'primary' | 'success' | 'warning' | 'info' | 'danger'> = {
    admin: 'danger', manager: 'warning', operator: 'success', viewer: 'info', guest: 'info',
  }
  return map[key] ?? 'primary'
}

/** 判断某个子目录 checkbox 是否应该 disabled */
const isSubDomainDisabled = (subKey: SubDomainKey, row: RoleRow | null): boolean => {
  if (!row) return false
  if (subKey === 'dashboard:index') return true
  if (row.roleKey === 'admin') return true // admin 强制全选
  return false
}

/** 某角色是否拥有某大目录下至少一个子目录（用于角色卡片显示） */
const hasAnySubOfDomain = (roleKey: string, domainKey: DomainKey): boolean => {
  const subs = matrix[roleKey] || []
  const prefix = `${domainKey}:`
  return subs.some(s => s.startsWith(prefix))
}

/** 某角色在某大目录下选中的子目录数 */
const selectedSubCountOfDomain = (roleKey: string, domainKey: DomainKey): number => {
  const subs = matrix[roleKey] || []
  const total = SUBDOMAINS_BY_DOMAIN[domainKey]
  return subs.filter(s => total.some(t => t.key === s)).length
}

/** 大目录是否全选 */
const isDomainFullySelected = (roleKey: string, domainKey: DomainKey): boolean => {
  const total = SUBDOMAINS_BY_DOMAIN[domainKey]
  if (total.length === 0) return false
  const subs = matrix[roleKey] || []
  // 全选 = 所有子目录 key 都在 subs 里（disabled 的也算已选）
  return total.every(t => subs.includes(t.key))
}

/** 大目录是否部分选中 */
const isDomainPartiallySelected = (roleKey: string, domainKey: DomainKey): boolean => {
  const total = SUBDOMAINS_BY_DOMAIN[domainKey]
  const subs = matrix[roleKey] || []
  const selectedCount = total.filter(t => subs.includes(t.key)).length
  return selectedCount > 0 && selectedCount < total.length
}

/** 大目录行的全选 checkbox 是否 disabled */
const isDomainDisabled = (roleKey: string, domainKey: DomainKey): boolean => {
  if (roleKey === 'admin') return true
  // 只有一个子目录的大目录（dashboard），不需要"全选"按钮
  if (SUBDOMAINS_BY_DOMAIN[domainKey].length <= 1) return true
  return false
}

/** 展开/折叠某大目录 */
const toggleDomain = (domainKey: DomainKey) => {
  if (expandedDomains.has(domainKey)) expandedDomains.delete(domainKey)
  else expandedDomains.add(domainKey)
}

/** 某大目录 全选/清空 */
const setDomainAll = (domainKey: DomainKey, checked: boolean) => {
  const total = SUBDOMAINS_BY_DOMAIN[domainKey]
  if (checked) {
    // 全选
    for (const t of total) {
      if (!currentSubs.value.includes(t.key)) currentSubs.value.push(t.key)
    }
  } else {
    // 清空（但保留 disabled 的，比如 dashboard:index）
    for (const t of total) {
      if (isSubDomainDisabled(t.key, currentRole.value)) continue
      const idx = currentSubs.value.indexOf(t.key)
      if (idx >= 0) currentSubs.value.splice(idx, 1)
    }
  }
}

/** 打开权限配置弹窗 */
const openPermDialog = async (row: RoleRow) => {
  currentRole.value = row
  permDialogLoading.value = true
  permDialogVisible.value = true
  // 深拷贝当前矩阵里该角色的权限，避免弹窗里的修改直接影响全局 matrix
  await new Promise(r => setTimeout(r, 50)) // 让弹窗先渲染出来
  currentSubs.value = [...(matrix[row.roleKey] || [])]
  permDialogLoading.value = false
}

const closePermDialog = () => {
  currentRole.value = null
  currentSubs.value = []
}

/** 保存弹窗里的权限到后端 */
const handleSaveRolePerm = async () => {
  if (!currentRole.value) return
  permDialogSaving.value = true
  try {
    // 把当前编辑结果写回 matrix
    const roleKey = currentRole.value.roleKey
    matrix[roleKey] = [...currentSubs.value]

    // 强制：admin 必须包含所有子目录，所有角色必须包含 dashboard:index
    for (const key of Object.keys(matrix)) {
      if (!matrix[key].includes('dashboard:index')) matrix[key].push('dashboard:index')
    }
    if (matrix.admin) {
      for (const k of SUB_DOMAINS.map(s => s.key)) {
        if (!matrix.admin.includes(k)) matrix.admin.push(k)
      }
    }

    await permissionApi.saveMatrix(matrix as any)
    // 同步写 localStorage，确保当前会话的权限检查立即生效（无需重新登录）
    savePermissionMatrix(matrix as any)
    ElMessage.success(`角色「${currentRole.value.label}」的权限已保存`)
    permDialogVisible.value = false
  } catch { /* 拦截器已弹提示 */ }
  finally { permDialogSaving.value = false }
}

// ====== 数据加载 ======
const loadAll = async () => {
  loading.value = true
  try {
    const [rolesRes, permRes] = await Promise.all([roleApi.list(), permissionApi.matrix()])
    roles.value = rolesRes.data ?? []

    // 初始化矩阵
    Object.keys(matrix).forEach(k => { delete (matrix as any)[k] })
    for (const r of roles.value) { matrix[r.roleKey] = [] }

    // 填充权限（兼容旧版大目录 key 自动展开）
    if (permRes.data) {
      for (const [role, keys] of Object.entries(permRes.data)) {
        if ((matrix as any)[role] === undefined) continue
        const expanded: SubDomainKey[] = []
        for (const k of keys as string[]) {
          if (k.includes(':')) {
            expanded.push(k)
          } else {
            expanded.push(...SUB_DOMAINS.filter(s => s.domain === k).map(s => s.key))
          }
        }
        matrix[role] = [...new Set(expanded)]
      }
    }

    // 强制注入
    for (const key of Object.keys(matrix)) {
      if (!matrix[key].includes('dashboard:index')) matrix[key].push('dashboard:index')
    }
    if (matrix.admin) {
      for (const k of SUB_DOMAINS.map(s => s.key)) {
        if (!matrix.admin.includes(k)) matrix.admin.push(k)
      }
    }

    // 把从后端拉到的最新权限矩阵也同步写 localStorage
    savePermissionMatrix(matrix as any)
  } finally {
    loading.value = false
  }
}

// ====== 新增角色 ======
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
      ElMessage.success('角色创建成功，请为其配置权限')
      dialogVisible.value = false
      await loadAll()
    } catch { /* request interceptor 已弹提示 */ }
    finally { submitting.value = false }
  })
}

// ====== 删除角色 ======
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

onMounted(() => loadAll())
</script>

<style lang="scss" scoped>
@use '@/styles/variables.scss' as v;

.permissions-page { padding: 20px; color: #e6ecf5; }
.page-header { display: flex; justify-content: space-between; align-items: flex-end; margin-bottom: 18px; flex-wrap: wrap; gap: 10px; }
.page-title { font-size: 20px; font-weight: 600; margin: 0 0 6px; color: #fff; }
.page-desc { font-size: 13px; color: v.$text-secondary; margin: 0; }
.page-actions { display: flex; gap: 10px; }

// ===== 角色卡片网格 =====
.roles-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
  gap: 14px;
  margin-bottom: 16px;
}

.role-card {
  background: v.$panel-bg;
  border: 1px solid v.$border-color;
  border-radius: 4px;
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  transition: border-color .15s;
  &:hover { border-color: v.$primary-color; }
}

.rc-head { display: flex; flex-direction: column; gap: 4px; }
.rc-meta { display: flex; align-items: center; gap: 6px; }
.rc-key { font-size: 11px; color: v.$text-secondary; letter-spacing: 0.05em; }
.rc-desc { font-size: 12px; color: v.$text-secondary; line-height: 1.4; }

.rc-perm-summary {
  background: rgba(26,179,255,0.04);
  border: 1px solid rgba(26,179,255,0.15);
  border-radius: 3px;
  padding: 8px 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.rc-summary-label { font-size: 11px; color: v.$text-secondary; letter-spacing: 0.06em; }
.rc-summary-doms {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.rc-dom-tag { font-size: 11px !important; }

.rc-actions {
  display: flex;
  gap: 10px;
  align-items: center;
  padding-top: 4px;
  border-top: 1px dashed v.$border-color;
}
.rc-builtin-tip { font-size: 12px; color: v.$text-secondary; }

// ===== 权限配置弹窗 =====
.perm-dialog {
  :deep(.el-dialog) {
    background: v.$panel-bg;
    border: 1px solid v.$border-color;
  }
  :deep(.el-dialog__header) {
    border-bottom: 1px solid v.$border-color;
    padding: 14px 20px;
    margin-right: 0;
  }
  :deep(.el-dialog__title) { color: #fff; font-weight: 600; }
  :deep(.el-dialog__body) { padding: 0; }
  :deep(.el-dialog__footer) {
    border-top: 1px solid v.$border-color;
    padding: 12px 20px;
    background: rgba(0,0,0,0.15);
  }
}

.perm-dialog-content {
  padding: 16px 20px;
  max-height: 62vh;
  overflow-y: auto;
}

.pd-role-info {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  background: rgba(26,179,255,0.06);
  border: 1px solid rgba(26,179,255,0.2);
  border-radius: 4px;
  margin-bottom: 16px;
}
.pd-role-key { font-size: 12px; color: v.$text-secondary; }
.pd-builtin-tag {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 2px;
  background: rgba(144,147,153,0.2);
  color: v.$text-secondary;
}

.perm-tree { display: flex; flex-direction: column; gap: 2px; }

.perm-domain-block {
  border: 1px solid v.$border-color;
  border-radius: 3px;
  overflow: hidden;
  &.is-expanded { border-color: rgba(26,179,255,0.25); }
}

.pd-domain-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 14px;
  background: linear-gradient(90deg, rgba(26,179,255,0.08), transparent);
  cursor: pointer;
  user-select: none;
  transition: background .15s;
  &:hover { background: linear-gradient(90deg, rgba(26,179,255,0.15), transparent); }
}
.pd-arrow {
  font-size: 12px;
  color: v.$text-secondary;
  transition: transform .2s;
  &.is-open { transform: rotate(90deg); color: v.$primary-color; }
}
.pd-domain-icon { font-size: 16px; color: v.$primary-color; }
.pd-domain-label { font-weight: 600; color: #fff; flex: 1; font-size: 13px; }
.pd-domain-count {
  font-family: v.$font-mono;
  font-size: 11px;
  color: v.$text-secondary;
  margin-right: 6px;
}
.pd-domain-checkbox {
  font-size: 12px;
  :deep(.el-checkbox__label) { color: v.$text-regular; }
}

// 子目录：flex-wrap 换行平铺
.pd-sub-list {
  padding: 12px 14px;
  background: rgba(0,0,0,0.12);
  border-top: 1px solid rgba(26,179,255,0.15);
}
.pd-sub-group {
  display: flex;
  flex-wrap: wrap;
  gap: 10px 18px;
  :deep(.el-checkbox) {
    margin-right: 0;
    height: 30px;
    line-height: 30px;
  }
  :deep(.el-checkbox__label) {
    color: v.$text-regular;
    font-size: 12px;
  }
}
.pd-sub-checkbox {
  // 让 checkbox 更紧凑
}
.pd-sub-label {
  max-width: 160px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

// ===== 说明 =====
.info-card { background: v.$panel-bg; border: 1px dashed v.$border-color; border-radius: 4px; padding: 14px 18px; }
.info-title { display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 600; margin: 0 0 10px; color: v.$primary-color; :deep(.el-icon) { font-size: 16px; } }
.info-list { margin: 0; padding-left: 20px; line-height: 2; font-size: 13px; color: v.$text-regular; li::marker { color: v.$primary-color; } }
.form-tip { margin-top: 4px; font-size: 12px; color: v.$text-secondary; }
</style>
