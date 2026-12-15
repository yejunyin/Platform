/**
 * 权限配置 —— 基于「大目录 + 子目录」的层级访问控制
 *
 * 大目录（顶级菜单，DomainKey）：
 *   dashboard  → 工作台
 *   task       → 任务中心
 *   qms        → 质量管理
 *   wage       → 工资核算
 *   system     → 系统管理
 *
 * 子目录（子菜单 / 路由级权限，SubDomainKey）：
 *   格式：`${domain}:${sub}`，如 wage:report、task:pending
 *   顶级菜单的可见性 = 是否拥有该 domain 下任意子目录权限
 *   子菜单/路由的可见性 = 是否拥有对应子目录权限
 */

/** 大目录（顶级菜单）标识 */
export type DomainKey = 'dashboard' | 'task' | 'qms' | 'wage' | 'system'

/** 子目录（子菜单/路由级）标识，格式 domain:sub */
export type SubDomainKey = string

/** 角色标识 */
export type RoleKey = 'admin' | 'manager' | 'operator' | 'viewer' | 'guest' | string

/** 大目录元信息 */
export interface DomainMeta {
  key: DomainKey
  label: string
  icon: string
  /** 路由前缀（用于匹配路由 path 的第一段） */
  path: string
}

/** 子目录元信息 */
export interface SubDomainMeta {
  /** 完整 key，如 wage:report */
  key: SubDomainKey
  /** 所属大目录 */
  domain: DomainKey
  /** 子路由 path（不含前缀），如 report */
  subPath: string
  /** 显示名称 */
  label: string
  /** 图标 */
  icon?: string
}

/** 角色元信息 */
export interface RoleMeta {
  key: RoleKey
  label: string
  description: string
}

/** 权限矩阵：role -> SubDomainKey[] 表示该角色可访问的子目录集合 */
export type PermissionMatrix = Record<RoleKey, SubDomainKey[]>

/** 所有大目录 */
export const DOMAINS: DomainMeta[] = [
  { key: 'dashboard', label: '工作台',     icon: 'House',         path: '/dashboard' },
  { key: 'task',      label: '任务中心',   icon: 'Tickets',       path: '/task' },
  { key: 'qms',       label: '质量管理',   icon: 'CircleCheck',   path: '/qms' },
  { key: 'wage',      label: '工资核算',   icon: 'Money',         path: '/wage' },
  { key: 'system',    label: '系统管理',   icon: 'Setting',       path: '/system' },
]

/** 子目录定义（按大目录分组） */
export const SUB_DOMAINS: SubDomainMeta[] = [
  // dashboard —— 顶级即唯一页面
  { key: 'dashboard:index', domain: 'dashboard', subPath: '',       label: '工作台',       icon: 'House' },

  // task —— 任务中心
  { key: 'task:pending',          domain: 'task', subPath: 'pending',          label: '待办任务',     icon: 'Clock' },
  { key: 'task:done',             domain: 'task', subPath: 'done',             label: '已办任务',     icon: 'Finished' },
  { key: 'task:statistics',       domain: 'task', subPath: 'statistics',       label: '任务统计',     icon: 'DataAnalysis' },
  { key: 'task:material-call',    domain: 'task', subPath: 'material-call',    label: '物料呼叫',     icon: 'Box' },
  { key: 'task:wms-picking',      domain: 'task', subPath: 'wms-picking',      label: 'WMS叫料',      icon: 'Van' },
  { key: 'task:wms-pick-task',    domain: 'task', subPath: 'wms-pick-task',    label: '定时领料任务', icon: 'Timer' },
  { key: 'task:wms-one-click-pick', domain: 'task', subPath: 'wms-one-click-pick', label: '一键领料',  icon: 'Lightning' },
  { key: 'task:box-inbound-create', domain: 'task', subPath: 'box-inbound-create', label: '按箱入库',  icon: 'Box' },
  { key: 'task:box-inbound-bind',   domain: 'task', subPath: 'box-inbound-bind',   label: '绑箱推送',  icon: 'Connection' },

  // qms —— 质量管理
  { key: 'qms:iqc',          domain: 'qms', subPath: 'iqc',          label: '来料检验',     icon: 'Box' },
  { key: 'qms:ipqc',         domain: 'qms', subPath: 'ipqc',         label: '过程检验',     icon: 'Monitor' },
  { key: 'qms:fqc',          domain: 'qms', subPath: 'fqc',          label: '成品检验',     icon: 'Files' },
  { key: 'qms:nonconforming', domain: 'qms', subPath: 'nonconforming', label: '不合格品处理', icon: 'WarningFilled' },
  { key: 'qms:report',       domain: 'qms', subPath: 'report',       label: '质量报表',     icon: 'TrendCharts' },
  { key: 'qms:staff',        domain: 'qms', subPath: 'staff',        label: '质检人员维护', icon: 'User' },

  // wage —— 工资核算 ★ 需要拆分子目录
  { key: 'wage:report',       domain: 'wage', subPath: 'report',       label: '生产汇报单查询', icon: 'Tickets' },
  { key: 'wage:check-report', domain: 'wage', subPath: 'check-report', label: '检验报告',       icon: 'DocumentChecked' },
  { key: 'wage:paystat',      domain: 'wage', subPath: 'paystat',      label: '计件复核',       icon: 'DocumentChecked' },
  { key: 'wage:wage-manage', domain: 'wage', subPath: 'wage-manage', label: '工资管理',       icon: 'Wallet' },
  { key: 'wage:staff',       domain: 'wage', subPath: 'staff',       label: '员工基础资料',   icon: 'User' },
  { key: 'wage:groups',      domain: 'wage', subPath: 'groups',      label: '人员小组',       icon: 'UserFilled' },
  { key: 'wage:price',       domain: 'wage', subPath: 'price',       label: '单价工序资料',   icon: 'PriceTag' },
  { key: 'wage:process',     domain: 'wage', subPath: 'process',     label: '工序资料',       icon: 'SetUp' },

  // system —— 系统管理
  { key: 'system:users',       domain: 'system', subPath: 'users',       label: '用户管理', icon: 'UserFilled' },
  { key: 'system:permissions', domain: 'system', subPath: 'permissions', label: '权限配置', icon: 'Lock' },
]

