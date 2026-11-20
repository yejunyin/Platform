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

/**
 * 登录过期保护：
 * - 第一个 401 → 清 localStorage、弹 MessageBox、router.replace('/login') 软跳转（不再 window.location 硬刷）
 * - 后续并发 401 → 静默挂起（返回永不 settle 的 Promise），不再触发 NProgress、ElMessage、组件 catch 里的报错
 *
 * 为什么：后端重启后 token 失效，用户点菜单 → 页面组件 onMounted 并发 N 个 API → 全 401
 * 修复前：每个 401 各自弹 MessageBox + 各自触发 ElMessage + 各自 window.location 硬跳 → 体感"刷新好几次"
 * 修复后：只弹一个 MessageBox + 一个软跳转，其余请求静默挂起
 */
let isRedirecting = false
/** 永不 settle 的 Promise：让并发 401 的 API 调用静默挂起，不再触发页面组件的 catch/finally */
const PENDING_REDIRECT: Promise<never> = new Promise(() => {})

async function handleAuthExpired() {
  if (isRedirecting) return
  isRedirecting = true
  // 1. 同步清 localStorage
  localStorage.removeItem('token')
  localStorage.removeItem('userInfo')
  // 2. 同步清 Pinia store —— 路由守卫检查的是 userStore.isLoggedIn（store ref），
  //    只清 localStorage 不够！必须同时清 store 才能让 beforeEach 放行 /login
  const { useUserStore } = await import('@/stores/user')
  const userStore = useUserStore()
  userStore.token = ''
  userStore.userInfo = {
    id: 0, username: '', realName: '未登录', avatar: null,
    email: null, phone: null, deptId: null, role: 'guest',
  }
  userStore.accessibleSubDomains = []
  // 3. 弹 MessageBox
  ElMessageBox.confirm('登录状态已过期，正在跳转登录页...', '系统提示', {
    showCancelButton: false,
    confirmButtonText: '重新登录',
    type: 'warning',
    closeOnClickModal: false,
    closeOnPressEscape: false,
  })
    .catch(() => {})
    .finally(async () => {
      // 动态 import 打断循环依赖链：request → router → stores → api/auth → request
      const { default: router } = await import('@/router')
      router.replace({ path: '/login' }).catch(() => {
        // 极端兜底：router 异常时才硬跳
        window.location.href = '/login'
      })
      // 路由跳转完成后重置标志，方便后续登录成功后正常使用
      setTimeout(() => { isRedirecting = false }, 5000)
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
    // 已在跳转中，跳过 NProgress（避免多个并发请求让进度条闪 N 次）
    if (!isRedirecting) NProgress.start()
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
      // 第一个 401 触发跳转后，所有后续请求（包括这个）都静默挂起
      // 页面组件的 await 永不返回 → loading 保持 → 路由跳转时组件卸载
      if (isRedirecting) return PENDING_REDIRECT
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
      if (isRedirecting) return PENDING_REDIRECT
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
