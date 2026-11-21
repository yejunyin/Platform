-- ============================================================
-- 工资核算：计件复核后需独立待审核，不能与已审核记录自动合并
-- 改造:
--   1. wage_pay_stat 加 wage_no 字段，关联到具体的 wage_record
--   2. wage_record 去掉 wage_no 唯一约束，允许同一人同一月有多条工资记录
-- ============================================================

USE [HLEIMS2026082008001];
GO

-- 1. wage_pay_stat 加 wage_no 字段（可空，新复核的明细为 NULL，审核后绑定）
IF NOT EXISTS (
    SELECT 1 FROM sys.columns
    WHERE object_id = OBJECT_ID('wage_pay_stat') AND name = 'wage_no'
)
BEGIN
    ALTER TABLE [wage_pay_stat] ADD [wage_no] VARCHAR(50) NULL;
    PRINT 'wage_pay_stat.wage_no 字段已添加';
END
ELSE
BEGIN
    PRINT 'wage_pay_stat.wage_no 字段已存在，跳过';
END
GO

-- 2. wage_record 去掉 wage_no 唯一约束（改用普通索引，允许多批次工资记录）
IF EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE name = 'UK_wage_record_no' AND object_id = OBJECT_ID('wage_record')
)
BEGIN
    DROP INDEX [UK_wage_record_no] ON [wage_record];
    PRINT 'UK_wage_record_no 唯一约束已删除';
END
GO

-- 3. wage_no 改为普通索引（方便按工资单号查询多条记录）
IF NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE name = 'IX_wage_record_no' AND object_id = OBJECT_ID('wage_record')
)
BEGIN
    CREATE NONCLUSTERED INDEX [IX_wage_record_no] ON [wage_record]([wage_no]);
    PRINT 'IX_wage_record_no 普通索引已创建';
END
GO

-- 4. wage_pay_stat.wage_no 加索引（方便按批次查明细）
IF NOT EXISTS (
    SELECT 1 FROM sys.indexes
    WHERE name = 'IX_wage_pay_stat_wage_no' AND object_id = OBJECT_ID('wage_pay_stat')
)
BEGIN
    CREATE NONCLUSTERED INDEX [IX_wage_pay_stat_wage_no] ON [wage_pay_stat]([wage_no]);
    PRINT 'IX_wage_pay_stat_wage_no 索引已创建';
END
GO

-- 5. 迁移历史数据：将现有已复核且已有对应 wage_record 的 paystat 绑定 wage_no
--    规则：wage_no = WG{YYYYMM}-{工号}（兼容旧数据的无序号格式）
DECLARE @sql NVARCHAR(MAX);
SET @sql = N'
    UPDATE ps
    SET ps.wage_no = wr.wage_no
    FROM wage_pay_stat ps
    INNER JOIN wage_record wr
      ON wr.settle_period = ps.wage_month
     AND wr.staff_no = ps.staff_no
     AND wr.deleted = 0
    WHERE ps.reviewer IS NOT NULL
      AND ps.wage_no IS NULL
      AND wr.audit_status IN (''已审核'', ''待审核'')
';
EXEC sp_executesql @sql;
PRINT '历史数据迁移完成';
GO

PRINT '[OK] wage_pay_stat_add_wage_no.sql 执行完成';
GO
