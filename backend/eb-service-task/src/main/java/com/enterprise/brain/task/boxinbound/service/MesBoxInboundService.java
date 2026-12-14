package com.enterprise.brain.task.boxinbound.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.enterprise.brain.common.exception.BusinessException;
import com.enterprise.brain.task.boxinbound.entity.MesBoxInbound;
import com.enterprise.brain.task.boxinbound.entity.MesBoxInboundDetail;
import com.enterprise.brain.task.boxinbound.mapper.MesBoxInboundDetailMapper;
import com.enterprise.brain.task.boxinbound.mapper.MesBoxInboundMapper;
import com.enterprise.brain.task.service.KingdeeService;
import com.enterprise.brain.task.service.WmsService;
import com.enterprise.brain.task.wms.dto.WmsPickingSendResponse;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * MES 生产订单逐箱绑箱入库 业务服务
 *
 * 功能:
 * 1. 按生产订单号查询金蝶 PRD_MO（生产订单）信息
 * 2. 创建按箱入库单（按每箱数量自动拆分箱数）
 * 3. 料箱条码绑定
 * 4. 推送 WMS 入库请求
 */
@Slf4j
@Service
public class MesBoxInboundService {

    @Resource
    private MesBoxInboundMapper inboundMapper;

    @Resource
    private MesBoxInboundDetailMapper detailMapper;

    @Resource
    private KingdeeService kingdeeService;

    @Resource
    private WmsService wmsService;

    @Resource
    private ObjectMapper objectMapper;

    // ======================= 1. 查金蝶 PRD_MO 生产订单 =======================

