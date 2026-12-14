-- ============================================================
-- MES 生产订单逐箱绑箱入库 · SQL Server 建表脚本
-- 目标库: HLEIMS2026082008001
-- 包含: 入库单头 / 装箱明细
-- ============================================================

USE HLEIMS2026082008001
GO

PRINT '================ MES 按箱入库单头 ================';
IF OBJECT_ID('dbo.mes_box_inbound', 'U') IS NOT NULL
    DROP TABLE dbo.mes_box_inbound;
GO

CREATE TABLE dbo.mes_box_inbound (
    id                  BIGINT          NOT NULL,
    bill_no             VARCHAR(100)    NOT NULL,          -- MES 入库单号（生成）
    production_no       VARCHAR(64)     NOT NULL,          -- 生产订单号
    product_code        VARCHAR(64)     NULL,              -- 产品编码（从金蝶冗余）
    product_name        NVARCHAR(500)   NULL,              -- 产品名称（从金蝶冗余）
    order_total_qty     DECIMAL(18,4)   NOT NULL DEFAULT 0, -- 生产订单总数量
    box_qty_per         DECIMAL(18,4)   NOT NULL DEFAULT 0, -- 每箱数量
    box_count           INT             NOT NULL DEFAULT 0, -- 总箱数
    bound_count         INT             NOT NULL DEFAULT 0, -- 已绑箱数
    status              VARCHAR(20)     NOT NULL DEFAULT 'draft', -- draft/binding/bound/pushed/failed
    message             NVARCHAR(500)   NULL,              -- 推送成功/失败消息
    request_id          VARCHAR(100)    NULL,              -- 发给 WMS 的 RequestId
    wms_task_no         VARCHAR(64)     NULL,              -- WMS 返回任务号
    source_location     VARCHAR(64)     NULL,              -- 来源库位编码
    create_time         DATETIME2       NOT NULL DEFAULT SYSDATETIME(),
    update_time         DATETIME2       NOT NULL DEFAULT SYSDATETIME(),
    deleted             INT             NOT NULL DEFAULT 0,
    CONSTRAINT PK_mes_box_inbound PRIMARY KEY CLUSTERED (id ASC),
    INDEX IX_mbi_production_no NONCLUSTERED (production_no),
    INDEX IX_mbi_status NONCLUSTERED (status)
);
GO

PRINT '================ MES 装箱明细 ================';
IF OBJECT_ID('dbo.mes_box_inbound_detail', 'U') IS NOT NULL
    DROP TABLE dbo.mes_box_inbound_detail;
GO

CREATE TABLE dbo.mes_box_inbound_detail (
    id                  BIGINT          NOT NULL,
    inbound_id          BIGINT          NOT NULL,
    box_no              INT             NOT NULL,          -- 箱序号（1,2,3...）
    box_code            VARCHAR(64)     NULL,              -- 料箱编码（扫描后绑定）
    barcode             VARCHAR(64)     NULL,              -- 条码（扫描后绑定）
    material_code       VARCHAR(64)     NULL,              -- 物料编码（从条码解析）
    material_name       NVARCHAR(500)   NULL,              -- 物料名称（从条码解析）
    good_qty            DECIMAL(18,4)   NULL,              -- 合格数量
    unit_code           VARCHAR(20)     NULL,              -- 单位编码
    batch_code          VARCHAR(64)     NULL,              -- 批次号
    plan_tracking_no    VARCHAR(64)     NULL,              -- 计划跟踪号
    production_date     DATE            NULL,              -- 生产日期
    bound_time          DATETIME2       NULL,              -- 绑箱时间
    pushed              INT             NOT NULL DEFAULT 0, -- 是否已推送 WMS
    create_time         DATETIME2       NOT NULL DEFAULT SYSDATETIME(),
    update_time         DATETIME2       NOT NULL DEFAULT SYSDATETIME(),
    deleted             INT             NOT NULL DEFAULT 0,
    CONSTRAINT PK_mes_box_inbound_detail PRIMARY KEY CLUSTERED (id ASC),
    INDEX IX_mbid_inbound_id NONCLUSTERED (inbound_id),
    INDEX IX_mbid_barcode NONCLUSTERED (barcode)
);
GO

PRINT '========== 验证 ==========';
SELECT 'mes_box_inbound' AS tbl, COUNT(*) AS cnt FROM dbo.mes_box_inbound
UNION ALL
SELECT 'mes_box_inbound_detail' AS tbl, COUNT(*) AS cnt FROM dbo.mes_box_inbound_detail;
GO
