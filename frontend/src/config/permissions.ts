/**
 * 权限配置 —— 基于大目录（顶级菜单路径 prefix）进行访问控制
 *
 * 大目录划分：
 *   dashboard  → 工作台
 *   task       → 任务中心
 *   qms        → 质量管理
 *   wage       → 工资核算
 *   system     → 系统管理（权限配置页归属此目录）
 */

/** 大目录标识 */
export type DomainKey = 'dashboard' | 'task' | 'qms' | 'wage' | 'system'

/** 角色标识 */
export type RoleKey = 'admin' | 'manager' | 'operator' | 'viewer' | 'guest'

/** 大目录元信息 */
export interface DomainMeta {
  key: DomainKey
  label: string
  icon: string
  /** 路由前缀（用于匹配路由 path 的第一段） */
  path: string
}

/** 角色元信息 */
export interface RoleMeta {
  key: RoleKey
  label: string
  description: string
}

/** 权限矩阵：role -> domainKey[] 表示该角色可访问的大目录集合 */
export type PermissionMatrix = Record<RoleKey, DomainKey[]>

/** 所有大目录 */
export const DOMAINS: DomainMeta[] = [
  { key: 'dashboard', label: '工作台',     icon: 'House',         path: '/dashboard' },
  { key: 'task',      label: '任务中心',   icon: 'Tickets',       path: '/task' },
  { key: 'qms',       label: '质量管理',   icon: 'CircleCheck',   path: '/qms' },
  { key: 'wage',      label: '工资核算',   icon: 'Money',         path: '/wage' },
  { key: 'system',    label: '系统管理',   icon: 'Setting',       path: '/system' },
]

/** 所有角色 */
export const ROLES: RoleMeta[] = [
  { key: 'admin',    label: '系统管理员', description: '拥有所有权限，可配置系统' },
  { key: 'manager',  label: '部门主管',   description: '管理所在部门，查看所有业务模块' },
  { key: 'operator', label: '操作员',     description: '日常业务操作，受限访问' },
  { key: 'viewer',   label: '只读用户',   description: '仅可查看工作台和部分看板' },
  { key: 'guest',    label: '访客',       description: '仅可访问工作台' },
]

/** 默认权限矩阵（首次初始化时写入 localStorage） */
export const DEFAULT_PERMISSIONS: PermissionMatrix = {
  admin:    ['dashboard', 'task', 'qms', 'wage', 'system'],
  manager:  ['dashboard', 'task', 'qms', 'wage'],
  operator: ['dashboard', 'task', 'qms'],
  viewer:   ['dashboard', 'task'],
  guest:    ['dashboard'],
}

/** localStorage 存储键 */
export const PERMISSION_STORAGE_KEY = 'permission_matrix'

/** 从 localStorage 加载权限矩阵，不存在则写入默认值并返回 */
export function loadPermissionMatrix(): PermissionMatrix {
  try {
    const raw = localStorage.getItem(PERMISSION_STORAGE_KEY)
    if (raw) {
      const parsed = JSON.parse(raw) as PermissionMatrix
      // 简单校验：必须包含 admin 键
      if (parsed && parsed.admin) return parsed
    }
  } catch {
    // ignore
  }
  // 首次使用：写入默认值
  localStorage.setItem(PERMISSION_STORAGE_KEY, JSON.stringify(DEFAULT_PERMISSIONS))
  return { ...DEFAULT_PERMISSIONS }
}

/** 保存权限矩阵到 localStorage */
export function savePermissionMatrix(matrix: PermissionMatrix) {
  localStorage.setItem(PERMISSION_STORAGE_KEY, JSON.stringify(matrix))
}

/** 根据路由 path 解析其所属的大目录 key */
export function resolveDomainByPath(path: string): DomainKey | null {
  // 移除 query/hash
  const clean = path.split('?')[0].split('#')[0]
  // 匹配 /xxx/yyy 中的第一段
  const segments = clean.split('/').filter(Boolean)
  if (segments.length === 0) return null
  const first = segments[0]
  const map: Record<string, DomainKey> = {
    dashboard: 'dashboard',
    task:      'task',
    qms:       'qms',
    wage:      'wage',
    system:    'system',
  }
  return map[first] ?? null
}

/** 检查指定角色是否可访问指定大目录 */
export function canAccessDomain(role: RoleKey, domain: DomainKey, matrix?: PermissionMatrix): boolean {
  const m = matrix ?? loadPermissionMatrix()
  return m[role]?.includes(domain) ?? false
}

/** 检查指定角色是否可访问指定路由 path */
export function canAccessPath(role: RoleKey, path: string, matrix?: PermissionMatrix): boolean {
  // login / 404 等公共页面始终可访问
  if (path === '/login' || path === '/404') return true
  const domain = resolveDomainByPath(path)
  if (!domain) return false
  return canAccessDomain(role, domain, matrix)
}
