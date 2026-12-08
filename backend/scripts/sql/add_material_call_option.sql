-- ============================================================
-- 补退料模块运行时配置（键值表）
-- 用途：替代 application.yml 硬编码，实现运行中可调的功能开关
-- 访问：MyBatis-Plus BaseMapper，selectOne(kvOption.key='xxx')
-- 现有 key：
--   material_print_auto_enabled  —— 质检审核通过后是否自动触发退料标签打印
--                                   1=启用(默认)  0=关闭
-- ============================================================

USE HLEIMS2026082008001
GO

IF OBJECT_ID('dbo.DB_MATERIAL_CALL_OPTION', 'U') IS NULL
BEGIN
    CREATE TABLE dbo.DB_MATERIAL_CALL_OPTION (
        OPTION_KEY      VARCHAR(64)     NOT NULL,
        OPTION_VALUE    VARCHAR(256)    NOT NULL,
        DESCRIPTION     NVARCHAR(200)   NULL,
        UPDATE_TIME     DATETIME2       NULL,
        CONSTRAINT PK_DB_MATERIAL_CALL_OPTION PRIMARY KEY CLUSTERED (OPTION_KEY ASC)
    );
    PRINT '已创建表 DB_MATERIAL_CALL_OPTION';
END
ELSE
    PRINT '表 DB_MATERIAL_CALL_OPTION 已存在，跳过';
GO

-- 初始化自动打印开关（启用）
IF NOT EXISTS (SELECT 1 FROM dbo.DB_MATERIAL_CALL_OPTION WHERE OPTION_KEY = 'material_print_auto_enabled')
BEGIN
    INSERT INTO dbo.DB_MATERIAL_CALL_OPTION (OPTION_KEY, OPTION_VALUE, DESCRIPTION, UPDATE_TIME)
    VALUES ('material_print_auto_enabled', '1', N'退料单质检审核通过后是否自动触发标签打印；1启用 0关闭', GETDATE());
    PRINT '已初始化 key=material_print_auto_enabled (value=1)';
END
ELSE
    PRINT 'key=material_print_auto_enabled 已存在，跳过初始化';
GO

SELECT * FROM dbo.DB_MATERIAL_CALL_OPTION;
GO
