-- ============================================================
-- wage_price 表迁移：增加物料维护列（单价与物料绑定）
-- 数据库: HLEIMS2026082008001 (SQL Server 2016+)
-- 说明:
--   wage_price 原仅按工序定价，现增加 material_code 列，
--   单价匹配策略改为「物料(+可选工序)」匹配，一个物料可对应一个单价。
--   material_code 为业务主键；material_name 保留但前后端不再读写，
--   后续如界面需显示名称可再次启用。
-- 幂等：可重复执行（IF NOT EXISTS / COL_LENGTH 判断）
-- ============================================================

USE [HLEIMS2026082008001];
GO

-- 1. 增加 material_code 列（单价匹配键）
IF COL_LENGTH('wage_price', 'material_code') IS NULL
BEGIN
    ALTER TABLE [wage_price] ADD [material_code] VARCHAR(64) NULL;
    PRINT '[wage_price] 新增 material_code 列';
END
ELSE
    PRINT '[wage_price] material_code 列已存在，跳过';
GO

-- 2. 增加 material_name 列（保留字段，前后端暂不维护）
IF COL_LENGTH('wage_price', 'material_name') IS NULL
BEGIN
    ALTER TABLE [wage_price] ADD [material_name] NVARCHAR(200) NULL;
    PRINT '[wage_price] 新增 material_name 列（保留）';
END
ELSE
    PRINT '[wage_price] material_name 列已存在，跳过';
GO

-- 3. 给旧数据补默认 material_code（用 process_name 暂代，后续在界面录入真实物料编码）
UPDATE [wage_price]
SET [material_code] = [process_name]
WHERE [material_code] IS NULL;
GO

-- 4. 创建 material_code 索引（提升按物料匹配单价性能）
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = 'IX_wage_price_material' AND object_id = OBJECT_ID('wage_price'))
BEGIN
    CREATE NONCLUSTERED INDEX [IX_wage_price_material] ON [wage_price]([material_code]);
    PRINT '[wage_price] 创建 IX_wage_price_material 索引';
END
ELSE
    PRINT '[wage_price] IX_wage_price_material 索引已存在，跳过';
GO

PRINT '[OK] wage_price 表物料列迁移完成';
GO
