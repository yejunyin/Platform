# Platform（企业大脑）

> 面向制造业的 MES（制造执行系统）平台，覆盖生产任务管理、物料仓储、质量控制、工资核算四大核心业务域。

---

## 一、系统概述

Platform 采用前后端分离架构，为制造车间提供从生产计划到物料配送、质量检验、工资核算的全链路数字化管理。

| 层级 | 技术栈 | 说明 |
|------|--------|------|
| 前端 | Vue 3 + TypeScript + Element Plus | Web 管理端，暗色主题 |
| 后端 | Spring Boot + Java 17（eb-service-task） | RESTful API，端口 8081 |
| 数据库 | SQL Server | 业务数据持久化 |
| 外部集成 | 金蝶云星空 WebAPI | 生产订单、BOM、领退料单 |
| 移动端 | MESApplication（PDA） | 车间现场扫码操作 |

---

## 二、功能模块

### 2.1 工作台（Dashboard）

系统首页，展示关键业务指标和快捷入口。

### 2.2 任务中心（Task）

| 子模块 | 路由 | 功能说明 |
|--------|------|----------|
| 待办任务 | `/task/pending` | 查看待处理的业务任务 |
| 已办任务 | `/task/done` | 查看已完成的任务记录 |
| 任务统计 | `/task/statistics` | 任务完成数据统计分析 |
| 物料呼叫 | `/task/material-call` | 发起生产物料呼叫申请 |
| WMS叫料 | `/task/wms-picking` | 向 WMS 系统推送叫料指令 |
| 定时领料任务 | `/task/wms-pick-task` | 创建定时自动领料任务 |
| 一键领料 | `/task/wms-one-click-pick` | 一键触发多物料批量领料 |
| 按箱入库 | `/task/box-inbound-create` | 创建料箱入库单 |
| 绑箱推送 | `/task/box-inbound-bind` | 料箱绑定并推送至 WMS |

### 2.3 质量管理（QMS）

| 子模块 | 路由 | 功能说明 |
|--------|------|----------|
| 来料检验 | `/qms/iqc` | IQC 来料质量检验 |
| 过程检验 | `/qms/ipqc` | IPQC 制程巡检 |
| 成品检验 | `/qms/fqc` | FQC 成品出厂检验 |
| 不合格品处理 | `/qms/nonconforming` | 不合格品评审与处置 |
| 质量报表 | `/qms/report` | 质量数据统计报表 |
| 质检人员维护 | `/qms/staff` | 质检员角色用户管理 |

### 2.4 工资核算（Wage）

| 子模块 | 路由 | 功能说明 |
|--------|------|----------|
| 生产汇报单查询 | `/wage/report` | 查询金蝶 PRD_MORPT 汇报单 |
| 检验报告 | `/wage/check-report` | 录入检验数据（联动物料编码） |
| 计件复核 | `/wage/paystat` | 计件工资明细复核与审核 |
| 工资管理 | `/wage/wage-manage` | 工资记录审核与驳回 |
| 员工基础资料 | `/wage/staff` | 工资模块员工信息维护 |
| 人员小组 | `/wage/groups` | 生产小组与系数管理 |
| 单价工序资料 | `/wage/price` | 物料×工序单价配置 |
| 工序资料 | `/wage/process` | 基础工序数据维护 |

### 2.5 系统管理（System）

| 子模块 | 路由 | 功能说明 |
|--------|------|----------|
| 用户管理 | `/system/users` | 系统用户 CRUD |
| 权限配置 | `/system/permissions` | 角色权限矩阵配置 |

---

## 三、核心业务流程

### 3.1 物料领料流程

```
生产订单 → 物料需求计算 → 创建领料任务 → 推送 WMS → 料架上料 → 车间领料
```

**三种领料模式：**

1. **WMS 叫料**：手动选择物料，一次性推送叫料指令
2. **定时领料任务**：设置时间计划，系统按 FIFO 规则自动分批推送
3. **一键领料**：料架驱动 + 保底间隔触发，料架清空后自动补推

**FIFO 批次分配规则：**
- 按金蝶 STK_Inventory 的 FUpdateTime 升序排序
- 有计划跟踪号（FMTONO）的物料优先匹配对应批次
- 计划跟踪号批次不足时使用通用批次补充

### 3.2 补退料流程

```
发起人提交申请 → 质检审核（填写退料原因）→ 生成金蝶退料单 → 推送 ERP
```

**关键规则：**
- 退料类型由发起人在提交时选择
- 退料原因由质检审核人在审核通过时填写
- 退料仓库/库存组织按生产领料单实际发料来源还原
- 金蝶退料单单头包含 Forg（归属组织）、FGroup（组别）、FInspector（质检员）

### 3.3 工资核算流程

```
金蝶生产订单同步 → 开工确认 → 生产汇报 → 计件明细重算 → 复核 → 审核生成工资表
```

