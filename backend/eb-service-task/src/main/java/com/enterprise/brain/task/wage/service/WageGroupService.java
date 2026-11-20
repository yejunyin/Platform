package com.enterprise.brain.task.wage.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.enterprise.brain.common.exception.BusinessException;
import com.enterprise.brain.task.wage.dto.WageStaffVO;
import com.enterprise.brain.task.wage.entity.WageGroup;
import com.enterprise.brain.task.wage.mapper.WageGroupMapper;
import com.enterprise.brain.task.wage.mapper.WageStaffExtMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * 人员小组维护（含组内系数和/组员数冗余回写）
 */
@Service
public class WageGroupService {

    @Resource
    private WageGroupMapper groupMapper;
    @Resource
    private WageStaffExtMapper staffExtMapper;

    public List<WageGroup> list() {
        return groupMapper.selectList(new LambdaQueryWrapper<WageGroup>().orderByAsc(WageGroup::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public WageGroup save(WageGroup group) {
        String name = group.getGroupName() == null ? null : group.getGroupName().trim();
        if (name == null || name.isEmpty()) {
            throw new BusinessException("请填写小组名称");
        }
        group.setGroupName(name);
        if (group.getId() == null) {
            Long dup = groupMapper.selectCount(new LambdaQueryWrapper<WageGroup>()
                    .eq(WageGroup::getGroupName, name));
            if (dup != null && dup > 0) {
                throw new BusinessException("小组名称已存在：" + name);
            }
            if (group.getCoefSum() == null) group.setCoefSum(BigDecimal.ZERO);
            if (group.getMemberCount() == null) group.setMemberCount(0);
            // 新增也归一化空串 → null
            group.setLeaderNo(blankToNull(group.getLeaderNo()));
            group.setDefaultProcess(blankToNull(group.getDefaultProcess()));
            group.setRemark(blankToNull(group.getRemark()));
            groupMapper.insert(group);
        } else {
            Long dup = groupMapper.selectCount(new LambdaQueryWrapper<WageGroup>()
                    .eq(WageGroup::getGroupName, name)
                    .ne(WageGroup::getId, group.getId()));
            if (dup != null && dup > 0) {
                throw new BusinessException("小组名称已存在：" + name);
            }
            // 用 LambdaUpdateWrapper 显式 .set() 每个字段，绕过 updateById 跳过 null 的行为
            LambdaUpdateWrapper<WageGroup> uw = new LambdaUpdateWrapper<>();
            uw.eq(WageGroup::getId, group.getId())
                    .set(WageGroup::getGroupName, name)
                    .set(WageGroup::getLeaderNo, blankToNull(group.getLeaderNo()))
                    .set(WageGroup::getDefaultProcess, blankToNull(group.getDefaultProcess()))
                    .set(WageGroup::getRemark, blankToNull(group.getRemark()));
            groupMapper.update(null, uw);
            // 返回最新数据
            group = groupMapper.selectById(group.getId());
        }
        recalcRollup(group.getId());
        return group;
    }

    @Transactional(rollbackFor = Exception.class)
    public void remove(Long id) {
        WageGroup group = groupMapper.selectById(id);
        if (group == null) {
            throw new BusinessException("小组不存在或已删除");
        }
        List<WageStaffVO> members = staffExtMapper.selectActiveMembers(id);
        if (!members.isEmpty()) {
            throw new BusinessException("该小组仍有 " + members.size() + " 名在职成员，请先调整成员归属");
        }
        groupMapper.deleteById(id);
    }

    /**
     * 回写组内在职成员数与系数和
     */
    @Transactional(rollbackFor = Exception.class)
    public void recalcRollup(Long groupId) {
        if (groupId == null) {
            return;
        }
        WageGroup group = groupMapper.selectById(groupId);
        if (group == null) {
            return;
        }
        List<WageStaffVO> members = staffExtMapper.selectActiveMembers(groupId);
        BigDecimal sum = BigDecimal.ZERO;
        for (WageStaffVO m : members) {
            if (m.getCoef() != null) {
                sum = sum.add(m.getCoef());
            }
        }
        group.setMemberCount(members.size());
        group.setCoefSum(sum);
        groupMapper.updateById(group);
    }

    /** 空白串归一为 null，保留非空白原值 */
    private static String blankToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