/** 所有角色 */
export const ROLES: RoleMeta[] = [
  { key: 'admin',    label: '系统管理员', description: '拥有所有权限，可配置系统' },
  { key: 'manager',  label: '部门主管',   description: '管理所在部门，查看所有业务模块' },
  { key: 'operator', label: '操作员',     description: '日常业务操作，受限访问' },
  { key: 'viewer',   label: '只读用户',   description: '仅可查看工作台和部分看板' },
  { key: 'guest',    label: '访客',       description: '仅可访问工作台' },
]

/** 按大目录分组的子目录映射 */
export const SUBDOMAINS_BY_DOMAIN: Record<DomainKey, SubDomainMeta[]> = (() => {
  const map = {} as Record<DomainKey, SubDomainMeta[]>
  for (const d of DOMAINS) map[d.key] = []
  for (const s of SUB_DOMAINS) map[s.domain].push(s)
  return map
})()

/** 大目录下的所有子目录 key（便捷获取） */
export function getSubDomainKeys(domain: DomainKey): SubDomainKey[] {
  return SUBDOMAINS_BY_DOMAIN[domain]?.map(s => s.key) ?? []
}

/**
 * 默认权限矩阵
 * 为每个角色分配具体的子目录权限（而非大目录）
 */
function buildDefaultMatrix(): PermissionMatrix {
  const allSubKeys = SUB_DOMAINS.map(s => s.key)
  return {
    admin:    [...allSubKeys], // admin 拥有所有子目录
    manager:  [
      // 工作台
      'dashboard:index',
      // 任务中心
      ...getSubDomainKeys('task'),
      // 质量管理
      ...getSubDomainKeys('qms'),
      // 工资核算 —— 部门主管可查看全部
      ...getSubDomainKeys('wage'),
    ],
    operator: [
      'dashboard:index',
      // 任务中心
      'task:pending', 'task:done', 'task:statistics',
      'task:box-inbound-create', 'task:box-inbound-bind',
      // 质量管理
      ...getSubDomainKeys('qms'),
      // 工资核算 —— 操作员可做日常工资操作
      'wage:report', 'wage:check-report', 'wage:paystat', 'wage:staff', 'wage:groups', 'wage:price', 'wage:process',
      // 不含 wage:wage-manage
    ],
    viewer: [
      'dashboard:index',
      'task:pending', 'task:done', 'task:statistics',
    ],
    guest: [
      'dashboard:index',
    ],
  }
}

/** 默认权限矩阵（首次初始化时写入 localStorage） */
export const DEFAULT_PERMISSIONS: PermissionMatrix = buildDefaultMatrix()

/** localStorage 存储键 */
export const PERMISSION_STORAGE_KEY = 'permission_matrix'
/** 权限矩阵版本号 —— SUB_DOMAINS 变更时递增，触发前端自动重置 */
const PERMISSION_VERSION_KEY = 'permission_matrix_version'
const CURRENT_PERMISSION_VERSION = 3

/** 从 localStorage 加载权限矩阵，不存在则写入默认值并返回
 *
 * 兼容旧版数据：如果 matrix 里存的是旧版大目录 key（如 "wage"、"task"），
 * 自动展开为新版子目录 key（如 "wage:report"、"task:pending"）。
 * 这样整个应用里任何地方读 localStorage 都能拿到正确格式。
 *
 * 版本机制：CURRENT_PERMISSION_VERSION 变更时强制重置为 DEFAULT_PERMISSIONS，
 * 确保新增大目录/子目录后所有角色自动拿到最新权限，避免手动清缓存。
 */