**核心规则：**
- 仅保留丝印/移印相关工单和物料
- 单价匹配：物料编码 + 工序名称精确匹配，无结果时按物料编码兜底
- 开工/完工操作自动触发计件明细全量重算
- 一键报工基于汇报单物料编码和数量匹配，具备幂等防重复机制

### 3.4 料箱入库流程

```
创建入库单 → 扫码绑箱 → 推送 WMS → 入库确认
```

**批号管理：**
- 调用金蝶 BD_MATERIAL 的 FIsBatchManage 判断是否启用批号管理
- 启用则自动生成当天日期格式（如 20261214）的 batch_code

---

## 四、权限体系

系统采用 **大目录 + 子目录** 的层级权限控制：

| 角色 | 权限范围 |
|------|----------|
| admin（系统管理员） | 所有模块所有操作 |
| manager（部门主管） | 管理所在部门，查看所有业务模块 |
| operator（操作员） | 日常业务操作，受限访问 |
| viewer（只读用户） | 仅可查看工作台和部分看板 |

**权限数据源：** localStorage 中的 `permission_matrix`，支持新旧格式自动兼容。

---

## 五、项目结构

```
Platform/
├── frontend/                    # 前端工程（Vue 3 + Vite）
│   ├── src/
│   │   ├── api/                # API 接口封装
│   │   ├── views/              # 页面组件
│   │   ├── router/             # 路由配置
│   │   ├── stores/             # Pinia 状态管理
│   │   ├── layout/             # 布局组件
│   │   ├── config/             # 配置（权限矩阵等）
│   │   └── styles/             # 全局样式
│   └── public/Download/        # PDA 下载文件目录
├── backend/
│   └── eb-service-task/        # 后端服务（Spring Boot）
│       └── src/main/java/com/enterprise/brain/task/
│           ├── controller/     # REST 控制器
│           ├── service/        # 业务逻辑
│           ├── mapper/         # MyBatis-Plus Mapper
│           ├── entity/         # 数据库实体
│           ├── dto/            # 数据传输对象
│           └── config/         # 配置类
├── docs/                       # 项目文档
│   └── one-click-pick-flow.md  # 一键领料调度流程文档
└── README.md                   # 本文件
```

---

## 六、开发与部署

### 6.1 环境要求

| 工具 | 版本 |
|------|------|
| JDK | 17（D:\Java\jdk-17.0.20.1） |
| Node.js | 18+ |
| Maven | 3.8+ |
| 数据库 | SQL Server |

### 6.2 后端编译打包

```bash
cd backend/eb-service-task
mvn clean package -DskipTests
```

> 注意：必须使用 JDK 17，JDK 24 与 Lombok 不兼容。

### 6.3 前端编译

```bash
cd frontend
npm install
npm run build
```

### 6.4 关键配置

- 后端端口：8081
- 金蝶 WebAPI：通过 application.yml 配置
- WMS 接口：通过 application.yml 配置料架库存接口地址

---

## 七、已知约束与规范

1. **看板分页**：备料/备料中/缺料子页面每页最多 20 行
2. **优先级显示**：显示原始整数值（1-999999），不做字符串映射
3. **排序规则**：任务列表和看板按计划开始时间升序排列
4. **时间函数**：SQL Server 使用 GETDATE()，禁止 MySQL 的 NOW()
5. **日期字段**：MyBatis-Plus 写入日期必须用 updateById/insert，禁止 LambdaUpdateWrapper.set()
6. **登录过期**：code=401 或 HTTP 401 统一调用 handleAuthExpired() 跳转登录页
7. **编译验证**：后端每次改动后必须执行编译验证

---

## 八、相关系统

| 系统 | 说明 | 位置 |
|------|------|------|
| MESApplication | PDA 移动端（物料呼叫 + 检验录入） | `e:\叶的共享文件\MESApplication` |
| Andon System | 钉钉小程序（设备呼叫 + 工单管理） | `e:\andon-system\andon-system` |
| 金蝶云星空 | ERP 系统（生产订单、BOM、库存） | 外部 WebAPI 集成 |
| WMS | 仓储管理系统（料架、叫料、入库） | 外部接口集成 |

---

## 九、文档索引

| 文档 | 路径 | 说明 |
|------|------|------|
| **接口文档** | [docs/api-reference.md](docs/api-reference.md) | 全部后端 REST API 接口清单（~156 个） |
| 一键领料流程 | [docs/one-click-pick-flow.md](docs/one-click-pick-flow.md) | 调度算法与推演模拟 |
| 补退料更新说明 | [backend/eb-service-task/bin/补退料后端更新说明-退料原因与跟踪号.md](backend/eb-service-task/bin/补退料后端更新说明-退料原因与跟踪号.md) | 退料原因 + 计划跟踪号处理 |
| 工资辅助计算工作台 | [frontend/工资辅助计算工作台-开发文档.md](frontend/工资辅助计算工作台-开发文档.md) | WorkBuddy 资料库版开发文档 |

---

**最后更新**: 2026-12-18