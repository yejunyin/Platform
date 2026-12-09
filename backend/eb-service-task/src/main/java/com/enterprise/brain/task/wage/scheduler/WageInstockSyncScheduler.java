package com.enterprise.brain.task.wage.scheduler;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.enterprise.brain.task.service.KingdeeService;
import com.enterprise.brain.task.wage.entity.WagePayStat;
import com.enterprise.brain.task.wage.mapper.WagePayStatMapper;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;

/**
 * 计件复核 · 入库数量定时同步
 * <p>每次只处理 instock_qty IS NULL 或 = 0 的行（未同步 + 上次没查到入库的），
 * 已经 > 0 的锁定不重复查（入库数量不会再变）。</p>
 * <p>按 task_no 分组调金蝶 PRD_INSTOCK 查询 FMustQty，
 * 查不到金蝶记录的写 0，查到了用金蝶结果覆盖。</p>
 */
@Slf4j
@Component
public class WageInstockSyncScheduler {

    @Value("${wage.instock-sync.enabled:true}")
    private boolean enabled;

    /** 每个 task_no 查询完后的静默间隔（毫秒），避免打爆金蝶 */
    @Value("${wage.instock-sync.per-task-sleep-ms:300}")
    private int perTaskSleepMs;

    @Resource
    private KingdeeService kingdeeService;

    @Resource
    private WagePayStatMapper payStatMapper;

    /**
     * 启动完成后立即执行一次（避免首次启动后等一整天才有数据）
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        if (enabled) {
            log.info("[入库同步] 应用启动完成，立即执行一次同步");
            doSync();
        }
    }

    /**
     * 定时同步（默认每天凌晨 2 点），cron 可在 application.yml 里配
     */
    @Scheduled(cron = "${wage.instock-sync.cron:0 0 2 * * ?}")
    public void scheduledSync() {
        if (!enabled) {
            log.debug("[入库同步] enabled=false，跳过定时执行");
            return;
        }
        doSync();
    }

    // ============ 核心同步 ============

    /**
     * 同步入口（手动触发也走这里）
     */
    public Map<String, Object> doSync() {
        long start = System.currentTimeMillis();
        Map<String, Object> result = new HashMap<>();
        int rowsSynced = 0;
        int taskCount = 0;
        try {
            // Step1: 查需要同步的行 — instock_qty IS NULL 或 = 0 的才查
            List<WagePayStat> pending = payStatMapper.selectListForInstockSync();
            if (pending.isEmpty()) {
                log.info("[入库同步] 无可同步行（所有行入库数量均 > 0），跳过");
                result.put("rowsSynced", 0);
                result.put("taskCount", 0);
                result.put("costMs", System.currentTimeMillis() - start);
                return result;
            }

            // Step2: 收集所有唯一 task_no
            Set<String> taskNos = new LinkedHashSet<>();
            for (WagePayStat r : pending) {
                if (r.getTaskNo() != null && r.getMaterialCode() != null) {
                    taskNos.add(r.getTaskNo());
                }
            }

            log.info("[入库同步] 待处理明细行={}，涉及任务单={}", pending.size(), taskNos.size());

            // Step3: 每个 task_no 调一次金蝶 PRD_INSTOCK，拿到 Map<materialCode, 入库数量>
            Map<String, Map<String, BigDecimal>> taskMaterialInstock = new HashMap<>();
            for (String taskNo : taskNos) {
                taskCount++;
                String escapedTaskNo = taskNo.replace("'", "''");
                String filter = "F_hll_Text1='" + escapedTaskNo + "'";
                try {
                    List<JsonNode> rows = kingdeeService.executeBillQuery(
                            "PRD_INSTOCK",
                            "FMustQty,FMaterialId.FNumber",
                            filter, null, 0);

                    Map<String, BigDecimal> qtyMap = new HashMap<>();
                    for (JsonNode row : rows) {
                        // 金蝶 executeBillQuery 返回数组格式，按 FieldKeys 顺序取下标：
                        // FieldKeys=FMustQty,FMaterialId.FNumber → [0]=数量, [1]=物料编码
                        if (!row.isArray() || row.size() < 2) continue;

                        String matCode = kingdeeService.textOf(row.get(1));
                        if (matCode == null || matCode.isEmpty()) continue;

                        BigDecimal qty;
                        try {
                            String qtyStr = row.get(0).asText("0");
                            qty = new BigDecimal(qtyStr);
                        } catch (NumberFormatException e) {
                            log.warn("[入库同步] FMustQty 解析失败 taskNo={} mat={}", taskNo, matCode);
                            qty = BigDecimal.ZERO;
                        }
                        // 同一物料多条入库单 → 累加
                        qtyMap.merge(matCode, qty, BigDecimal::add);
                    }

                    taskMaterialInstock.put(taskNo, qtyMap);
                    log.info("[入库同步] taskNo={} 查到物料种类={}", taskNo, qtyMap.size());
                } catch (Exception e) {
                    log.error("[入库同步] 查询金蝶 PRD_INSTOCK 失败 taskNo={}: {}", taskNo, e.getMessage());
                    // 单个 taskNo 失败不阻塞整体，继续下一个
                }

                // 静默
                if (perTaskSleepMs > 0 && taskCount < taskNos.size()) {
                    try { Thread.sleep(perTaskSleepMs); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                }
            }

            // Step4: 按 id 覆盖写回 instock_qty（只覆盖待同步的那批行）
            for (WagePayStat row : pending) {
                if (row.getTaskNo() == null || row.getMaterialCode() == null) continue;
                Map<String, BigDecimal> matQty = taskMaterialInstock.get(row.getTaskNo());
                // 金蝶没查到 → 写 0；查到了 → 取对应物料数量
                BigDecimal qty = matQty == null ? BigDecimal.ZERO
                        : matQty.getOrDefault(row.getMaterialCode(), BigDecimal.ZERO);

                UpdateWrapper<WagePayStat> uw = new UpdateWrapper<>();
                uw.eq("id", row.getId()).set("instock_qty", qty);
                payStatMapper.update(null, uw);
                rowsSynced++;
            }

        } catch (Exception e) {
            log.error("[入库同步] 执行异常: {}", e.getMessage(), e);
        }

        long costMs = System.currentTimeMillis() - start;
        log.info("[入库同步] 本轮完成，覆盖行数={}，任务单={}，耗时={}ms", rowsSynced, taskCount, costMs);
        result.put("rowsSynced", rowsSynced);
        result.put("taskCount", taskCount);
        result.put("costMs", costMs);
        return result;
    }
}