    /**
     * 按生产订单号查询金蝶 PRD_MO
     * FieldKeys(12列): FBillNo(0), FMaterialID.fnumber(1), FMaterialID.fname(2),
     *   FQty(3), FYieldQty(4), FStatus(5), FWorkShopID.fname(6), FDate(7), FMTONO(8),
     *   FUnitID.fnumber(9), FUnitID.fname(10), FEntity_FEntryId(11) —— 分录内码（用作 WMS OrderLineNo）
     *   注意：PRD_MO 是多分录单据，分录字段用 FEntity_ 前缀
     */
    public Map<String, Object> queryProductionOrder(String productionNo) {
        if (productionNo == null || productionNo.isBlank()) {
            throw new BusinessException("生产订单号不能为空");
        }
        String filter = "FBillNo = '" + productionNo.replace("'", "''") + "'";
        String fieldKeys = "FBillNo,FMaterialID.fnumber,FMaterialID.fname,FQty,FYieldQty,FStatus,FWorkShopID.fname,FDate,FMTONO,FUnitID.fnumber,FUnitID.fname,FTreeEntity_FEntryId";

        log.info("[按箱入库] 查金蝶 PRD_MO filter={}", filter);
        List<JsonNode> rows = kingdeeService.executeBillQuery("PRD_MO", fieldKeys, filter, null, 10);

        if (rows == null || rows.isEmpty()) {
            throw new BusinessException("金蝶未找到生产订单: " + productionNo);
        }

        JsonNode row = rows.get(0);
        if (!row.isArray()) {
            throw new BusinessException("金蝶返回格式异常");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("billNo", kingdeeService.textOf(row.get(0)));
        result.put("productCode", kingdeeService.textOf(row.get(1)));
        result.put("productName", kingdeeService.textOf(row.get(2)));
        result.put("orderQty", kingdeeService.decimalOf(row.get(3)));
        result.put("yieldQty", kingdeeService.decimalOf(row.get(4)));
        result.put("status", kingdeeService.textOf(row.get(5)));
        result.put("workshop", kingdeeService.textOf(row.get(6)));
        result.put("orderDate", kingdeeService.textOf(row.get(7)));
        result.put("planTrackingNo", kingdeeService.textOf(row.get(8)));
        result.put("unitCode", kingdeeService.textOf(row.get(9)));
        result.put("unitName", kingdeeService.textOf(row.get(10)));
        result.put("entryId", kingdeeService.textOf(row.get(11)));  // 金蝶分录内码

        log.info("[按箱入库] PRD_MO 查询结果: {}", result);
        return result;
    }

    /**
     * 查 PRD_MO 全部分录 → 返回 materialCode → 分录内码(FTreeEntity_FEntryId) 映射，
     * 推送 WMS 时用作 OrderLineNo（必须是金蝶分录内码，查不到直接阻断）
     */
    private Map<String, String> queryMoEntryMap(String productionNo) {
        String filter = "FBillNo = '" + productionNo.replace("'", "''") + "'";
        String fieldKeys = "FMaterialID.fnumber,FTreeEntity_FEntryId";
        List<JsonNode> rows = kingdeeService.executeBillQuery("PRD_MO", fieldKeys, filter, null, 50);
        Map<String, String> map = new HashMap<>();
        if (rows != null) {
            for (JsonNode r : rows) {
                if (r.isArray() && r.size() >= 2) {
                    String mat = kingdeeService.textOf(r.get(0));
                    String eid = kingdeeService.textOf(r.get(1));
                    if (mat != null && !mat.isBlank() && eid != null) {
                        map.put(mat, eid);
                    }
                }
            }
        }
        log.info("[按箱入库] PRD_MO 分录映射 productionNo={}, materials={}", productionNo, map.keySet());
        return map;
    }

    // ======================= 2. 创建按箱入库单 =======================

    /**
     * 创建按箱入库单（带自动拆分箱数 + 生成条码）
     *
     * @param productionNo 生产订单号
     * @param boxQtyPer    每箱数量
     */
    @Transactional
    public MesBoxInbound createInbound(String productionNo, BigDecimal boxQtyPer) {
        if (productionNo == null || productionNo.isBlank()) {
            throw new BusinessException("生产订单号不能为空");
        }
        if (boxQtyPer == null || boxQtyPer.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("每箱数量必须大于0");
        }

        // 0. 按生产订单号查重 —— 同一生产订单只允许创建一张入库单
        Long existing = inboundMapper.selectCount(
                new LambdaQueryWrapper<MesBoxInbound>()
                        .eq(MesBoxInbound::getProductionNo, productionNo));
        if (existing != null && existing > 0) {
            throw new BusinessException("该生产订单已创建过入库单，不允许重复建单（请在历史记录中继续操作）");
        }

        // 1. 查生产订单信息
        Map<String, Object> orderInfo = queryProductionOrder(productionNo);
        BigDecimal orderQty = (BigDecimal) orderInfo.get("orderQty");
        if (orderQty == null || orderQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("生产订单数量无效");
        }

        // 2. 计算箱数
        int boxCount = orderQty.divide(boxQtyPer, 0, RoundingMode.UP).intValue();
        BigDecimal lastBoxQty = orderQty.remainder(boxQtyPer);
        if (lastBoxQty.compareTo(BigDecimal.ZERO) == 0) {
            lastBoxQty = boxQtyPer; // 整除时最后一箱也是满的
        }

        // 3. 生成单号
        String billNo = generateBillNo();

        // 4. 创建单头
        MesBoxInbound inbound = new MesBoxInbound();
        inbound.setBillNo(billNo);
        inbound.setProductionNo(productionNo);
        inbound.setProductCode((String) orderInfo.get("productCode"));
        inbound.setProductName((String) orderInfo.get("productName"));
        inbound.setOrderTotalQty(orderQty);
        inbound.setBoxQtyPer(boxQtyPer);
        inbound.setBoxCount(boxCount);
        inbound.setBoundCount(0);
        inbound.setStatus("draft");
        inbound.setCreateTime(LocalDateTime.now());
        inbound.setUpdateTime(LocalDateTime.now());
        inboundMapper.insert(inbound);

        // 5. 生成箱明细 + 条码
        String productCode = (String) orderInfo.get("productCode");
        String productName = (String) orderInfo.get("productName");
        String unitCode = (String) orderInfo.get("unitCode");
        String planTrackingNo = (String) orderInfo.get("planTrackingNo");

        LocalDate today = LocalDate.now();
        String dateStr = today.format(DateTimeFormatter.ofPattern("yyyyMMdd"));

        // 5.1 查物料是否启用批号管理（BD_MATERIAL.FIsBatchManage）
        String batchCode = null;
        try {
            String filter = "FNumber = '" + productCode.replace("'", "''") + "'";
            List<JsonNode> matRows = kingdeeService.executeBillQuery("BD_MATERIAL",
                    "FNumber,FIsBatchManage", filter, null, 5);
            if (matRows != null && !matRows.isEmpty()) {
                JsonNode row = matRows.get(0);
                if (row.isArray() && row.size() >= 2) {
                    String isBatchManage = kingdeeService.textOf(row.get(1));
                    // 兼容金蝶可能返回的多种真值形式: "true" / "True" / "1" / "Y" / "是"
                    boolean enabled = isBatchManage != null &&
                            ("true".equalsIgnoreCase(isBatchManage)
                                    || "1".equals(isBatchManage.trim())
                                    || "Y".equalsIgnoreCase(isBatchManage.trim())
                                    || "是".equals(isBatchManage.trim()));
                    if (enabled) {
                        batchCode = dateStr;
                        log.info("[按箱入库] 物料 {} 启用批号管理，自动生成 batchCode={}", productCode, batchCode);
                    } else {
                        log.info("[按箱入库] 物料 {} 未启用批号管理，跳过 batchCode 生成 (FIsBatchManage={})", productCode, isBatchManage);
                    }
                }
            }
        } catch (Exception e) {
            // 查物料失败不阻断建单流程，只是没有 batchCode
            log.warn("[按箱入库] 查询物料 FIsBatchManage 失败，跳过 batchCode 生成 productCode={}: {}", productCode, e.getMessage());
        }

        // 计算当前订单已有的箱数序号，生成唯一条码
        List<MesBoxInboundDetail> details = new ArrayList<>(boxCount);
        for (int i = 1; i <= boxCount; i++) {
            MesBoxInboundDetail detail = new MesBoxInboundDetail();
            detail.setInboundId(inbound.getId());
            detail.setBoxNo(i);

            // 条码格式参考图片: LM + 日期 + 序号 + 产品代码后缀
            // 示例: LM20261111001, LM20261111002 ...
            // 序号按当前入库单的箱序号生成
            detail.setBarcode("LM" + dateStr + String.format("%03d", i));

            // 物料信息从生产订单取
            detail.setMaterialCode(productCode);
            detail.setMaterialName(productName);
            detail.setUnitCode(unitCode);
            detail.setPlanTrackingNo(planTrackingNo);

            // 批号：物料启用批号管理时自动填充当天 yyyyMMdd
            detail.setBatchCode(batchCode);

            // 数量：最后一箱可能不满
            if (i == boxCount) {
                detail.setGoodQty(lastBoxQty);
            } else {
                detail.setGoodQty(boxQtyPer);
            }

            detail.setProductionDate(today);
            detail.setPushed(0);
            detail.setCreateTime(LocalDateTime.now());
            detail.setUpdateTime(LocalDateTime.now());
            detailMapper.insert(detail);
            details.add(detail);
        }

        inbound.setDetails(details);

        log.info("[按箱入库] 创建入库单 billNo={}, productionNo={}, boxCount={}, orderQty={}, boxQtyPer={}",
                billNo, productionNo, boxCount, orderQty, boxQtyPer);

        return inbound;
    }

    // ======================= 3. 料箱条码绑定 =======================

    /**
     * 绑定料箱编码到装箱明细
     *
     * @param inboundId 入库单ID
     * @param boxNo     箱序号
     * @param boxCode   料箱编码（扫描获取）
     */
    @Transactional
    public MesBoxInboundDetail bindBoxCode(Long inboundId, Integer boxNo, String boxCode) {
        MesBoxInboundDetail detail = detailMapper.selectOne(
                new LambdaQueryWrapper<MesBoxInboundDetail>()
                        .eq(MesBoxInboundDetail::getInboundId, inboundId)
                        .eq(MesBoxInboundDetail::getBoxNo, boxNo));

        if (detail == null) {
            throw new BusinessException("未找到装箱明细 inboundId=" + inboundId + ", boxNo=" + boxNo);
        }

        // 已推送 WMS 的箱不允许再改料箱绑定
        if (detail.getPushed() != null && detail.getPushed() == 1) {
            throw new BusinessException("该箱已推送 WMS，不允许重新绑定");
        }

        // 同料箱码重扫 → 直接返回，不重复写
        if (boxCode.equals(detail.getBoxCode())) {
            log.info("[按箱入库] 料箱码未变，跳过重复绑定 inboundId={}, boxNo={}, boxCode={}",
                    inboundId, boxNo, boxCode);
            return detail;
        }

        // 已绑定不同料箱码 → 允许覆盖（推送未成功，用户重走三步换料箱）
        if (detail.getBoxCode() != null && !detail.getBoxCode().isBlank()) {
            log.info("[按箱入库] 覆盖料箱绑定 inboundId={}, boxNo={}, oldBoxCode={} → newBoxCode={}",
                    inboundId, boxNo, detail.getBoxCode(), boxCode);
        }

        detail.setBoxCode(boxCode);
        detail.setBoundTime(LocalDateTime.now());
        detail.setUpdateTime(LocalDateTime.now());
        detailMapper.updateById(detail);

        // 更新单头已绑箱数
        updateBoundCount(inboundId);

        log.info("[按箱入库] 绑定料箱 inboundId={}, boxNo={}, boxCode={}, barcode={}",
                inboundId, boxNo, boxCode, detail.getBarcode());

        return detail;
    }

    /**
     * 绑定条码到装箱明细（手动输入/扫描条码）
     *
     * @param inboundId 入库单ID
     * @param boxNo     箱序号
     * @param barcode   条码（扫描获取）
     */
    @Transactional
    public MesBoxInboundDetail bindBarcode(Long inboundId, Integer boxNo, String barcode) {
        MesBoxInboundDetail detail = detailMapper.selectOne(
                new LambdaQueryWrapper<MesBoxInboundDetail>()
                        .eq(MesBoxInboundDetail::getInboundId, inboundId)
                        .eq(MesBoxInboundDetail::getBoxNo, boxNo));

        if (detail == null) {
            throw new BusinessException("未找到装箱明细 inboundId=" + inboundId + ", boxNo=" + boxNo);
        }

        detail.setBarcode(barcode);
        detail.setUpdateTime(LocalDateTime.now());
        detailMapper.updateById(detail);

        log.info("[按箱入库] 更新条码 inboundId={}, boxNo={}, barcode={}", inboundId, boxNo, barcode);
        return detail;
    }

    /**
     * 一键绑定全部未绑定料箱为空（仅设置条码已生成的记录）
     * 实际场景中料箱编码需要扫描获取，这里提供批量更新
     */
    @Transactional
    public int batchUpdateDetail(Long inboundId, List<Map<String, Object>> updates) {
        int count = 0;
        for (Map<String, Object> u : updates) {
            Integer boxNo = (Integer) u.get("boxNo");
            String boxCode = (String) u.get("boxCode");

            MesBoxInboundDetail detail = detailMapper.selectOne(
                    new LambdaQueryWrapper<MesBoxInboundDetail>()
                            .eq(MesBoxInboundDetail::getInboundId, inboundId)
                            .eq(MesBoxInboundDetail::getBoxNo, boxNo));

            if (detail != null) {
                if (boxCode != null && !boxCode.isBlank()) {
                    detail.setBoxCode(boxCode);
                    detail.setBoundTime(LocalDateTime.now());
                }
                detail.setUpdateTime(LocalDateTime.now());
                detailMapper.updateById(detail);
                count++;
            }
        }

        updateBoundCount(inboundId);
        log.info("[按箱入库] 批量更新明细 inboundId={}, 更新条数={}", inboundId, count);
        return count;
    }

    /** 更新单头已绑箱数 */
    private void updateBoundCount(Long inboundId) {
        Long bound = detailMapper.selectCount(
                new LambdaQueryWrapper<MesBoxInboundDetail>()
                        .eq(MesBoxInboundDetail::getInboundId, inboundId)
                        .isNotNull(MesBoxInboundDetail::getBoxCode)
                        .ne(MesBoxInboundDetail::getBoxCode, ""));

        MesBoxInbound inbound = inboundMapper.selectById(inboundId);
        if (inbound != null) {
            inbound.setBoundCount(bound.intValue());
            // 状态：全部绑完 → bound，部分绑 → binding
            if (bound >= inbound.getBoxCount()) {
                inbound.setStatus("bound");
            } else if (bound > 0) {
                inbound.setStatus("binding");
            }
            inbound.setUpdateTime(LocalDateTime.now());
            inboundMapper.updateById(inbound);
        }
    }

    // ======================= 4. 推送 WMS（按箱推送） =======================

    /**
     * 推送单个箱到 WMS（每次推送必须传入来源库位）
     */
    @Transactional
    public PushBoxResult pushSingleBox(Long inboundId, Integer boxNo, String sourceLocation) {
        MesBoxInbound inbound = inboundMapper.selectById(inboundId);
        if (inbound == null) {
            throw new BusinessException("入库单不存在 id=" + inboundId);
        }

        MesBoxInboundDetail detail = detailMapper.selectOne(
                new LambdaQueryWrapper<MesBoxInboundDetail>()
                        .eq(MesBoxInboundDetail::getInboundId, inboundId)
                        .eq(MesBoxInboundDetail::getBoxNo, boxNo));

        if (detail == null) {
            throw new BusinessException("未找到第 " + boxNo + " 箱");
        }
        if (detail.getBoxCode() == null || detail.getBoxCode().isBlank()) {
            throw new BusinessException("第 " + boxNo + " 箱尚未绑定料箱");
        }
        if (detail.getPushed() != null && detail.getPushed() == 1) {
            throw new BusinessException("第 " + boxNo + " 箱已推送过");
        }

        // 调推送逻辑（每次推送都用前端传入的库位码）
        return doPushBoxes(inbound, Collections.singletonList(detail), sourceLocation);
    }

    /**
     * 批量推送已绑定未推送的箱（每次推送必须传入来源库位）
     */
    @Transactional
    public PushBoxResult pushBoundBoxes(Long inboundId, String sourceLocation) {
        MesBoxInbound inbound = inboundMapper.selectById(inboundId);
        if (inbound == null) {
            throw new BusinessException("入库单不存在 id=" + inboundId);
        }

        List<MesBoxInboundDetail> details = detailMapper.selectList(
                new LambdaQueryWrapper<MesBoxInboundDetail>()
                        .eq(MesBoxInboundDetail::getInboundId, inboundId)
                        .isNotNull(MesBoxInboundDetail::getBoxCode)
                        .ne(MesBoxInboundDetail::getBoxCode, "")
                        .ne(MesBoxInboundDetail::getPushed, 1)
                        .orderByAsc(MesBoxInboundDetail::getBoxNo));

        if (details == null || details.isEmpty()) {
            throw new BusinessException("没有已绑定且未推送的箱");
        }

        return doPushBoxes(inbound, details, sourceLocation);
    }

    /**
     * 实际推送逻辑（多个箱共用同一 WMS 请求，每个箱也可单独推）
     * sourceLocation 由前端每次推送时传入，不再读单头上的缓存值
     */
    private PushBoxResult doPushBoxes(MesBoxInbound inbound, List<MesBoxInboundDetail> details, String sourceLocation) {
        if (sourceLocation == null || sourceLocation.isBlank()) {
            throw new BusinessException("来源库位为空，无法推送 WMS");
        }

        // 查 PRD_MO 分录 → materialCode → entrySeq 映射，用作 WMS OrderLineNo
        Map<String, String> entryMap = queryMoEntryMap(inbound.getProductionNo());

        // 组装 WMS Data —— 按箱推送：一次请求只推一个箱的 Items
        // 但如果一次推多个箱，就把多个箱的 Items 放在同一个 Data 里，BoxCode 取第一个
        String boxCode = details.get(0).getBoxCode();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ProductionOrderNo", inbound.getProductionNo());
        data.put("OrderTotalQty", inbound.getOrderTotalQty());
        data.put("BoxCode", boxCode);
        data.put("SourceLocationCode", sourceLocation);

        List<Map<String, Object>> items = new ArrayList<>();
        for (MesBoxInboundDetail d : details) {
            Map<String, Object> item = new LinkedHashMap<>();
            // OrderLineNo 必须是金蝶 PRD_MO 分录内码（FEntity_FEntryId），不允许用箱号兜底
            String orderLineNo = entryMap.get(d.getMaterialCode());
            if (orderLineNo == null || orderLineNo.isBlank()) {
                throw new BusinessException(
                    "金蝶 PRD_MO 中未找到物料 " + d.getMaterialCode() + " 的分录内码(FEntity_FEntryId)，无法推送 WMS。" +
                    "生产订单号=" + inbound.getProductionNo());
            }
            item.put("OrderLineNo", orderLineNo);
            item.put("Barcode", d.getBarcode());
            item.put("MaterialCode", d.getMaterialCode());
            item.put("MaterialName", d.getMaterialName());
            item.put("GoodQty", d.getGoodQty());
            item.put("UnitCode", d.getUnitCode());
            item.put("BatchCode", d.getBatchCode());
            item.put("PlanTrackingNo", d.getPlanTrackingNo());
            item.put("ProductionDate", d.getProductionDate() != null ?
                    d.getProductionDate().format(DateTimeFormatter.ISO_LOCAL_DATE) : null);
            items.add(item);
        }
        data.put("Items", items);

        try {
            String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(data);
            log.info("[按箱入库] ====== 推送 WMS BoxInbound JSON ({}箱) ======\n{}", details.size(), json);
        } catch (Exception ignored) {}

        // 推 WMS
        RuntimeException pushError = null;
        String finalMessage;
        String finalWmsTaskNo = null;

        try {
            WmsPickingSendResponse resp = wmsService.sendBindBox(data);
            finalMessage = resp.getMessage();
            if (resp.getData() != null) {
                finalWmsTaskNo = resp.getData().getWmsTaskNo();
            }
            log.info("[按箱入库] 推送 WMS 成功 inboundId={}, boxNos={}, wmsTaskNo={}",
                    inbound.getId(), details.stream().map(d -> String.valueOf(d.getBoxNo())).collect(Collectors.joining(",")), finalWmsTaskNo);
        } catch (RuntimeException ex) {
            pushError = ex;
            finalMessage = ex.getMessage();
            log.error("[按箱入库] 推送 WMS 失败 inboundId={}: {}", inbound.getId(), ex.getMessage());
        }

        // 先把 sourceLocation 存到每条 detail（无论推送成败，下次重推不用重扫）
        LocalDateTime now = LocalDateTime.now();
        for (MesBoxInboundDetail d : details) {
            d.setSourceLocation(sourceLocation);
            d.setUpdateTime(now);
            detailMapper.updateById(d);
        }

        // 标记明细已推送
        if (pushError == null) {
            for (MesBoxInboundDetail d : details) {
                d.setPushed(1);
                d.setUpdateTime(now);
                detailMapper.updateById(d);
            }
        }

        // 更新单头状态
        updatePushStatus(inbound.getId());

        if (pushError != null) {
            throw new BusinessException("WMS 推送失败: " + finalMessage);
        }

        PushBoxResult result = new PushBoxResult();
        result.pushedCount = details.size();
        result.wmsTaskNo = finalWmsTaskNo;
        result.message = finalMessage;
        return result;
    }

    /** 根据明细推送情况更新单头状态 */
    private void updatePushStatus(Long inboundId) {
        MesBoxInbound inbound = inboundMapper.selectById(inboundId);
        if (inbound == null) return;

        Long total = detailMapper.selectCount(
                new LambdaQueryWrapper<MesBoxInboundDetail>()
                        .eq(MesBoxInboundDetail::getInboundId, inboundId));
        Long pushed = detailMapper.selectCount(
                new LambdaQueryWrapper<MesBoxInboundDetail>()
                        .eq(MesBoxInboundDetail::getInboundId, inboundId)
                        .eq(MesBoxInboundDetail::getPushed, 1));

        if (pushed != null && pushed == total) {
            inbound.setStatus("pushed");
        } else if (pushed != null && pushed > 0) {
            inbound.setStatus("binding");
        }
        inbound.setUpdateTime(LocalDateTime.now());
        inboundMapper.updateById(inbound);
    }

    /** 推送结果 */
    public static class PushBoxResult {
        public int pushedCount;
        public String wmsTaskNo;
        public String message;
    }

    // ======================= 5. 查询 =======================

    /** 分页查询入库单列表 */
    public Page<MesBoxInbound> page(int pageNum, int pageSize, String status, String keyword) {
        LocalDateTime weekAgo = LocalDateTime.now().minusDays(30);
        LambdaQueryWrapper<MesBoxInbound> wrapper = new LambdaQueryWrapper<MesBoxInbound>()
                .eq(status != null && !status.isBlank(), MesBoxInbound::getStatus, status)
                .ge(MesBoxInbound::getCreateTime, weekAgo)
                .orderByDesc(MesBoxInbound::getCreateTime);

        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w
                    .like(MesBoxInbound::getBillNo, kw)
                    .or().like(MesBoxInbound::getProductionNo, kw)
                    .or().like(MesBoxInbound::getProductCode, kw));
        }

