-- =============================================
-- 权限体系：sys_user.role + sys_role_permission
-- 以「大目录」为分割点（dashboard/task/qms/wage/system）
-- =============================================

-- 1. sys_user 加 role 列
IF COL_LENGTH('sys_user', 'role') IS NULL
BEGIN
  ALTER TABLE sys_user ADD role VARCHAR(32) NOT NULL DEFAULT 'operator';
  PRINT '>> 已添加 sys_user.role 列';
END
ELSE
BEGIN
  PRINT '>> sys_user.role 列已存在，跳过';
END

-- 2. 创建角色权限表（role → domain_key 映射）
IF OBJECT_ID('sys_role_permission', 'U') IS NULL
BEGIN
  CREATE TABLE sys_role_permission (
    id          BIGINT         IDENTITY(1,1) NOT NULL PRIMARY KEY,
    role_key    VARCHAR(32)    NOT NULL,
    domain_key  VARCHAR(64)    NOT NULL,
    create_time DATETIME2      NOT NULL DEFAULT SYSDATETIME(),
    CONSTRAINT  UK_role_domain  UNIQUE NONCLUSTERED (role_key, domain_key)
  );
  PRINT '>> 已创建 sys_role_permission 表';
END
ELSE
BEGIN
  PRINT '>> sys_role_permission 表已存在，跳过';
END

-- 3. 清空旧数据后写入默认权限（幂等：用 NOT EXISTS 防重复）
DECLARE @sql NVARCHAR(MAX) = N'';
DELETE FROM sys_role_permission;

INSERT INTO sys_role_permission (role_key, domain_key) VALUES
('admin',    'dashboard'), ('admin',    'task'), ('admin',    'qms'), ('admin',    'wage'), ('admin',    'system'),
('manager',  'dashboard'), ('manager',  'task'), ('manager',  'qms'), ('manager',  'wage'),
('operator', 'dashboard'), ('operator', 'task'), ('operator', 'qms'),
('viewer',   'dashboard'), ('viewer',   'task'),
('guest',    'dashboard');
PRINT '>> 已初始化默认权限矩阵';

-- 4. 给现有在职用户分配角色：叶军营 → admin，其余 → operator
UPDATE sys_user SET role = 'admin'
 WHERE username = 'LB202604035' AND deleted = 0 AND (role IS NULL OR role IN ('', 'operator'));

UPDATE sys_user SET role = 'operator'
 WHERE deleted = 0 AND (role IS NULL OR role = '');
PRINT '>> 已为现有用户分配默认角色';

-- 5. 验证
SELECT 'sys_user.role 分布' AS info;
SELECT role, COUNT(*) AS cnt FROM sys_user WHERE deleted = 0 GROUP BY role;

SELECT 'sys_role_permission 数据' AS info;
SELECT role_key, domain_key FROM sys_role_permission ORDER BY role_key, domain_key;
