-- ================================================
-- 工资核算 - 检验报告模块
-- 建表 + wage_pay_stat 加 defect_qty 字段
-- ================================================

-- 1. 检验报告主表
IF NOT EXISTS (SELECT * FROM sys.objects WHERE object_id = OBJECT_ID(N'[dbo].[wage_check_report]') AND type in (N'U'))
BEGIN
    CREATE TABLE [dbo].[wage_check_report] (
        [id]            BIGINT          IDENTITY(1,1)   NOT NULL PRIMARY KEY,
        [task_no]       NVARCHAR(64)    NOT NULL,                    -- 生产任务单号
        [material_code] NVARCHAR(64)    NULL,                        -- 物料编码（可选，空表示整单）
        [check_qty]     DECIMAL(18,4)   NOT NULL DEFAULT 0,          -- 本次检验数量
        [defect_qty]    DECIMAL(18,4)   NOT NULL DEFAULT 0,          -- 本次不良数量
        [qualified_qty] DECIMAL(18,4)   NOT NULL DEFAULT 0,          -- 合格数量 = check_qty - defect_qty
        [checker]       NVARCHAR(64)    NULL,                        -- 检验员
        [remark]        NVARCHAR(255)   NULL,                        -- 备注
        [check_time]    DATETIME        NOT NULL DEFAULT GETDATE(),  -- 检验时间
        [create_time]   DATETIME        NOT NULL DEFAULT GETDATE(),
        [update_time]   DATETIME        NOT NULL DEFAULT GETDATE()
    );

    CREATE NONCLUSTERED INDEX [IX_wage_check_report_task_no]
        ON [dbo].[wage_check_report] ([task_no]);
END
GO

-- 2. wage_pay_stat 加 defect_qty 字段（不良数量累计）
IF NOT EXISTS (SELECT * FROM sys.columns
               WHERE object_id = OBJECT_ID(N'[dbo].[wage_pay_stat]')
                 AND name = 'defect_qty')
BEGIN
    ALTER TABLE [dbo].[wage_pay_stat]
        ADD [defect_qty] DECIMAL(18,4) NOT NULL DEFAULT 0;
END
GO
