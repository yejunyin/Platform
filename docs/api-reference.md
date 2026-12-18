# Platform 后端接口文档

> 基础地址：`http://<host>:8081`
> 认证方式：Bearer Token（JWT），登录接口除外
> 统一响应格式：`{ code: 200, msg: "success", data: {...} }`

---

## 一、认证模块（Auth）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/v1/auth/login` | 账号密码登录（支持工号或真实姓名） |
| GET | `/api/v1/auth/me` | 当前登录用户信息（含角色和权限） |
| POST | `/api/v1/auth/logout` | 登出（使当前 token 失效） |

---

## 二、系统管理

### 2.1 用户管理（User）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/system/users/page` | 分页查询用户（支持关键字、状态、角色筛选） |
| GET | `/api/v1/system/users/{id}` | 查询单个用户详情 |
| POST | `/api/v1/system/users` | 新增用户 |
| PUT | `/api/v1/system/users/{id}` | 更新用户（不含密码） |
| DELETE | `/api/v1/system/users/{id}` | 删除用户（软删除） |
| PUT | `/api/v1/system/users/{id}/reset-password` | 重置密码 |

### 2.2 角色管理（Role）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/system/roles` | 查询所有角色 |
| POST | `/api/v1/system/roles` | 新增角色（roleKey 3-32 位英文小写字母开头） |
| PUT | `/api/v1/system/roles/{roleKey}` | 更新角色（label/description） |
| DELETE | `/api/v1/system/roles/{roleKey}` | 删除角色（内置角色/有用户使用时不可删） |

### 2.3 权限配置（Permission）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/system/permissions` | 查询完整权限矩阵 |
| PUT | `/api/v1/system/permissions` | 保存完整权限矩阵（覆盖保存） |
| POST | `/api/v1/system/permissions/{roleKey}/{domainKey}` | 添加角色权限 |
| DELETE | `/api/v1/system/permissions/{roleKey}/{domainKey}` | 移除角色权限 |
| GET | `/api/v1/system/permissions/{roleKey}` | 查询指定角色的权限 |

---

## 三、任务中心（Task）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/v1/task` | 创建任务（系统自建或外部同步） |
| GET | `/api/v1/task/page` | 分页查询任务列表 |
| GET | `/api/v1/task/{taskId}` | 获取任务详情 |
| POST | `/api/v1/task/handle` | 处理任务（领取/同意/驳回/转办/催办/评论） |
| POST | `/api/v1/task/read/batch` | 批量标记已读 |
| POST | `/api/v1/task/read/all` | 标记全部已读 |
| GET | `/api/v1/task/statistics` | 获取任务统计 |

---

## 四、物料呼叫（MaterialCall）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/material-call/tasks` | 获取生产任务列表 |
| GET | `/api/v1/material-call/materials` | 获取备料明细 |
| GET | `/api/v1/material-call/materials/sync` | 从金蝶 ERP 同步 BOM 物料 |
| POST | `/api/v1/material-call/materials/{id}/start-prepare` | 开始备料 |
| POST | `/api/v1/material-call/materials/{id}/prepare` | 确认备齐 |
| GET | `/api/v1/material-call/calls` | 获取叫料记录 |
| POST | `/api/v1/material-call/calls` | 发起叫料 |
| POST | `/api/v1/material-call/calls/{id}/respond` | 响应叫料 |
| POST | `/api/v1/material-call/calls/{id}/deliver` | 确认送达 |
| GET | `/api/v1/material-call/alerts` | 获取预警列表 |

---

## 五、补退料模块（DBMaterialCall）

