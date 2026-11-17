import { request, type ApiResponse, type PageResult } from '@/utils/request'

export interface UserRow {
  id: number
  username: string
  realName: string
  email: string | null
  phone: string | null
  avatar: string | null
  deptId: number | null
  role: string
  status: number
  deleted: number
  dingdingId: string | null
  createTime: string
  updateTime: string
}

export const userApi = {
  /** 分页查询 */
  page(params: {
    pageNum?: number
    pageSize?: number
    keyword?: string
    status?: number
    role?: string
  }): Promise<ApiResponse<PageResult<UserRow>>> {
    return request.get('/system/users/page', { params })
  },

  /** 详情 */
  detail(id: number): Promise<ApiResponse<UserRow>> {
    return request.get(`/system/users/${id}`)
  },

  /** 新增 */
  create(data: {
    username: string
    realName: string
    password?: string
    role?: string
    email?: string
    phone?: string
    status?: number
  }): Promise<ApiResponse<number>> {
    return request.post('/system/users', data)
  },

  /** 更新 */
  update(id: number, data: {
    realName?: string
    role?: string
    email?: string
    phone?: string
    status?: number
  }): Promise<ApiResponse<void>> {
    return request.put(`/system/users/${id}`, data)
  },

  /** 删除（软删除） */
  remove(id: number): Promise<ApiResponse<void>> {
    return request.delete(`/system/users/${id}`)
  },

  /** 重置密码（默认 123456） */
  resetPassword(id: number, newPassword?: string): Promise<ApiResponse<string>> {
    return request.put(
      `/system/users/${id}/reset-password`,
      newPassword ? { newPassword } : {}
    )
  },
}
