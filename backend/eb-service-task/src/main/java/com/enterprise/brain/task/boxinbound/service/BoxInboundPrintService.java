package com.enterprise.brain.task.boxinbound.service;

import com.enterprise.brain.common.exception.BusinessException;
import com.enterprise.brain.task.boxinbound.entity.MesBoxInbound;
import com.enterprise.brain.task.boxinbound.entity.MesBoxInboundDetail;
import com.enterprise.brain.task.boxinbound.mapper.MesBoxInboundDetailMapper;
import com.enterprise.brain.task.boxinbound.mapper.MesBoxInboundMapper;
import com.enterprise.brain.task.config.MaterialProperties;
import com.enterprise.brain.task.service.BartenderService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 按箱入库单 → BarTender Integration API 标签打印服务
 *
 * 两类标签：
 *   汇总标签（Summary）：一整条入库单的头信息 → 1 行 CSV
 *   明细标签（Detail）  ：每个箱一行 → N 行 CSV；每行对应一张标签
 *
 * CSV 组装由本类负责，BTXML/HTTP/响应解析 统一委托给 BartenderService
 */
@Slf4j
@Service
public class BoxInboundPrintService {

    private static final DateTimeFormatter FMT_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter FMT_PRINT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 汇总标签 CSV 列名 */
    private static final String SUMMARY_CSV_HEADER = "billNo,productionNo,productCode,productName,orderTotalQty,boxQtyPer,"
            + "boxCount,boundCount,unitCode,orderDate,createTime,productionDate";

    /** 明细标签 CSV 列名（每行一个箱） */
    private static final String DETAIL_CSV_HEADER = "billNo,productionNo,productCode,productName,boxNo,barcode,boxCode,"
            + "materialCode,materialName,goodQty,unitCode,batchCode,planTrackingNo,productionDate,printDate,indexstr";

    private static final String LOG_TAG = "按箱入库-打印";

    @Resource
    private MaterialProperties materialProperties;
    @Resource
    private MesBoxInboundMapper inboundMapper;
    @Resource
    private MesBoxInboundDetailMapper detailMapper;
    @Resource
    private BartenderService bartenderService;

    // ======================= 汇总标签 =======================

    /** 打印「汇总标签」（一整张入库单头信息，一行 CSV → 一张） */
    public BartenderService.PrintResult printSummary(Long inboundId) {
        MesBoxInbound inbound = inboundMapper.selectById(inboundId);
        if (inbound == null) {
            throw new BusinessException("入库单不存在 id=" + inboundId);
        }

        MaterialProperties.Print printCfg = materialProperties.getPrint();
        MaterialProperties.Print.Label labelCfg = printCfg.effectiveBoxInboundSummary();
        if (!printCfg.isEnabled() || !labelCfg.isEnabled()) {
            log.info("[{}] 打印开关关闭，跳过。inboundId={}", LOG_TAG, inboundId);
            return new BartenderService.PrintResult(true, "打印开关已关闭", null);
        }

        // 组装 CSV（汇总 = 一行）
        String csv = SUMMARY_CSV_HEADER + "\n" + buildSummaryCsvLine(inbound) + "\n";

        String jobName = labelCfg.getJobName();
        String effectivePrinter = labelCfg.getPrinter() == null || labelCfg.getPrinter().isEmpty()
                ? printCfg.getPrinter() : labelCfg.getPrinter();
        String effectiveFormat = labelCfg.getFormat() == null || labelCfg.getFormat().isEmpty()
                ? printCfg.getFormat() : labelCfg.getFormat();
        int effectiveCopies = labelCfg.getCopies() > 0 ? labelCfg.getCopies() : printCfg.getCopies();

        return bartenderService.submit(printCfg.getUrl(), jobName, effectivePrinter,
                effectiveFormat, effectiveCopies, csv, LOG_TAG + "-汇总");
    }

    // ======================= 明细标签 =======================

    /**
     * 打印「明细标签」（每行一个箱）
     *
     * @param boxNos 指定要打印的箱序号；null/空则打印全部
     */
    public BartenderService.PrintResult printDetail(Long inboundId, List<Integer> boxNos) {
        MesBoxInbound inbound = inboundMapper.selectById(inboundId);
        if (inbound == null) {
            throw new BusinessException("入库单不存在 id=" + inboundId);
        }
        List<MesBoxInboundDetail> all = detailMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<MesBoxInboundDetail>()
                        .eq(MesBoxInboundDetail::getInboundId, inboundId)
                        .orderByAsc(MesBoxInboundDetail::getBoxNo));
        if (all == null || all.isEmpty()) {
            throw new BusinessException("入库单无装箱明细 inboundId=" + inboundId);
        }