> 对接金蝶 ERP + WMS，供钉钉小程序调用

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/DBMaterialCall/getOrder` | 获取生产订单信息（金蝶 PRD_MO） |
| GET | `/DBMaterialCall/getOrderMaterials` | 获取订单用料清单（PRD_PPBOM + 即时库存） |
| GET | `/DBMaterialCall/getReasons` | 获取原因字典（reasonType=1 退料类型 / =2 退料原因） |
| GET | `/DBMaterialCall/getQcStaffList` | 获取质检员列表 |
| POST | `/DBMaterialCall/submit` | 提交补退料申请 |
| GET | `/DBMaterialCall/getMyApplications` | 获取我的申请列表 |
| GET | `/DBMaterialCall/getApplicationDetail` | 获取申请单详情 |
| GET | `/DBMaterialCall/getAuditList` | 获取质检待审列表 |
| POST | `/DBMaterialCall/audit` | 质检审核（通过/驳回） |
| POST | `/DBMaterialCall/retryErpOrder` | 重试生成 ERP 退料单 |
| POST | `/DBMaterialCall/retryWmsOrder` | 重试生成 WMS 出库申请 |
| POST | `/DBMaterialCall/reprintPrint` | 重新打印退料单标签（BarTender） |
| POST | `/DBMaterialCall/pushFeedToWms` | 手动推送 PRD_FeedMtrl 到 WMS |

---

## 六、WMS 叫料（WmsPicking）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/wms-picking/ppbom/query` | 按生产订单号查询金蝶生产用料清单 |
| POST | `/api/v1/wms-picking/push` | 推送 WMS 领料申请并落库 |
| POST | `/api/v1/wms-picking/save` | 保存领料单（pending 状态） |
| POST | `/api/v1/wms-picking/{id}/send` | 发送 WMS 领料申请 |
| GET | `/api/v1/wms-picking/page` | 分页查领料单历史 |
| GET | `/api/v1/wms-picking/{id}/entries` | 查明细行 |
| DELETE | `/api/v1/wms-picking/{productionNo}/material/{materialCode}` | 清除某物料本地累计数据 |
| GET | `/api/v1/wms-picking/{productionNo}/material/{materialCode}/summary` | 查询单物料本地累计汇总 |

---

## 七、定时领料任务（WmsPickTask）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/wms-pick-task/ppbom/query` | 按生产订单号查询金蝶用料清单 |
| POST | `/api/v1/wms-pick-task` | 创建定时领料任务 |
| POST | `/api/v1/wms-pick-task/{id}/start` | 启动任务 |
| POST | `/api/v1/wms-pick-task/{id}/pause` | 暂停任务 |
| POST | `/api/v1/wms-pick-task/{id}/resume` | 恢复任务 |
| POST | `/api/v1/wms-pick-task/{id}/cancel` | 取消任务（不可恢复） |
| POST | `/api/v1/wms-pick-task/{id}/force-complete` | 终止运行中任务 |
| GET | `/api/v1/wms-pick-task/page` | 分页查任务列表 |
| GET | `/api/v1/wms-pick-task/{id}` | 任务详情（含明细） |
| GET | `/api/v1/wms-pick-task/{id}/entries` | 任务明细行 |
| GET | `/api/v1/wms-pick-task/{id}/logs` | 任务执行日志分页 |

---

## 八、一键领料（WmsOneClickPick）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/wms-one-click-pick/ppbom/query` | 按生产订单号查询金蝶用料清单 |
| POST | `/api/v1/wms-one-click-pick` | 创建一键领料任务 |
| POST | `/api/v1/wms-one-click-pick/{id}/start` | 启动任务 |
| POST | `/api/v1/wms-one-click-pick/{id}/pause` | 暂停任务 |
| POST | `/api/v1/wms-one-click-pick/{id}/resume` | 恢复任务 |
| POST | `/api/v1/wms-one-click-pick/{id}/cancel` | 取消任务（不可恢复） |
| POST | `/api/v1/wms-one-click-pick/{id}/force-complete` | 终止运行中任务 |
| GET | `/api/v1/wms-one-click-pick/page` | 分页查任务列表 |
| GET | `/api/v1/wms-one-click-pick/{id}` | 任务详情（含明细） |
| GET | `/api/v1/wms-one-click-pick/{id}/entries` | 任务明细行 |
| GET | `/api/v1/wms-one-click-pick/{id}/logs` | 任务执行日志分页 |

---

