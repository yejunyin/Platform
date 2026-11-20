import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import {
  DomainKey,
  SubDomainKey,
  SUB_DOMAINS,
  loadPermissionMatrix,
  canAccessSubDomain,
  canAccessDomain,
  resolveSubDomainByPath,
} from '@/config/permissions'
import { authApi, type LoginResponse } from '@/api/auth'

export interface UserInfo {
  id: number
  username: string
  realName: string
  avatar: string | null
  email: string | null
  phone: string | null
  deptId: number | null
  role: string
}

const USER_INFO_KEY = 'userInfo'
const TOKEN_KEY = 'token'

/** 未登录时的占位用户信息（保持非 null，避免全项目大量非空断言改动） */
const GUEST_USER: UserInfo = {
  id: 0, username: '', realName: '未登录', avatar: null,
  email: null, phone: null, deptId: null, role: 'guest',
}

/** 从 localStorage 安全读取 */
function readLocalUserInfo(): UserInfo | null {
  try {
    const raw = localStorage.getItem(USER_INFO_KEY)
    if (raw) return JSON.parse(raw) as UserInfo
  } catch { /* ignore */ }
  return null
}

export const useUserStore = defineStore('user', () => {
  // 初始化：从 localStorage 恢复，无则为空
  const token = ref<string>(localStorage.getItem(TOKEN_KEY) || '')
  const userInfo = ref<UserInfo>(readLocalUserInfo() ?? { ...GUEST_USER })
  /** 当前 token 对应的可访问子目录（登录时从后端返回，如 wage:report, task:pending） */
  const accessibleSubDomains = ref<SubDomainKey[]>([])

  /** 是否已登录（以 token 是否存在为准） */
  const isLoggedIn = computed(() => !!token.value)

  /** 当前角色 */
  const role = computed<string>(() => userInfo.value.role ?? 'guest')

  /** 是否管理员（便捷判断） */
  const isAdmin = computed(() => isLoggedIn.value && role.value === 'admin')

  /** 设置 token */
  const setToken = (val: string) => {
    token.value = val
    if (val) localStorage.setItem(TOKEN_KEY, val)
    else localStorage.removeItem(TOKEN_KEY)
  }

  /** 设置用户信息 */
  const setUserInfo = (val: UserInfo) => {
    userInfo.value = val
    localStorage.setItem(USER_INFO_KEY, JSON.stringify(val))
  }

  /**
   * 将后端返回的 domains 数组标准化为子目录数组
   * 后端可能返回旧版 domain key（如 "wage"）或新版 subDomain key（如 "wage:report"）
   */
  const normalizeDomains = (raw: string[] | undefined): SubDomainKey[] => {
    if (!raw || raw.length === 0) return []
    const result: SubDomainKey[] = []
    for (const k of raw) {
      if (k.includes(':')) {
        result.push(k)
      } else {
        // 旧版大目录 → 展开为所有子目录
        for (const s of SUB_DOMAINS) {
          if (s.domain === k) result.push(s.key)
        }
      }
    }
    return [...new Set(result)]
  }

  /**
   * 登录（调后端 /api/v1/auth/login）
   * 成功后写入 token / userInfo / accessibleSubDomains
   */
  const login = async (username: string, password: string): Promise<LoginResponse> => {
    const res = await authApi.login({ username, password })
    if (res.code !== 200 || !res.data) {
      throw new Error(res.message || '登录失败')
    }
    const d = res.data
    setToken(d.token)
    const info: UserInfo = {
      id: Number(d.userInfo.id),
      username: d.userInfo.username,
      realName: d.userInfo.realName,
      avatar: d.userInfo.avatar,
      email: d.userInfo.email,
      phone: d.userInfo.phone,
      deptId: d.userInfo.deptId != null ? Number(d.userInfo.deptId) : null,
      role: d.userInfo.role,
    }
    setUserInfo(info)
    // 兼容：后端返回的可能是旧版 domain key 或新版 subDomain key
    accessibleSubDomains.value = normalizeDomains(
      (d as any).accessibleSubDomains || (d as any).accessibleDomains
    )
    return d
  }

  /** 从后端拉取当前用户信息（刷新会话） */
  const fetchMe = async () => {
    if (!token.value) return
    const res = await authApi.me()
    if (res.code === 200 && res.data) {
      const info: UserInfo = {
        id: Number(res.data.userInfo.id),
        username: res.data.userInfo.username,
        realName: res.data.userInfo.realName,
        avatar: res.data.userInfo.avatar,
        email: res.data.userInfo.email,
        phone: res.data.userInfo.phone,
        deptId: res.data.userInfo.deptId != null ? Number(res.data.userInfo.deptId) : null,
        role: res.data.userInfo.role,
      }
      setUserInfo(info)
      accessibleSubDomains.value = normalizeDomains(
        (res.data as any).accessibleSubDomains || (res.data as any).accessibleDomains
      )
    }
  }

  /** 登出 —— 先清本地状态再异步调后端，确保路由守卫立刻感知到未登录 */
  const logout = async () => {
    token.value = ''
    userInfo.value = { ...GUEST_USER }
    accessibleSubDomains.value = []
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_INFO_KEY)
    try { await authApi.logout() } catch { /* ignore */ }
  }

  /**
   * 判断当前用户是否可访问指定大目录（即拥有该大目录下任意子目录权限）
   * 用于侧边栏顶级菜单的可见性判断
   *
   * 数据源优先级：
   *   1. localStorage 权限矩阵（权限配置页保存后立即写这里，最及时）
   *   2. accessibleSubDomains（登录时后端返回的快照，兜底用）
   */
  const hasDomainAccess = (domain: DomainKey): boolean => {
    if (!isLoggedIn.value) return false
    // 优先读 localStorage 权限矩阵（权限配置的单一可信源）
    try {
      const matrix = loadPermissionMatrix()
      if (matrix && matrix[role.value]) {
        return canAccessDomain(role.value, domain, matrix)
      }
    } catch { /* ignore */ }
    // fallback：登录时后端返回的 accessibleSubDomains
    if (accessibleSubDomains.value.length > 0) {
      const prefix = `${domain}:`
      return accessibleSubDomains.value.some(s => s.startsWith(prefix))
    }
    return false
  }

  /**
   * 判断当前用户是否可访问指定子目录
   * 用于侧边栏子菜单、路由守卫的精确权限判断
   *
   * 数据源优先级：
   *   1. localStorage 权限矩阵（权限配置页保存后立即写这里，最及时）
   *   2. accessibleSubDomains（登录时后端返回的快照，兜底用）
   */
  const hasSubDomainAccess = (subDomain: SubDomainKey): boolean => {
    if (!isLoggedIn.value) return false
    // 优先读 localStorage 权限矩阵（权限配置的单一可信源）
    try {
      const matrix = loadPermissionMatrix()
      if (matrix && matrix[role.value]) {
        return canAccessSubDomain(role.value, subDomain, matrix)
      }
    } catch { /* ignore */ }
    // fallback：登录时后端返回的 accessibleSubDomains
    return accessibleSubDomains.value.includes(subDomain)
  }

  /** 判断当前用户是否可访问指定路由 path（精确到子目录） */
  const hasPathAccess = (path: string): boolean => {
    if (!isLoggedIn.value) return false
    const subDomain = resolveSubDomainByPath(path)
    if (!subDomain) return false
    return hasSubDomainAccess(subDomain)
  }

  return {
    token,
    userInfo,
    accessibleSubDomains,
    isLoggedIn,
    role,
    isAdmin,
    setToken,
    setUserInfo,
    login,
    fetchMe,
    logout,
    hasDomainAccess,
    hasSubDomainAccess,
    hasPathAccess,
  }
})