        // 过滤要打印的箱
        List<MesBoxInboundDetail> target;
        if (boxNos == null || boxNos.isEmpty()) {
            target = all;
        } else {
            Set<Integer> set = new java.util.HashSet<>(boxNos);
            target = all.stream().filter(d -> set.contains(d.getBoxNo())).collect(Collectors.toList());
            if (target.isEmpty()) {
                throw new BusinessException("指定的箱序号在入库单中不存在: " + boxNos);
            }
        }

        MaterialProperties.Print printCfg = materialProperties.getPrint();
        MaterialProperties.Print.Label labelCfg = printCfg.effectiveBoxInboundDetail();
        if (!printCfg.isEnabled() || !labelCfg.isEnabled()) {
            log.info("[{}] 打印开关关闭，跳过。inboundId={}", LOG_TAG, inboundId);
            return new BartenderService.PrintResult(true, "打印开关已关闭", null);
        }

        // 组装 CSV（每行一个箱）
        StringBuilder csvSb = new StringBuilder();
        csvSb.append(DETAIL_CSV_HEADER).append('\n');
        for (MesBoxInboundDetail d : target) {
            csvSb.append(buildDetailCsvLine(inbound, d)).append('\n');
        }

        String jobName = labelCfg.getJobName();
        String effectivePrinter = labelCfg.getPrinter() == null || labelCfg.getPrinter().isEmpty()
                ? printCfg.getPrinter() : labelCfg.getPrinter();
        String effectiveFormat = labelCfg.getFormat() == null || labelCfg.getFormat().isEmpty()
                ? printCfg.getFormat() : labelCfg.getFormat();
        int effectiveCopies = labelCfg.getCopies() > 0 ? labelCfg.getCopies() : printCfg.getCopies();

        return bartenderService.submit(printCfg.getUrl(), jobName, effectivePrinter,
                effectiveFormat, effectiveCopies, csvSb.toString(), LOG_TAG + "-明细");
    }

    // ======================= CSV 组装 =======================

    /** 汇总标签单行 CSV（顺序与 SUMMARY_CSV_HEADER 严格对齐） */
    private String buildSummaryCsvLine(MesBoxInbound inbound) {
        // unitCode 在头表没有，从第一条明细取
        String unitCode = "";
        List<MesBoxInboundDetail> firstDetail = detailMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<MesBoxInboundDetail>()
                        .eq(MesBoxInboundDetail::getInboundId, inbound.getId())
                        .last("top 1"));
        if (firstDetail != null && !firstDetail.isEmpty() && firstDetail.get(0).getUnitCode() != null) {
            unitCode = firstDetail.get(0).getUnitCode();
        }

        String[] fields = new String[]{
                nvl(inbound.getBillNo()),
                nvl(inbound.getProductionNo()),
                nvl(inbound.getProductCode()),
                nvl(inbound.getProductName()),
                scale2(inbound.getOrderTotalQty()),
                scale2(inbound.getBoxQtyPer()),
                inbound.getBoxCount() != null ? String.valueOf(inbound.getBoxCount()) : "",
                inbound.getBoundCount() != null ? String.valueOf(inbound.getBoundCount()) : "",
                unitCode,
                inbound.getCreateTime() != null ? inbound.getCreateTime().format(FMT_DATE) : "",
                inbound.getCreateTime() != null ? inbound.getCreateTime().format(FMT_PRINT) : "",
                LocalDate.now().format(FMT_DATE),
        };
        return String.join(",", fields);
    }

    /** 明细标签单行 CSV（顺序与 DETAIL_CSV_HEADER 严格对齐） */
    private String buildDetailCsvLine(MesBoxInbound inbound, MesBoxInboundDetail d) {
        String[] fields = new String[]{
                nvl(inbound.getBillNo()),
                nvl(inbound.getProductionNo()),
                nvl(inbound.getProductCode()),
                nvl(inbound.getProductName()),
                d.getBoxNo() != null ? String.valueOf(d.getBoxNo()) : "",
                nvl(d.getBarcode()),
                nvl(d.getBoxCode()),
                nvl(d.getMaterialCode()),
                nvl(d.getMaterialName()),
                scale2(d.getGoodQty()),
                nvl(d.getUnitCode()),
                nvl(d.getBatchCode()),
                nvl(d.getPlanTrackingNo()),
                d.getProductionDate() != null ? d.getProductionDate().format(FMT_DATE) : "",
                LocalDateTime.now().format(FMT_PRINT),
                nvl(inbound.getProductionNo()) + "-" + (d.getBoxNo() != null ? d.getBoxNo() : ""),
        };
        return String.join(",", fields);
    }

    // ======================= 小工具 =======================

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private static String scale2(BigDecimal qty) {
        if (qty == null) return "";
        return qty.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
