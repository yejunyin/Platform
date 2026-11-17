import { request, type ApiResponse } from '@/utils/request'
import type { RoleKey, DomainKey, PermissionMatrix } from '@/config/permissions'

export const permissionApi = {
  /** 查询完整权限矩阵 */
  matrix(): Promise<ApiResponse<PermissionMatrix>> {
    return request.get('/system/permissions')
  },

  /** 保存完整权限矩阵（覆盖） */
  saveMatrix(matrix: PermissionMatrix): Promise<ApiResponse<void>> {
    return request.put('/system/permissions', matrix)
  },

  /** 查询指定角色的权限 */
  byRole(roleKey: RoleKey): Promise<ApiResponse<string[]>> {
    return request.get(`/system/permissions/${roleKey}`)
  },

  /** 添加角色权限 */
  add(roleKey: RoleKey, domainKey: DomainKey): Promise<ApiResponse<void>> {
    return request.post(`/system/permissions/${roleKey}/${domainKey}`)
  },

  /** 移除角色权限 */
  remove(roleKey: RoleKey, domainKey: DomainKey): Promise<ApiResponse<void>> {
    return request.delete(`/system/permissions/${roleKey}/${domainKey}`)
  },
}
