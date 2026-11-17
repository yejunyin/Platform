import { request, type ApiResponse } from '@/utils/request'
import type { RoleKey } from '@/config/permissions'

export interface LoginRequest {
  username: string
  password: string
}

export interface LoginUserData {
  id: number
  username: string
  realName: string
  email: string | null
  phone: string | null
  avatar: string | null
  deptId: number | null
  role: RoleKey
}

export interface LoginResponse {
  token: string
  tokenType: string
  expiresIn: number
  userInfo: LoginUserData
  accessibleDomains: string[]
}

export const authApi = {
  /** 登录 */
  login(data: LoginRequest): Promise<ApiResponse<LoginResponse>> {
    return request.post('/auth/login', data)
  },
  /** 当前用户信息 */
  me(): Promise<ApiResponse<{ userInfo: LoginUserData; accessibleDomains: string[] }>> {
    return request.get('/auth/me')
  },
  /** 登出 */
  logout(): Promise<ApiResponse<void>> {
    return request.post('/auth/logout')
  },
}
