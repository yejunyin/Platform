import { createRouter, createWebHistory, RouteRecordRaw } from 'vue-router'
import NProgress from 'nprogress'
import { useUserStore } from '@/stores/user'
import { resolveSubDomainByPath } from '@/config/permissions'

NProgress.configure({ showSpinner: false })

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/login/index.vue'),
    meta: { title: '登录', requiresAuth: false },
  },
  {
    path: '/',
    component: () => import('@/layout/index.vue'),
    redirect: '/dashboard',
    meta: { requiresAuth: true },
    children: [
      {
        path: 'dashboard',
        name: 'Dashboard',
        component: () => import('@/views/dashboard/index.vue'),
        meta: { title: '工作台', icon: 'House', domain: 'dashboard' },
      },
      {
        path: 'task',
        name: 'TaskLayout',
        redirect: '/task/pending',
        meta: { title: '任务中心', icon: 'Tickets', domain: 'task' },
        children: [
          {
            path: 'pending',
            name: 'TaskPending',
            component: () => import('@/views/task/Pending.vue'),
            meta: { title: '待办任务', icon: 'Clock', domain: 'task' },
          },
          {
            path: 'done',
            name: 'TaskDone',
            component: () => import('@/views/task/Done.vue'),
            meta: { title: '已办任务', icon: 'Finished', domain: 'task' },
          },
          {
            path: 'statistics',
            name: 'TaskStatistics',
            component: () => import('@/views/task/Statistics.vue'),
            meta: { title: '任务统计', icon: 'DataAnalysis', domain: 'task' },
          },
          {
            path: 'material-call',
            name: 'TaskMaterialCall',
            component: () => import('@/views/task/MaterialCall/index.vue'),
            meta: { title: '物料呼叫', icon: 'Box', domain: 'task' },
          },
          {
            path: 'wms-picking',
            name: 'TaskWmsPicking',
            component: () => import('@/views/task/WmsPicking/index.vue'),
            meta: { title: 'WMS叫料', icon: 'Van', domain: 'task' },
          },
          {
            path: 'wms-pick-task',
            name: 'TaskWmsPickTask',
            component: () => import('@/views/task/WmsPickTask/index.vue'),
            meta: { title: '定时领料任务', icon: 'Timer', hidden: true, domain: 'task' },
          },
          {
            path: 'wms-one-click-pick',
            name: 'TaskWmsOneClickPick',
            component: () => import('@/views/task/WmsOneClickPick/index.vue'),
            meta: { title: '一键领料', icon: 'Lightning', hidden: true, domain: 'task' },
          },
          {
            path: 'box-inbound-create',
            name: 'TaskBoxInboundCreate',
            component: () => import('@/views/task/BoxInbound/Create.vue'),
            meta: { title: '按箱入库', icon: 'Box', domain: 'task' },
          },
          {
            path: 'box-inbound-bind',
            name: 'TaskBoxInboundBind',
            component: () => import('@/views/task/BoxInbound/Bind.vue'),
            meta: { title: '绑箱推送', icon: 'Connection', hidden: true, domain: 'task' },
          },
        ],
      },
      {
        path: 'qms',
        name: 'QmsLayout',
        redirect: '/qms/iqc',
        meta: { title: '质量管理', icon: 'CircleCheck', domain: 'qms' },
        children: [
          {
            path: 'iqc',
            name: 'QmsIqc',
            component: () => import('@/views/qms/Iqc.vue'),
            meta: { title: '来料检验', icon: 'Box', domain: 'qms' },
          },
          {
            path: 'ipqc',
            name: 'QmsIpqc',
            component: () => import('@/views/qms/Ipqc.vue'),
            meta: { title: '过程检验', icon: 'Monitor', domain: 'qms' },
          },
          {
            path: 'fqc',
            name: 'QmsFqc',
            component: () => import('@/views/qms/Fqc.vue'),
            meta: { title: '成品检验', icon: 'Files', domain: 'qms' },
          },
          {
            path: 'nonconforming',
            name: 'QmsNonconforming',
            component: () => import('@/views/qms/Nonconforming.vue'),
            meta: { title: '不合格品处理', icon: 'WarningFilled', domain: 'qms' },
          },
          {
            path: 'report',
            name: 'QmsReport',
            component: () => import('@/views/qms/Report.vue'),
            meta: { title: '质量报表', icon: 'TrendCharts', domain: 'qms' },
          },
          {
            path: 'staff',
            name: 'QmsStaff',
            component: () => import('@/views/qms/Staff.vue'),
            meta: { title: '质检人员维护', icon: 'User', domain: 'qms' },
          },
        ],
      },
      {
        path: 'wage',
        name: 'WageLayout',
        redirect: '/wage/report',
        meta: { title: '工资核算', icon: 'Money', domain: 'wage' },
        children: [
          {
            path: 'report',
            name: 'WageReport',
            component: () => import('@/views/wage/Report.vue'),
            meta: { title: '生产汇报单查询', icon: 'Tickets', domain: 'wage' },
          },
          {
            path: 'check-report',
            name: 'WageCheckReport',
            component: () => import('@/views/wage/CheckReport.vue'),
            meta: { title: '检验报告', icon: 'DocumentChecked', domain: 'wage' },
          },
          {
            path: 'paystat',
            name: 'WagePayStat',
            component: () => import('@/views/wage/PayStat.vue'),
            meta: { title: '计件复核', icon: 'DocumentChecked', domain: 'wage' },
          },
          {
            path: 'wage-manage',
            name: 'WageManage',
            component: () => import('@/views/wage/WageManage.vue'),
            meta: { title: '工资管理', icon: 'Wallet', domain: 'wage' },
          },
          {
            path: 'staff',
            name: 'WageStaff',
            component: () => import('@/views/wage/Staff.vue'),
            meta: { title: '员工基础资料', icon: 'User', domain: 'wage' },
          },
          {
            path: 'groups',
            name: 'WageGroups',
            component: () => import('@/views/wage/Groups.vue'),
            meta: { title: '人员小组', icon: 'UserFilled', domain: 'wage' },
          },
          {
            path: 'price',
            name: 'WagePrice',
            component: () => import('@/views/wage/Price.vue'),
            meta: { title: '单价工序资料', icon: 'PriceTag', domain: 'wage' },
          },
          {
            path: 'process',
            name: 'WageProcess',
            component: () => import('@/views/wage/Process.vue'),
            meta: { title: '工序资料', icon: 'SetUp', domain: 'wage' },
          },
        ],
      },
      {
        path: 'system',
        name: 'SystemLayout',
        redirect: '/system/users',
        meta: { title: '系统管理', icon: 'Setting', domain: 'system' },
        children: [
          {
            path: 'users',
            name: 'SystemUsers',
            component: () => import('@/views/system/Users.vue'),
            meta: { title: '用户管理', icon: 'UserFilled', domain: 'system' },
          },
          {
            path: 'permissions',
            name: 'SystemPermissions',
            component: () => import('@/views/system/Permissions.vue'),
            meta: { title: '权限配置', icon: 'Lock', domain: 'system' },
          },
        ],
      },
    ],
  },
  {
    path: '/404',
    name: '404',
    component: () => import('@/views/error/404.vue'),
    meta: { title: '页面不存在' },
  },
  {
    path: '/403',
    name: '403',
    component: () => import('@/views/error/403.vue'),
    meta: { title: '无访问权限', requiresAuth: false },
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/404',
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

/** 无需认证的白名单路径 */
const WHITE_LIST = ['/login', '/404', '/403']

router.beforeEach((to, _from, next) => {
  NProgress.start()
  document.title = `${to.meta.title || ''} - 企业大脑`

  // Pinia store 在 router 里需要惰性获取
  const userStore = useUserStore()

  // 1. 白名单路径直接放行
  if (WHITE_LIST.includes(to.path)) {
    // 已登录用户访问 /login 时，直接跳首页
    if (to.path === '/login' && userStore.isLoggedIn) {
      next({ path: '/dashboard' })
      return
    }
    next()
    return
  }

  // 2. 未登录 → 跳转 /login
  if (!userStore.isLoggedIn) {
    next({ path: '/login', query: { redirect: to.fullPath } })
    return
  }

  // 3. 已登录但无权限访问该子目录 → 跳转 /403
  const subDomain = resolveSubDomainByPath(to.path)
  if (subDomain && !userStore.hasSubDomainAccess(subDomain)) {
    next({ path: '/403' })
    return
  }

  next()
})

router.afterEach(() => {
  NProgress.done()
})

export default router
