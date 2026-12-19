package com.enterprise.brain.task.wage.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.enterprise.brain.common.exception.BusinessException;
import com.enterprise.brain.task.wage.entity.WagePrice;
import com.enterprise.brain.task.wage.mapper.WagePriceMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 单价工序资料维护
 */
@Service
public class WagePriceService {

    @Resource
    private WagePriceMapper priceMapper;

    public List<WagePrice> list(String processName, String status, String keyword) {
        LambdaQueryWrapper<WagePrice> qw = new LambdaQueryWrapper<WagePrice>()
                .orderByDesc(WagePrice::getId);
        if (processName != null && !processName.isEmpty()) {
            qw.eq(WagePrice::getProcessName, processName);
        }
        if (status != null && !status.isEmpty()) {
            qw.eq(WagePrice::getStatus, status);
        }
        if (keyword != null && !keyword.isEmpty()) {
            qw.like(WagePrice::getMaterialCode, keyword);
        }
        return priceMapper.selectList(qw);
    }

    @Transactional(rollbackFor = Exception.class)
    public WagePrice save(WagePrice price) {
        if (price.getMaterialCode() == null || price.getMaterialCode().trim().isEmpty()) {
            throw new BusinessException("请填写物料代码");
        }
        if (price.getUnitPrice() == null) {
            throw new BusinessException("请填写单价");
        }
        price.setMaterialCode(price.getMaterialCode().trim());
        if (price.getProcessName() != null) {
            price.setProcessName(price.getProcessName().trim());
        }
        if (price.getStatus() == null || price.getStatus().isEmpty()) {
            price.setStatus("启用");
        }
        if (price.getId() == null) {
            priceMapper.insert(price);
        } else {
            WagePrice old = priceMapper.selectById(price.getId());
            if (old == null) {
                throw new BusinessException("单价记录不存在或已删除");
            }
            old.setMaterialCode(price.getMaterialCode());
            old.setProcessName(price.getProcessName());
            old.setUnitPrice(price.getUnitPrice());
            old.setEffectiveDate(price.getEffectiveDate());
            old.setExpiryDate(price.getExpiryDate());
            old.setStatus(price.getStatus());
            priceMapper.updateById(old);
            price = old;
        }
        return price;
    }

    @Transactional(rollbackFor = Exception.class)
    public void remove(Long id) {
        if (priceMapper.selectById(id) == null) {
            throw new BusinessException("单价记录不存在或已删除");
        }
        priceMapper.deleteById(id);
    }

    /**
     * 按物料代码匹配工序名（用于一键报工时按工序名归组分派小组）
     *
     * @param materialCode 物料代码
     * @return 工序名；无匹配返回 null
     */
    public String matchProcessName(String materialCode) {
        if (materialCode == null || materialCode.trim().isEmpty()) return null;
        String code = materialCode.trim();
        java.time.LocalDate today = java.time.LocalDate.now();

        LambdaQueryWrapper<WagePrice> qw = new LambdaQueryWrapper<WagePrice>()
                .eq(WagePrice::getMaterialCode, code)
                .eq(WagePrice::getStatus, "启用")
                .isNotNull(WagePrice::getProcessName)
                .and(w -> w.isNull(WagePrice::getEffectiveDate).or().le(WagePrice::getEffectiveDate, today))
                .and(w -> w.isNull(WagePrice::getExpiryDate).or().ge(WagePrice::getExpiryDate, today))
                .orderByDesc(WagePrice::getEffectiveDate)
                .orderByDesc(WagePrice::getId);
        List<WagePrice> list = priceMapper.selectList(qw);
        return list.isEmpty() ? null : list.get(0).getProcessName();
    }

    /**
     * 按 物料代码（+可选工序）匹配当前有效单价
     * 匹配策略：先 物料+工序 精确匹配；失败再 仅物料 匹配（物料对应唯一单价）
     *
     * @param materialCode 物料代码（必填）
     * @param processName  工序名称（可选）
     * @return 单价；无匹配返回 null
     */
    public WagePrice matchPrice(String materialCode, String processName) {
        if (materialCode == null || materialCode.trim().isEmpty()) {
            return null;
        }
        String code = materialCode.trim();
        String proc = (processName != null && !processName.trim().isEmpty()) ? processName.trim() : null;
        java.time.LocalDate today = java.time.LocalDate.now();

        // 关卡1：物料 + 工序 精确匹配
        if (proc != null) {
            LambdaQueryWrapper<WagePrice> exactProc = new LambdaQueryWrapper<WagePrice>()
                    .eq(WagePrice::getMaterialCode, code)
                    .eq(WagePrice::getProcessName, proc)
                    .eq(WagePrice::getStatus, "启用")
                    .and(w -> w.isNull(WagePrice::getEffectiveDate).or().le(WagePrice::getEffectiveDate, today))
                    .and(w -> w.isNull(WagePrice::getExpiryDate).or().ge(WagePrice::getExpiryDate, today))
                    .orderByDesc(WagePrice::getEffectiveDate)
                    .orderByDesc(WagePrice::getId);
            List<WagePrice> list = priceMapper.selectList(exactProc);
            if (!list.isEmpty()) {
                return list.get(0);
            }
        }

        // 关卡2：仅物料匹配（一个物料对应一个单价）
        LambdaQueryWrapper<WagePrice> byMaterial = new LambdaQueryWrapper<WagePrice>()
                .eq(WagePrice::getMaterialCode, code)
                .eq(WagePrice::getStatus, "启用")
                .and(w -> w.isNull(WagePrice::getEffectiveDate).or().le(WagePrice::getEffectiveDate, today))
                .and(w -> w.isNull(WagePrice::getExpiryDate).or().ge(WagePrice::getExpiryDate, today))
                .orderByDesc(WagePrice::getEffectiveDate)
                .orderByDesc(WagePrice::getId);
        List<WagePrice> list = priceMapper.selectList(byMaterial);
        return list.isEmpty() ? null : list.get(0);
    }

