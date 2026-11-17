import { request, type ApiResponse } from '@/utils/request'

export interface RoleRow {
  roleKey: string
  label: string
  description: string | null
  builtin: number
  createTime: string
  updateTime: string
}

export const roleApi = {
  /** 查询所有角色 */
  list(): Promise<ApiResponse<RoleRow[]>> {
    return request.get('/system/roles')
  },

  /** 新增角色 */
  create(data: { roleKey: string; label: string; description?: string }): Promise<ApiResponse<void>> {
    return request.post('/system/roles', data)
  },

  /** 更新角色 */
  update(roleKey: string, data: { label?: string; description?: string }): Promise<ApiResponse<void>> {
    return request.put(`/system/roles/${roleKey}`, data)
  },

  /** 删除角色（内置不可删、有用户在用不可删） */
  remove(roleKey: string): Promise<ApiResponse<void>> {
    return request.delete(`/system/roles/${roleKey}`)
  },
}
