import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { ElMessage } from 'element-plus'
import {
  RoleKey,
  DomainKey,
  loadPermissionMatrix,
  canAccessDomain,
  resolveDomainByPath,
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
  role: RoleKey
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
  /** 当前 token 对应的可访问大目录（登录时从后端返回） */
  const accessibleDomains = ref<string[]>([])

  /** 是否已登录（以 token 是否存在为准） */
  const isLoggedIn = computed(() => !!token.value)

  /** 当前角色 */
  const role = computed<RoleKey>(() => userInfo.value.role ?? 'guest')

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
   * 登录（调后端 /api/v1/auth/login）
   * 成功后写入 token / userInfo / accessibleDomains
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
    accessibleDomains.value = d.accessibleDomains || []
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
      accessibleDomains.value = res.data.accessibleDomains || []
    }
  }

  /** 登出 —— 先清本地状态再异步调后端，确保路由守卫立刻感知到未登录 */
  const logout = async () => {
    // 先清本地（同步，立即生效）
    token.value = ''
    userInfo.value = { ...GUEST_USER }
    accessibleDomains.value = []
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_INFO_KEY)
    // 再异步通知后端销毁 token（不阻塞）
    try { await authApi.logout() } catch { /* ignore */ }
  }

  /** 判断当前用户是否可访问指定大目录（优先用后端返回的 accessibleDomains，无则 fallback 到 localStorage 权限矩阵） */
  const hasDomainAccess = (domain: RoleKey extends never ? never : import('@/config/permissions').DomainKey): boolean => {
    if (!isLoggedIn.value) return false
    // 优先用后端返回的 accessibleDomains（登录时存的）
    if (accessibleDomains.value.length > 0) {
      return accessibleDomains.value.includes(domain)
    }
    // fallback：从 localStorage 权限矩阵查
    return canAccessDomain(role.value as any, domain as any, loadPermissionMatrix())
  }

  /** 判断当前用户是否可访问指定路由 path */
  const hasPathAccess = (path: string): boolean => {
    if (!isLoggedIn.value) return false
    const dom = resolveDomainByPath(path)
    if (!dom) return false
    return hasDomainAccess(dom)
  }

  return {
    token,
    userInfo,
    accessibleDomains,
    isLoggedIn,
    role,
    isAdmin,
    setToken,
    setUserInfo,
    login,
    fetchMe,
    logout,
    hasDomainAccess,
    hasPathAccess,
  }
})