## 九、按箱入库（BoxInbound）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/box-inbound/order/query` | 按生产订单号查询金蝶 PRD_MO |
| POST | `/api/v1/box-inbound/create` | 创建按箱入库单（自动拆分） |
| POST | `/api/v1/box-inbound/{inboundId}/bind-box` | 绑定料箱编码 |
| POST | `/api/v1/box-inbound/{inboundId}/bind-barcode` | 更新条码 |
| POST | `/api/v1/box-inbound/{inboundId}/unbind/{boxNo}` | 解绑料箱 |
| POST | `/api/v1/box-inbound/{inboundId}/batch-update` | 批量更新装箱明细 |
| POST | `/api/v1/box-inbound/{inboundId}/push/box/{boxNo}` | 推送单个箱到 WMS |
| POST | `/api/v1/box-inbound/{inboundId}/push/bound` | 批量推送已绑定箱到 WMS |
| GET | `/api/v1/box-inbound/page` | 分页查询入库单列表 |
| GET | `/api/v1/box-inbound/{id}` | 查入库单详情（带明细） |
| GET | `/api/v1/box-inbound/{inboundId}/details` | 查装箱明细列表 |
| POST | `/api/v1/box-inbound/{id}/print-summary` | 打印汇总标签 |
| POST | `/api/v1/box-inbound/{id}/print-detail` | 打印明细标签 |

---

## 十、工资核算（Wage）

### 10.1 生产任务单（WageOrder）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/wage/orders/page` | 任务单分页（单据头级别） |
| GET | `/api/v1/wage/orders/materials` | 用料清单明细（带加工组+业务状态） |
| GET | `/api/v1/wage/orders/task-nos` | 获取任务单号选项 |
| GET | `/api/v1/wage/orders/workshops` | 获取车间选项 |
| POST | `/api/v1/wage/orders/sync` | 从 MES 同步近一年生产订单 |
| POST | `/api/v1/wage/orders/sync-from-materials` | 从 wage_material 反推工单头 |
| POST | `/api/v1/wage/orders/materials/{materialId}/start` | 开工提交（按明细 ID） |
| POST | `/api/v1/wage/orders/materials/{materialId}/done` | 确认完工（按明细 ID） |
| PUT | `/api/v1/wage/orders/materials/{materialId}/group` | 修改加工组别 |
| DELETE | `/api/v1/wage/orders/materials/{materialId}` | 删除明细 |
| POST | `/api/v1/wage/orders/{id}/start` | 单据头级开工（批量） |
| POST | `/api/v1/wage/orders/{id}/done` | 单据头级完工（批量） |
| PUT | `/api/v1/wage/orders/{id}/group` | 单据头级改组别（批量） |
| DELETE | `/api/v1/wage/orders/{id}` | 删除整个单据（连带子表） |
| GET | `/api/v1/wage/orders/ppbom/query` | 查询金蝶生产用料清单 |
| POST | `/api/v1/wage/orders/ppbom/save` | 保存金蝶用料清单到本地 |

### 10.2 生产汇报单（WageReport）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/wage/report/query` | 按汇报单编号查询金蝶生产汇报单明细 |
| POST | `/api/v1/wage/report/do` | 一键报工（置完工+生成计件复核记录） |
| GET | `/api/v1/wage/report/history` | 历史报工记录分页查询 |

### 10.3 检验报告（WageCheckReport）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/v1/wage/check-report` | 录入检验报告 |
| GET | `/api/v1/wage/check-report/page` | 分页查询检验报告 |
| GET | `/api/v1/wage/check-report/materials` | 按任务单号查物料（自动带出/下拉选择） |

### 10.4 计件复核（WagePayStat）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/wage/paystat` | 查询计件复核列表 |
| GET | `/api/v1/wage/paystat/months` | 获取所有月份选项 |
| POST | `/api/v1/wage/paystat/recalc` | 重新计算（策略化清除） |
| PUT | `/api/v1/wage/paystat/{id}` | 单条复核 |
| PUT | `/api/v1/wage/paystat/batch-month` | 批量录入工资月份 |
| POST | `/api/v1/wage/paystat/sync-instock` | 手动触发入库数量同步 |
| GET | `/api/v1/wage/paystat/auto-review-preview` | 预览一键复核匹配数量 |
| POST | `/api/v1/wage/paystat/auto-review` | 一键复核（自动复核满足条件的行） |

