-- ============================================================
-- 工资核算 - 生产汇报单报工记录表
-- 用于幂等：同一个汇报单只能报工一次
-- 数据库: HLEIMS2026082008001 (SQL Server 2016+)
-- ============================================================

USE [HLEIMS2026082008001];
GO

IF OBJECT_ID(N'[wage_report_done]', N'U') IS NULL
BEGIN
    CREATE TABLE [wage_report_done] (
        [id]          BIGINT        NOT NULL IDENTITY(1,1) PRIMARY KEY,
        [bill_no]     VARCHAR(64)   NOT NULL,                   -- 汇报单编号（唯一键）
        [paystat_count] INT          NOT NULL DEFAULT 0,          -- 生成的计件复核行数
        [remark]      NVARCHAR(500) NULL,                       -- 备注
        [operator]    NVARCHAR(64)  NULL,                       -- 操作人
        [create_time] DATETIME2     NOT NULL DEFAULT GETDATE()
    );

    -- 汇报单编号唯一索引（幂等核心约束）
    CREATE UNIQUE NONCLUSTERED INDEX [UK_wage_report_done_billno]
        ON [wage_report_done]([bill_no]);

    PRINT '[OK] wage_report_done 表创建完成';
END
ELSE
    PRINT '[SKIP] wage_report_done 表已存在';
GO
