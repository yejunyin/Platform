"""
导入塑料件丝印总表到 wage_price 表
规则：
- 价格不导入（price 不写入）
- 原先存在的 material_code 跳过
- 现有表中重复的 material_code 清理（保留最早一条）
- 加 material_code 唯一约束
"""
import pyodbc
import pandas as pd
import datetime

conn_str = (
    "DRIVER={ODBC Driver 17 for SQL Server};"
    "SERVER=192.168.1.228;"
    "DATABASE=HLEIMS2026082008001;"
    "UID=sa;PWD=Hltest@123;TrustServerCertificate=yes"
)

excel_path = r'e:\叶的共享文件\Platform\backend\塑料件丝印总表_20261128 (gxxxb).xlsx'

conn = pyodbc.connect(conn_str)
conn.autocommit = False
cursor = conn.cursor()

try:
    # ========== Step 1: 清理现有表中重复的 material_code ==========
    print("=" * 60)
    print("Step 1: 清理现有表中重复的 material_code")
    print("=" * 60)

    cursor.execute("""
        SELECT material_code, COUNT(*) cnt
        FROM wage_price
        WHERE deleted = 0 AND material_code IS NOT NULL AND material_code != ''
        GROUP BY material_code
        HAVING COUNT(*) > 1
    """)
    dups = cursor.fetchall()
    if dups:
        for dup in dups:
            code = dup[0]
            cursor.execute("""
                DELETE FROM wage_price
                WHERE material_code = ? AND id NOT IN (
                    SELECT MIN(id) FROM wage_price WHERE material_code = ? AND deleted = 0
                )
            """, code, code)
            print(f"  清理重复 material_code={code}, 删除 {dup[1]-1} 条")
    else:
        print("  无重复 material_code")

    # ========== Step 2: 添加 material_code 唯一约束 ==========
    print("\n" + "=" * 60)
    print("Step 2: 添加 material_code 唯一约束")
    print("=" * 60)

    # 检查是否已存在唯一约束
    cursor.execute("""
        SELECT name FROM sys.indexes
        WHERE object_id = OBJECT_ID('wage_price') AND is_unique = 1
        AND name LIKE '%material%'
    """)
    existing_uk = cursor.fetchall()
    if existing_uk:
        print(f"  唯一约束已存在: {existing_uk}")
    else:
        cursor.execute("""
            IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = 'UQ_wage_price_material_code' AND object_id = OBJECT_ID('wage_price'))
            CREATE UNIQUE NONCLUSTERED INDEX [UQ_wage_price_material_code]
            ON [wage_price]([material_code])
            WHERE material_code IS NOT NULL AND material_code != ''
        """)
        print("  创建唯一约束 UQ_wage_price_material_code 成功")

    conn.commit()

    # ========== Step 3: 读取 Excel 并清洗 ==========
    print("\n" + "=" * 60)
    print("Step 3: 读取 Excel 并清洗")
    print("=" * 60)

    df = pd.read_excel(excel_path)
    df = df.rename(columns={
        '编号': 'material_code',
        '名称': 'material_name',
        '丝印工序': 'process_name',
        '失效': 'is_expired'
    })

    # 只保留需要的字段
    df = df[['material_code', 'material_name', 'process_name', 'is_expired']].copy()

    # 清洗
    df['material_code'] = df['material_code'].astype(str).str.strip()
    df['material_name'] = df['material_name'].astype(str).str.strip()
    df['process_name'] = df['process_name'].astype(str).str.strip()

    # 去掉 material_code 为空的
    df = df[df['material_code'] != '']
    df = df[df['material_code'].notna()]

    # Excel 内部去重（material_code 唯一，保留第一条）
    before_dedup = len(df)
    df = df.drop_duplicates(subset=['material_code'], keep='first')
    after_dedup = len(df)
    print(f"  清洗后 {before_dedup} → {after_dedup} 行")

    # ========== Step 4: 查询已存在的 material_code ==========
    print("\n" + "=" * 60)
    print("Step 4: 过滤已存在的 material_code")
    print("=" * 60)

    cursor.execute("SELECT material_code FROM wage_price WHERE deleted = 0 AND material_code IS NOT NULL")
    existing = set(row[0] for row in cursor.fetchall())

    df_new = df[~df['material_code'].isin(existing)].copy()
    print(f"  Excel 总数: {len(df)}")
    print(f"  已存在跳过: {len(df) - len(df_new)}")
    print(f"  待导入: {len(df_new)}")

    # ========== Step 5: 批量插入 ==========
    print("\n" + "=" * 60)
    print("Step 5: 批量插入")
    print("=" * 60)

    now = datetime.datetime.now()
    inserted = 0
    skipped_expired = 0

    for _, row in df_new.iterrows():
        # 判断状态：失效列 = "是" → 停用，否则启用
        status = '停用' if str(row['is_expired']).strip() == '是' else '启用'

        try:
            # 用时间戳生成 BIGINT id
            ts = int(datetime.datetime.now().timestamp() * 1000000) + inserted
            cursor.execute("""
                INSERT INTO wage_price
                (id, material_code, material_name, process_name, unit_price,
                 effective_date, expiry_date, status, deleted, create_time, update_time)
                VALUES (?, ?, ?, ?, 0, NULL, NULL, ?, 0, ?, ?)
            """, ts, row['material_code'], row['material_name'], row['process_name'],
                 status, now, now)
            inserted += 1
        except pyodbc.IntegrityError as e:
            # 唯一约束冲突，跳过
            skipped_expired += 1
            continue

    conn.commit()
    print(f"  成功插入: {inserted}")
    print(f"  唯一约束冲突跳过: {skipped_expired}")

    # ========== Step 6: 验证 ==========
    print("\n" + "=" * 60)
    print("Step 6: 验证")
    print("=" * 60)

    cursor.execute("SELECT COUNT(*) FROM wage_price WHERE deleted = 0")
    total = cursor.fetchone()[0]
    print(f"  总记录数: {total}")

    cursor.execute("""
        SELECT material_code, COUNT(*) cnt
        FROM wage_price
        WHERE deleted = 0 AND material_code IS NOT NULL
        GROUP BY material_code
        HAVING COUNT(*) > 1
    """)
    dup_after = cursor.fetchall()
    print(f"  重复 material_code: {len(dup_after)}")

    cursor.execute("SELECT TOP 5 material_code, material_name, process_name, status FROM wage_price ORDER BY create_time DESC")
    print("  最新5条:")
    for row in cursor.fetchall():
        print(f"    {row}")

    print("\n✅ 导入完成！")

except Exception as e:
    conn.rollback()
    print(f"\n❌ 出错: {e}")
    raise
finally:
    conn.close()
