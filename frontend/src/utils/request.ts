import axios, { AxiosInstance, AxiosRequestConfig, AxiosResponse, InternalAxiosRequestConfig } from 'axios'
import { ElMessage, ElMessageBox } from 'element-plus'
import NProgress from 'nprogress'

export interface ApiResponse<T = any> {
  code: number
  message: string
  data: T
  timestamp: string
  traceId: string
}

export interface PageResult<T = any> {
  list: T[]
  total: number
  pageNum: number
  pageSize: number
  totalPages: number
}

/** 防止并发请求同时触发 N 个过期弹窗 */
let isRedirecting = false
function handleAuthExpired() {
  if (isRedirecting) return
  isRedirecting = true
  localStorage.removeItem('token')
  localStorage.removeItem('userInfo')
  ElMessageBox.confirm('登录状态已过期，正在跳转登录页...', '系统提示', {
    showCancelButton: false,
    confirmButtonText: '重新登录',
    type: 'warning',
    closeOnClickModal: false,
    closeOnPressEscape: false,
  })
    .catch(() => {})
    .finally(() => {
      // 兜底：弹窗关闭后立即跳；如果弹窗因 showCancelButton=false 被自动关闭，确保也能跳
      window.location.href = '/login'
    })
}

const service: AxiosInstance = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api/v1',
  timeout: 30000,
  headers: {
    'Content-Type': 'application/json;charset=UTF-8',
  },
})

service.interceptors.request.use(
  (config: InternalAxiosRequestConfig) => {
    NProgress.start()
    // 登录/登出接口不携带旧 token（避免后端重启后旧 token 被校验返回 401）
    const url = config.url || ''
    const skipAuth = url.includes('/auth/login') || url.includes('/auth/logout')
    if (!skipAuth) {
      const token = localStorage.getItem('token')
      if (token) {
        config.headers.Authorization = `Bearer ${token}`
      }
    }
    return config
  },
  (error) => {
    NProgress.done()
    console.error('请求错误:', error)
    return Promise.reject(error)
  }
)

service.interceptors.response.use(
  (response: AxiosResponse<ApiResponse>) => {
    NProgress.done()
    const res = response.data
    if (res.code === 200) {
      return res as any
    } else if (res.code === 401) {
      handleAuthExpired()
      return Promise.reject(new Error(res.message || '登录已过期'))
    } else {
      ElMessage.error(res.message || '请求失败')
      return Promise.reject(new Error(res.message || '请求失败'))
    }
  },
  (error) => {
    NProgress.done()

    // HTTP 401 直接跳登录
    if (error?.response?.status === 401) {
      handleAuthExpired()
      return Promise.reject(error)
    }

    // 优先从后端统一响应体中提取 message
    const backendMsg: string | undefined = error?.response?.data?.message
    const bodyMsg =
      backendMsg ||
      (typeof error?.response?.data === 'string'
        ? (() => {
            try {
              const parsed = JSON.parse(error.response.data)
              return parsed?.message
            } catch {
              return undefined
            }
          })()
        : undefined)

    if (bodyMsg) {
      ElMessage.error(bodyMsg)
      return Promise.reject(new Error(bodyMsg))
    }
    if (error.response) {
      const { status } = error.response
      switch (status) {
        case 400:
          ElMessage.error('请求参数错误')
          break
        case 403:
          ElMessage.error('没有访问权限')
          break
        case 404:
          ElMessage.error('请求资源不存在')
          break
        case 500:
          ElMessage.error('服务器内部错误')
          break
        default:
          ElMessage.error(error.message || '网络错误')
      }
    } else {
      ElMessage.error('网络连接失败，请检查网络')
    }
    return Promise.reject(error)
  }
)

export const request = {
  get<T = any>(url: string, config?: AxiosRequestConfig): Promise<ApiResponse<T>> {
    return service.get(url, config)
  },
  post<T = any>(url: string, data?: any, config?: AxiosRequestConfig): Promise<ApiResponse<T>> {
    return service.post(url, data, config)
  },
  put<T = any>(url: string, data?: any, config?: AxiosRequestConfig): Promise<ApiResponse<T>> {
    return service.put(url, data, config)
  },
  delete<T = any>(url: string, config?: AxiosRequestConfig): Promise<ApiResponse<T>> {
    return service.delete(url, config)
  },
}

export default service