        Page<MesBoxInbound> page = inboundMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        // 批量填充明细
        if (page.getRecords() != null && !page.getRecords().isEmpty()) {
            List<Long> ids = page.getRecords().stream().map(MesBoxInbound::getId).collect(Collectors.toList());
            List<MesBoxInboundDetail> all = detailMapper.selectList(
                    new LambdaQueryWrapper<MesBoxInboundDetail>()
                            .in(MesBoxInboundDetail::getInboundId, ids)
                            .orderByAsc(MesBoxInboundDetail::getBoxNo));
            Map<Long, List<MesBoxInboundDetail>> grouped = all.stream()
                    .collect(Collectors.groupingBy(MesBoxInboundDetail::getInboundId));
            page.getRecords().forEach(h -> h.setDetails(grouped.getOrDefault(h.getId(), new ArrayList<>())));
        }
        return page;
    }

    /** 查单条入库单（带明细） */
    public MesBoxInbound getById(Long id) {
        MesBoxInbound inbound = inboundMapper.selectById(id);
        if (inbound != null) {
            List<MesBoxInboundDetail> details = detailMapper.selectList(
                    new LambdaQueryWrapper<MesBoxInboundDetail>()
                            .eq(MesBoxInboundDetail::getInboundId, id)
                            .orderByAsc(MesBoxInboundDetail::getBoxNo));
            inbound.setDetails(details);
        }
        return inbound;
    }

    /** 查指定入库单的明细列表 */
    public List<MesBoxInboundDetail> listDetails(Long inboundId) {
        return detailMapper.selectList(
                new LambdaQueryWrapper<MesBoxInboundDetail>()
                        .eq(MesBoxInboundDetail::getInboundId, inboundId)
                        .orderByAsc(MesBoxInboundDetail::getBoxNo));
    }

    /** 解绑料箱（扫错了解绑，已推送的箱不允许解绑） */
    @Transactional
    public MesBoxInboundDetail unbindBox(Long inboundId, Integer boxNo) {
        MesBoxInboundDetail detail = detailMapper.selectOne(
                new LambdaQueryWrapper<MesBoxInboundDetail>()
                        .eq(MesBoxInboundDetail::getInboundId, inboundId)
                        .eq(MesBoxInboundDetail::getBoxNo, boxNo));
        if (detail == null) {
            throw new BusinessException("未找到装箱明细 boxNo=" + boxNo);
        }
        if (detail.getPushed() != null && detail.getPushed() == 1) {
            throw new BusinessException("该箱已推送 WMS，不允许解绑");
        }
        if (detail.getBoxCode() == null || detail.getBoxCode().isBlank()) {
            throw new BusinessException("该箱尚未绑定料箱编码");
        }

        // 用原生 SQL 显式 SET NULL，规避：
        // 1. MyBatis-Plus updateById 默认 NOT_NULL 策略跳过 null 字段
        // 2. mssql-jdbc 对 LocalDateTime null 当 varbinary 发送导致 datetime2 隐式转换失败
        detailMapper.unbindBoxCode(detail.getId(), LocalDateTime.now());

        // 重算 boundCount（同时排除 null 和空字符串，兼容历史脏数据）
        long boundCount = detailMapper.selectCount(
                new LambdaQueryWrapper<MesBoxInboundDetail>()
                        .eq(MesBoxInboundDetail::getInboundId, inboundId)
                        .isNotNull(MesBoxInboundDetail::getBoxCode)
                        .ne(MesBoxInboundDetail::getBoxCode, ""));
        MesBoxInbound head = inboundMapper.selectById(inboundId);
        if (head != null) {
            head.setBoundCount((int) boundCount);
            head.setUpdateTime(LocalDateTime.now());
            inboundMapper.updateById(head);
        }

        log.info("[按箱入库] 解绑 inboundId={}, boxNo={}, 原boxCode已清空", inboundId, boxNo);
        return detail;
    }

    // ======================= 工具 =======================

    /** 生成入库单号: MES-BI-yyyyMMddHHmmss-4位随机 */
    private String generateBillNo() {
        String now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 4).toUpperCase();
        return "MES-BI-" + now + "-" + suffix;
    }

    private BigDecimal safe(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }
}