export function loadPermissionMatrix(): PermissionMatrix {
  try {
    const raw = localStorage.getItem(PERMISSION_STORAGE_KEY)
    const savedVersion = parseInt(localStorage.getItem(PERMISSION_VERSION_KEY) || '0', 10)

    // 版本不一致 → 强制重置为当前默认矩阵
    if (savedVersion !== CURRENT_PERMISSION_VERSION || !raw) {
      const fresh = JSON.parse(JSON.stringify(DEFAULT_PERMISSIONS))
      localStorage.setItem(PERMISSION_STORAGE_KEY, JSON.stringify(fresh))
      localStorage.setItem(PERMISSION_VERSION_KEY, String(CURRENT_PERMISSION_VERSION))
      return fresh
    }

    const parsed = JSON.parse(raw) as Record<string, string[]>
    if (parsed && parsed.admin) {
      // 遍历所有角色的权限项，将旧版大目录 key（不含":"的）展开为子目录 key
      const expanded: PermissionMatrix = {}
      for (const [role, keys] of Object.entries(parsed)) {
        const set = new Set<SubDomainKey>()
        for (const k of keys) {
          if (k.includes(':')) {
            set.add(k)
          } else {
            for (const s of SUB_DOMAINS) {
              if (s.domain === k) set.add(s.key)
            }
          }
        }
        expanded[role as RoleKey] = Array.from(set)
      }
      localStorage.setItem(PERMISSION_STORAGE_KEY, JSON.stringify(expanded))
      return expanded
    }
  } catch {
    // ignore
  }
  localStorage.setItem(PERMISSION_STORAGE_KEY, JSON.stringify(DEFAULT_PERMISSIONS))
  localStorage.setItem(PERMISSION_VERSION_KEY, String(CURRENT_PERMISSION_VERSION))
  return JSON.parse(JSON.stringify(DEFAULT_PERMISSIONS))
}

/** 保存权限矩阵到 localStorage */
export function savePermissionMatrix(matrix: PermissionMatrix) {
  localStorage.setItem(PERMISSION_STORAGE_KEY, JSON.stringify(matrix))
  localStorage.setItem(PERMISSION_VERSION_KEY, String(CURRENT_PERMISSION_VERSION))
}

/** 根据路由 path 解析其所属的大目录 key */
export function resolveDomainByPath(path: string): DomainKey | null {
  const clean = path.split('?')[0].split('#')[0]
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

/** 根据路由 path 解析其所属的子目录 key（如 /wage/report → wage:report） */
export function resolveSubDomainByPath(path: string): SubDomainKey | null {
  const clean = path.split('?')[0].split('#')[0]
  const segments = clean.split('/').filter(Boolean)
  if (segments.length === 0) return null

  const first = segments[0]
  const domainMap: Record<string, DomainKey> = {
    dashboard: 'dashboard',
    task:      'task',
    qms:       'qms',
    wage:      'wage',
    system:    'system',
  }
  const domain = domainMap[first]
  if (!domain) return null

  // dashboard 特殊处理：/dashboard 就是 dashboard:index
  if (domain === 'dashboard') return 'dashboard:index'

  // 有第二段路径：/wage/report → wage:report
  if (segments.length >= 2) {
    return `${domain}:${segments[1]}`
  }
  // 没有第二段：/wage → 默认跳到 wage:report，取第一个子目录
  const subs = SUBDOMAINS_BY_DOMAIN[domain]
  return subs?.[0]?.key ?? null
}

/** 检查指定角色是否可访问指定大目录（即拥有该大目录下任意子目录权限） */
export function canAccessDomain(role: RoleKey, domain: DomainKey, matrix?: PermissionMatrix): boolean {
  const m = matrix ?? loadPermissionMatrix()
  const subs = m[role] ?? []
  const prefix = `${domain}:`
  return subs.some(s => s.startsWith(prefix))
}

/** 检查指定角色是否可访问指定子目录 */
export function canAccessSubDomain(role: RoleKey, subDomain: SubDomainKey, matrix?: PermissionMatrix): boolean {
  const m = matrix ?? loadPermissionMatrix()
  return (m[role] ?? []).includes(subDomain)
}

/** 检查指定角色是否可访问指定路由 path */
export function canAccessPath(role: RoleKey, path: string, matrix?: PermissionMatrix): boolean {
  // login / 404 / 403 等公共页面始终可访问
  if (path === '/login' || path === '/404' || path === '/403') return true

  const subDomain = resolveSubDomainByPath(path)
  if (!subDomain) return false
  return canAccessSubDomain(role, subDomain, matrix)
}