    /**
     * 查询某物料所有当前有效单价（按工序名分条返回，用于复核时让用户选工序）
     */
    public List<WagePrice> listValidByMaterialCode(String materialCode) {
        if (materialCode == null || materialCode.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String code = materialCode.trim();
        java.time.LocalDate today = java.time.LocalDate.now();
        LambdaQueryWrapper<WagePrice> qw = new LambdaQueryWrapper<WagePrice>()
                .eq(WagePrice::getMaterialCode, code)
                .eq(WagePrice::getStatus, "启用")
                .and(w -> w.isNull(WagePrice::getEffectiveDate).or().le(WagePrice::getEffectiveDate, today))
                .and(w -> w.isNull(WagePrice::getExpiryDate).or().ge(WagePrice::getExpiryDate, today))
                .orderByDesc(WagePrice::getEffectiveDate)
                .orderByDesc(WagePrice::getId);
        return priceMapper.selectList(qw);
    }

    /**
     * 批量导入单价工序资料（按 material_code 唯一约束 upsert）
     * Excel 列：物料编码、物料名称、process_name；status 默认启用；unitPrice 默认 0
     *
     * @return 导入结果摘要
     */
    @Transactional(rollbackFor = Exception.class)
    public ImportResult importBatch(List<WagePrice> rows) {
        ImportResult result = new ImportResult();
        if (rows == null || rows.isEmpty()) {
            result.message = "导入数据为空";
            return result;
        }

        List<String> errors = new ArrayList<>();
        int inserted = 0;
        int updated = 0;
        int skipped = 0;

        // 先查询所有已有 material_code 对应记录，一次性装载避免 N+1
        List<String> codes = rows.stream()
                .filter(r -> r.getMaterialCode() != null && !r.getMaterialCode().trim().isEmpty())
                .map(r -> r.getMaterialCode().trim())
                .distinct()
                .toList();

        java.util.Map<String, WagePrice> existingMap = new java.util.HashMap<>();
        if (!codes.isEmpty()) {
            LambdaQueryWrapper<WagePrice> qw = new LambdaQueryWrapper<WagePrice>()
                    .in(WagePrice::getMaterialCode, codes);
            priceMapper.selectList(qw).forEach(p -> existingMap.put(p.getMaterialCode(), p));
        }

        for (int i = 0; i < rows.size(); i++) {
            WagePrice row = rows.get(i);
            String lineNo = String.valueOf(i + 2); // Excel 从第 2 行开始（表头占第 1 行）
            try {
                // 校验物料编码（必填）
                if (row.getMaterialCode() == null || row.getMaterialCode().trim().isEmpty()) {
                    errors.add("第" + lineNo + "行：物料编码为空，已跳过");
                    skipped++;
                    continue;
                }
                String code = row.getMaterialCode().trim();
                row.setMaterialCode(code);

                // 清理空白字段
                if (row.getMaterialName() != null) row.setMaterialName(row.getMaterialName().trim());
                if (row.getProcessName() != null) row.setProcessName(row.getProcessName().trim());

                // 默认值：状态=启用，单价=0
                if (row.getStatus() == null || row.getStatus().trim().isEmpty()) {
                    row.setStatus("启用");
                }
                if (row.getUnitPrice() == null) {
                    row.setUnitPrice(BigDecimal.ZERO);
                }

                // Upsert
                WagePrice existing = existingMap.get(code);
                if (existing != null) {
                    // 已存在：更新
                    existing.setMaterialName(row.getMaterialName());
                    existing.setProcessName(row.getProcessName());
                    existing.setUnitPrice(row.getUnitPrice());
                    existing.setEffectiveDate(row.getEffectiveDate());
                    existing.setExpiryDate(row.getExpiryDate());
                    existing.setStatus(row.getStatus());
                    existing.setUpdateTime(java.time.LocalDateTime.now());
                    priceMapper.updateById(existing);
                    updated++;
                } else {
                    // 不存在：新增
                    row.setCreateTime(java.time.LocalDateTime.now());
                    row.setDeleted(0);
                    priceMapper.insert(row);
                    existingMap.put(code, row); // 防 Excel 内重复
                    inserted++;
                }
            } catch (Exception e) {
                errors.add("第" + lineNo + "行：" + e.getMessage());
                skipped++;
            }
        }

        result.inserted = inserted;
        result.updated = updated;
        result.skipped = skipped;
        result.errors = errors;
        result.message = String.format("导入完成：新增 %d 条，更新 %d 条，跳过 %d 条", inserted, updated, skipped);
        return result;
    }

    /** 导入结果摘要 DTO */
    public static class ImportResult {
        public int inserted;
        public int updated;
        public int skipped;
        public List<String> errors = new ArrayList<>();
        public String message;
    }
}
