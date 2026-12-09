package com.enterprise.brain.task.wage.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.enterprise.brain.common.exception.BusinessException;
import com.enterprise.brain.task.wage.entity.WagePrice;
import com.enterprise.brain.task.wage.mapper.WagePriceMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
            return java.util.Collections.emptyList();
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
}