### 10.5 工资管理（WageRecord）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/wage/records/summary` | 工资汇总（按月份+工号） |
| POST | `/api/v1/wage/records/audit` | 单条审核/驳回 |
| POST | `/api/v1/wage/records/audit-batch` | 批量审核通过 |

### 10.6 员工基础资料（WageStaff）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/wage/staff` | 查询员工列表 |
| POST | `/api/v1/wage/staff` | 新增员工 |
| PUT | `/api/v1/wage/staff/{userId}` | 更新员工 |
| DELETE | `/api/v1/wage/staff/{userId}` | 删除员工 |

### 10.7 人员小组（WageGroup）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/wage/groups` | 查询小组列表 |
| POST | `/api/v1/wage/groups` | 保存小组 |
| PUT | `/api/v1/wage/groups/{id}` | 更新小组 |
| DELETE | `/api/v1/wage/groups/{id}` | 删除小组 |

### 10.8 单价工序资料（WagePrice）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/wage/price` | 查询单价列表 |
| GET | `/api/v1/wage/price/candidates` | 查询某物料所有有效单价（按工序分组） |
| POST | `/api/v1/wage/price` | 保存单价 |
| PUT | `/api/v1/wage/price/{id}` | 更新单价 |
| DELETE | `/api/v1/wage/price/{id}` | 删除单价 |

### 10.9 工序资料（WageProcess）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/wage/process` | 查询工序列表 |
| POST | `/api/v1/wage/process` | 保存工序 |
| PUT | `/api/v1/wage/process/{id}` | 更新工序 |
| DELETE | `/api/v1/wage/process/{id}` | 删除工序 |

---

## 十一、质检人员（QcStaff）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/qc/staff` | 质检人员列表 |
| POST | `/api/v1/qc/staff` | 新增质检人员 |
| DELETE | `/api/v1/qc/staff/{id}` | 删除质检人员（软删除） |
| PUT | `/api/v1/qc/staff/{id}/dingding-id` | 维护钉钉 ID |

---

## 十二、采购下单（PO）

### 12.1 批次管理（PoBatch）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/v1/batches` | 建批次（快照 + claim） |
| GET | `/api/v1/batches` | 批次列表 |
| POST | `/api/v1/batches/{batchNo}/compare` | 比价 + 自动定商 |
| GET | `/api/v1/batches/{batchNo}/compare` | 重获取比价结果 |
| POST | `/api/v1/batches/{batchNo}/decisions` | 决策（人工补商/override） |
| POST | `/api/v1/batches/{batchNo}/plan` | 生成下单预案（dryRun 参数） |
| POST | `/api/v1/batches/{batchNo}/submit` | 下单（唯一 ERP 写操作） |
| GET | `/api/v1/batches/{batchNo}/report` | 出具 Markdown 报表 |
| GET | `/api/v1/trace` | 追溯（erpBillNo/reqBillNo/batchNo） |
| GET | `/api/v1/push/tasks` | 推送任务列表 |
| POST | `/api/v1/push/tasks/regenerate` | 补建漏掉的推送任务 |
| POST | `/api/v1/push/tasks/{pushId}/retry` | 补推单个任务 |
| GET | `/api/v1/health` | 健康检查 |

### 12.2 采购申请单（PoRequisition）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/requisitions` | 查询当前登录人名下待处理的采购申请单 |

---

## 十三、设备维修工单推送（DBWorkOrder）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/DBWorkOrder/push` | 推送工单事件至 RocketMQ |

---

## 接口统计

| 模块 | 接口数量 |
|------|----------|
| 认证 | 3 |
| 系统管理（用户/角色/权限） | 15 |
| 任务中心 | 7 |
| 物料呼叫 | 10 |
| 补退料 | 13 |
| WMS 叫料 | 8 |
| 定时领料任务 | 11 |
| 一键领料 | 11 |
| 按箱入库 | 13 |
| 工资核算（9 个子模块） | 46 |
| 质检人员 | 4 |
| 采购下单 | 14 |
| 设备维修工单 | 1 |
| **总计** | **~156** |

---

**最后更新**: 2026-12-18