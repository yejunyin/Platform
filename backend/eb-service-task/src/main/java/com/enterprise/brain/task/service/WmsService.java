package com.enterprise.brain.task.service;

import com.enterprise.brain.task.config.MaterialProperties;
import com.enterprise.brain.task.entity.DbMaterialCall;
import com.enterprise.brain.task.wms.dto.WmsPickingSendResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * WMS 对接服务（M7 出库申请 + ProductionPicking 生产领料申请）
 */
@Service
@Slf4j
public class WmsService {

    @Resource
    private MaterialProperties materialProperties;

    @Resource
    private ObjectMapper objectMapper;

    private volatile RestTemplate wmsRestTemplate;

    // ==================== ProductionOrderIn 绑箱入库 ====================

    /**
     * 发送生产订单逐箱绑箱入库到 WMS
     * 接口: POST {baseUrl}/prod-api/api/upperSystem/productionOrderIn/bindBox
     *
     * @param bodyData 业务层已组装好的 Data 对象
     * @return WMS 响应；按 Success / Code 判断成功
     */
    public WmsPickingSendResponse sendBindBox(Map<String, Object> bodyData) {
        MaterialProperties.Wms wms = materialProperties.getWms();
        String url = wms.getBaseUrl() + wms.getBindBoxPath();

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("RequestId", UUID.randomUUID().toString());
        envelope.put("RequestTime", OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        envelope.put("SourceSystem", "MES");
        envelope.put("TargetSystem", "WMS");
        envelope.put("Data", bodyData);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(envelope, headers);

        log.info("[WMS] ProductionOrderIn bindBox 请求 url={} body={}", url, envelope);

        try {
            ResponseEntity<String> response = getRestTemplate().exchange(url, HttpMethod.POST, entity, String.class);
            String responseBody = response.getBody();
            String pretty;
            try {
                JsonNode node = objectMapper.readTree(responseBody);
                pretty = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(node);
            } catch (Exception ignore) {
                pretty = responseBody;
            }
            log.info("[WMS] ProductionOrderIn bindBox 响应:\n{}", pretty);

            return parseWmsResponse(responseBody, "WMS 绑箱入库失败");
        } catch (HttpClientErrorException e) {
            String wmsDetail = extractWmsMessage(e.getResponseBodyAsString());
            String msg = wmsDetail != null ? wmsDetail :
                    String.format("HTTP %d %s", e.getStatusCode().value(), e.getStatusText());
            log.error("[WMS] ProductionOrderIn bindBox HTTP 错误: {}", msg);
            throw new RuntimeException("WMS 绑箱入库失败: " + msg);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("WMS ProductionOrderIn bindBox 调用异常: " + e.getMessage(), e);
        }
    }

    /** 通用 WMS 响应解析 —— 兼容 Success 和 code 两种格式 */
    private WmsPickingSendResponse parseWmsResponse(String responseBody, String errorPrefix) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            // 格式 A: {"Success": true/false, "Message": "...", "Data": {...}}
            if (root.has("Success")) {
                WmsPickingSendResponse resp = objectMapper.readValue(responseBody, WmsPickingSendResponse.class);
                if (resp.getSuccess() == null || !resp.getSuccess()) {
                    throw new RuntimeException(errorPrefix + ": " + resp.getMessage());
                }
                return resp;
            }
            // 格式 B: {"code": 0, "msg": "...", "data": {...}}
            JsonNode codeNode = root.path("code");
            if (!codeNode.isMissingNode()) {
                int code = codeNode.asInt(-1);
                if (code != 0) {
                    String msg = root.path("msg").asText(root.path("message").asText("未知错误"));
                    throw new RuntimeException(errorPrefix + ": " + msg);
                }
                WmsPickingSendResponse resp = new WmsPickingSendResponse();
                resp.setSuccess(true);
                resp.setMessage(root.path("msg").asText(""));
                return resp;
            }
            // 兜底：解析不了结构，就按成功处理（让调用方自己决定）
            WmsPickingSendResponse resp = new WmsPickingSendResponse();
            resp.setSuccess(true);
            resp.setMessage(responseBody);
            return resp;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException(errorPrefix + ": 响应解析失败 - " + e.getMessage(), e);
        }
    }

    // ==================== ProductionPicking 生产领料申请 ====================

    /**
     * 发送生产领料申请（ProductionPicking）到 WMS
     *
     * @param bodyData  业务层已组装好的 Data 对象（含 BillCode, ProductionNo, Entries 等）
     * @param lineCode  生产线编码（用于日志）
     * @return WMS 响应；Success=false 或 HTTP 非 2xx 抛 RuntimeException
     */
    public WmsPickingSendResponse sendProductionPicking(Map<String, Object> bodyData, String lineCode) {
        MaterialProperties.Wms wms = materialProperties.getWms();
        String url = wms.getBaseUrl() + wms.getPickingPath();

        // 外层信封
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("RequestId", UUID.randomUUID().toString());
        envelope.put("RequestTime", OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        envelope.put("SourceSystem", "MES");
        envelope.put("TargetSystem", "WMS");
        envelope.put("Data", bodyData);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(envelope, headers);

        log.info("[WMS] ProductionPicking 请求 lineCode={} url={} body={}", lineCode, url, envelope);

        try {
            ResponseEntity<String> response = getRestTemplate().exchange(url, HttpMethod.POST, entity, String.class);
            String responseBody = response.getBody();
            String pretty;
            try {
                JsonNode node = objectMapper.readTree(responseBody);
                pretty = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(node);
            } catch (Exception ignore) {
                pretty = responseBody;
            }
            log.info("[WMS] ProductionPicking 响应:\n{}", pretty);

            WmsPickingSendResponse resp = objectMapper.readValue(responseBody, WmsPickingSendResponse.class);

            if (resp.getSuccess() == null || !resp.getSuccess()) {
                throw new RuntimeException("WMS 领料申请失败: " + resp.getMessage());
            }
            return resp;
        } catch (HttpClientErrorException e) {
            // HTTP 4xx 错误（如 409 Conflict），尝试从 response body 解析 WMS 详细错误消息
            String wmsDetail = extractWmsMessage(e.getResponseBodyAsString());
            String msg = wmsDetail != null
                    ? wmsDetail
                    : String.format("HTTP %d %s", e.getStatusCode().value(), e.getStatusText());
            log.error("[WMS] ProductionPicking HTTP 错误: {}", msg);
            throw new RuntimeException("WMS 领料申请失败: " + msg);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("WMS ProductionPicking 调用异常: " + e.getMessage(), e);
        }
    }

    // ==================== M7 出库申请（原有） ====================

    public static class OutboundItem {
        private final String materialCode;
        private final String batchNo;
        private final String locationCode;
        private final java.math.BigDecimal qty;

        public OutboundItem(String materialCode, String batchNo, String locationCode, java.math.BigDecimal qty) {
            this.materialCode = materialCode;
            this.batchNo = batchNo;
            this.locationCode = locationCode;
            this.qty = qty;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("materialCode", materialCode);
            m.put("batchNo", batchNo);
            m.put("locationCode", locationCode);
            m.put("qty", qty);
            return m;
        }
    }

    public String applyOutbound(String sourceOrderNo, String erpOrderNo, String warehouse,
                                List<OutboundItem> items) {
        MaterialProperties.Wms wms = materialProperties.getWms();
        if (!wms.isEnabled()) {
            log.info("[WMS] 未启用WMS对接，跳过出库申请 sourceOrderNo={}", sourceOrderNo);
            return null;
        }

        String url = wms.getBaseUrl() + wms.getOutboundPath();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sourceOrderNo", sourceOrderNo);
        body.put("erpOrderNo", erpOrderNo);
        body.put("warehouse", warehouse);
        List<Map<String, Object>> itemList = new ArrayList<>();
        for (OutboundItem item : items) itemList.add(item.toMap());
        body.put("items", itemList);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);

        try {
            ResponseEntity<String> response = getRestTemplate().exchange(url, HttpMethod.POST, entity, String.class);
            String responseBody = response.getBody();
            log.info("[WMS] 出库申请响应: {}", responseBody);

            JsonNode root = objectMapper.readTree(responseBody);
            int code = root.path("code").asInt(-1);
            if (code != 0) {
                throw new RuntimeException("WMS出库申请失败: " +
                        (root.has("msg") ? root.get("msg").asText() : responseBody));
            }
            String wmsOrderNo = root.path("data").path("wmsOrderNo").asText(null);
            if (wmsOrderNo == null || wmsOrderNo.isEmpty()) {
                throw new RuntimeException("WMS出库申请响应缺少wmsOrderNo: " + responseBody);
            }
            return wmsOrderNo;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("WMS出库申请调用异常: " + e.getMessage(), e);
        }
    }

    private RestTemplate getRestTemplate() {
        if (wmsRestTemplate == null) {
            synchronized (this) {
                if (wmsRestTemplate == null) {
                    MaterialProperties.Wms wms = materialProperties.getWms();
                    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
                    factory.setConnectTimeout(wms.getConnectTimeoutMs());
                    factory.setReadTimeout(wms.getReadTimeoutMs());
                    wmsRestTemplate = new RestTemplate(factory);
                }
            }
        }
        return wmsRestTemplate;
    }

    // ==================== PRD_FeedMtrl 生产补料单（金蝶格式）推 WMS ====================

    /**
     * 推送金蝶 PRD_FeedMtrl（生产补料单）JSON 给 WMS。
     * <p>触发条件：call 对应的退料单+补料单已在金蝶生成完成后（audit 通过），
     * 且 only 包含 stockOrg=102 的批次。
     * JSON 格式严格对齐金蝶 Save 接口 envelope，WMS 侧按该结构消费。</p>
     *
     * @param call        已审核通过的补退料申请单（需已写 erpOrderNo 退料单号）
     * @param feedEntries 已组装好的补料单分录（FeedOrderEntry）
     * @param moEntryMap  生产订单 → MoEntryDetail（反查 FParentMaterialId / 车间等）
     * @param ppbomMap    moBillNo+materialCode → PpbomRow（反查 FMTONO / 单位等；兜底用）
     * @param ppbomEntryMap moBillNo+materialCode → PpbomEntryDetail（反查 FPPBomEntryId 等）
     */
    public void pushFeedMtrl(DbMaterialCall call,
                             List<? extends KingdeeService.FeedOrderEntry> feedEntries,
                             Map<String, KingdeeService.MoEntryDetail> moEntryMap,
                             Map<String, KingdeeService.PpbomRow> ppbomMap,
                             Map<String, KingdeeService.PpbomEntryDetail> ppbomEntryMap) {
        MaterialProperties.Wms wms = materialProperties.getWms();
        String url = wms.getBaseUrl() + wms.getFeedPushPath();

        // ===== 单头 =====
        Map<String, Object> model = new LinkedHashMap<>();
        model.put("FID", 0);
        model.put("FBillType", Map.of("FNUMBER", "SCBLD01_SYS"));
        model.put("FDate", java.time.LocalDate.now().atStartOfDay()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));

        // 从分录反推 stockOrg/prdOrg/workshop（取第一个批次即可）
        String stockOrg = "102";
        String prdOrg = "102";
        String workshop = null;
        if (!feedEntries.isEmpty()) {
            KingdeeService.FeedOrderEntry first = feedEntries.get(0);
            workshop = first.getWorkshopNumber();
            KingdeeService.MoEntryDetail mo = moEntryMap.get(first.getMoBillNo());
            if (mo != null && mo.getPrdOrgNumber() != null) prdOrg = mo.getPrdOrgNumber();
        }
        model.put("FStockOrgId", Map.of("FNumber", stockOrg));
        model.put("FPrdOrgId", Map.of("FNumber", prdOrg));
        model.put("FReturnBillNo", call.getErpOrderNo() == null ? "" : call.getErpOrderNo());
        if (workshop != null) {
            model.put("FWorkShopId", Map.of("FNumber", workshop));
        }
        model.put("FOwnerTypeId0", "BD_OwnerOrg");
        model.put("FCurrId", Map.of("FNumber", "PRE001"));
        model.put("FIsCrossTrade", false);
        model.put("FVmiBusiness", false);
        model.put("FIsOwnerTInclOrg", false);

        // 产线编码：自定义辅助核算 F_hll_Assistant1（单头），从上一层组装好的 feedEntries 里取第一个非空 lineCode
        String firstLineCode = "";
        for (KingdeeService.FeedOrderEntry e : feedEntries) {
            if (e.getLineCode() != null && !e.getLineCode().isEmpty()) { firstLineCode = e.getLineCode(); break; }
        }
        model.put("lineCode", firstLineCode);

        // ===== 分录 =====
        List<Map<String, Object>> entities = new ArrayList<>();
        for (KingdeeService.FeedOrderEntry e : feedEntries) {
            Map<String, Object> ent = new LinkedHashMap<>();
            KingdeeService.MoEntryDetail mo = moEntryMap.get(e.getMoBillNo());
            KingdeeService.PpbomRow ppbom = ppbomMap.get(ppbomKey(e.getMoBillNo(), e.getMaterialNumber()));
            KingdeeService.PpbomEntryDetail ppbomEntry = ppbomEntryMap.get(ppbomKey(e.getMoBillNo(), e.getMaterialNumber()));

            // FParentMaterialId（产品物料）
            if (mo != null && mo.getProductMaterialNumber() != null) {
                ent.put("FParentMaterialId", Map.of("FNumber", mo.getProductMaterialNumber()));
            }
            ent.put("FConsome", "0");
            ent.put("FReserveType", "3");
            BigDecimal qty = e.getQty() == null ? BigDecimal.ZERO : e.getQty();
            ent.put("FBaseStockActualQty", qty);
            ent.put("FMaterialId", Map.of("FNumber", e.getMaterialNumber()));
            ent.put("FUnitID", Map.of("FNumber", nvl(e.getUnitNumber(), "zhi1")));
            ent.put("FAppQty", qty);
            ent.put("FActualQty", qty);
            ent.put("FEntryVmiBusiness", false);
            ent.put("FScrapQty", BigDecimal.ZERO);
            ent.put("FOptQueue", "0");
            ent.put("FStockId", Map.of("FNumber", nvl(e.getStockNumber(), "")));
            ent.put("FOptPlanBillId", 0);
            ent.put("FOptDetailId", 0);
            ent.put("FTransRetId", nvlLong(e.getReturnBillFid()));
            ent.put("FTransRetEntryId", nvlLong(e.getReturnEntryId()));
            ent.put("FTransRetEntrySeq", nvlInt(e.getReturnEntrySeq()));
            ent.put("FFeedReasonId", Map.of("FNumber", "BLYY01_SYS"));
            ent.put("FIsOverLegalOrg", false);
            ent.put("FCheckReturnMtrl", false);
            ent.put("FEntrtyDescription", "");
            ent.put("FStockStatusId", Map.of("FNumber", "KCZT01_SYS"));
            ent.put("FMtoNo", nvl(e.getMtoNo(), ""));
            ent.put("FMoBillNo", e.getMoBillNo());
            ent.put("FMoEntryId", nvlLong(e.getMoEntryId()));
            ent.put("FPPBomEntryId", nvlLong(ppbomEntry == null ? null : ppbomEntry.getEntryId()));
            ent.put("FOperId", nvlLong(e.getOperId()));
            ent.put("FOwnerTypeId", "BD_OwnerOrg");
            ent.put("FStockAppQty", qty);
            ent.put("FStockActualQty", qty);
            ent.put("FSecActualQty", BigDecimal.ZERO);
            ent.put("FMoId", nvlLong(e.getMoId()));
            ent.put("FMoEntrySeq", nvlInt(e.getMoEntrySeq()));
            ent.put("FBaseAppQty", qty);
            ent.put("FStockScrapQty", BigDecimal.ZERO);
            ent.put("FSecScrapQty", BigDecimal.ZERO);
            ent.put("FBaseScrapQty", BigDecimal.ZERO);
            ent.put("FPPBomBillNo", nvl(ppbomEntry == null ? null : ppbomEntry.getPpbomBillNo(), ""));
            ent.put("FBaseUnitId", Map.of("FNumber", nvl(e.getUnitNumber(), "zhi1")));
            ent.put("FStockUnitId", Map.of("FNumber", nvl(e.getUnitNumber(), "zhi1")));
            ent.put("FEntryWorkShopId", Map.of("FNumber", nvl(e.getWorkshopNumber(), "")));
            ent.put("FBaseActualQty", qty);
            ent.put("FKeeperTypeId", "BD_KeeperOrg");
            ent.put("FKeeperId", Map.of("FNumber", prdOrg));
            ent.put("FOwnerId", Map.of("FNumber", prdOrg));
            ent.put("FEntrySrcInterId", nvlLong(ppbomEntry == null ? null : ppbomEntry.getPpbomId()));
            ent.put("FEntrySrcBillType", "PRD_PPBOM");
            ent.put("FEntrySrcEnteryId", nvlLong(ppbomEntry == null ? null : ppbomEntry.getEntryId()));
            ent.put("FEntrySrcBillNo", nvl(ppbomEntry == null ? null : ppbomEntry.getPpbomBillNo(), ""));
            ent.put("FPrice", BigDecimal.ZERO);
            ent.put("FAmount", BigDecimal.ZERO);
            ent.put("FParentOwnerTypeId", "BD_OwnerOrg");
            ent.put("FParentOwnerId", Map.of("FNumber", prdOrg));
            ent.put("FEntrySrcEntrySeq", nvlInt(ppbomEntry == null ? null : ppbomEntry.getEntrySeq()));
            ent.put("FSrcBizInterId", 0);
            ent.put("FSrcBizEntryId", 0);
            ent.put("FSrcBizEntrySeq", 0);

            // FEntity_Link（上查关联 PRD_PPBOM2FeedMtrl）
            Map<String, Object> link = new LinkedHashMap<>();
            link.put("FEntity_Link_FRuleId", "PRD_PPBOM2FeedMtrl");
            link.put("FEntity_Link_FSTableName", "T_PRD_PPBOMENTRY");
            link.put("FEntity_Link_FSBillId", nvlLong(ppbomEntry == null ? null : ppbomEntry.getPpbomId()));
            link.put("FEntity_Link_FSId", nvlLong(ppbomEntry == null ? null : ppbomEntry.getEntryId()));
            link.put("FEntity_Link_FBaseActualQtyOld", 0);
            link.put("FEntity_Link_FBaseActualQty", qty);
            ent.put("FEntity_Link", List.of(link));

            entities.add(ent);
        }
        model.put("FEntity", entities);

        // ===== 外层 envelope =====
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("NeedUpDateFields", List.of());
        data.put("NeedReturnFields", List.of());
        data.put("IsDeleteEntry", "true");
        data.put("SubSystemId", "");
        data.put("IsVerifyBaseDataField", "false");
        data.put("IsEntryBatchFill", "true");
        data.put("ValidateFlag", "true");
        data.put("NumberSearch", "true");
        data.put("IsAutoAdjustField", "true");
        data.put("InterationFlags", "");
        data.put("IgnoreInterationFlag", "");
        data.put("IsControlPrecision", "false");
        data.put("ValidateRepeatJson", "true");
        data.put("Model", model);

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("formid", "PRD_FeedMtrl");
        envelope.put("data", data);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(envelope, headers);

        log.info("[WMS] PRD_FeedMtrl 推送申请={} retBillNo={} 分录数={} url={}",
                call.getCallNo(), call.getErpOrderNo(), entities.size(), url);

        try {
            ResponseEntity<String> response = getRestTemplate().exchange(url, HttpMethod.POST, entity, String.class);
            String rawBody = response.getBody();
            String pretty;
            try {
                JsonNode node = objectMapper.readTree(rawBody);
                pretty = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(node);
            } catch (Exception ignore) {
                pretty = rawBody;
            }
            log.info("[WMS] PRD_FeedMtrl 响应:\n{}", pretty);
        } catch (HttpStatusCodeException e) {
            // HTTP 4xx/5xx 错误（如 409 Conflict），从 response body 提取并解码中文错误消息
            String wmsDetail = extractWmsMessage(e.getResponseBodyAsString());
            String msg = wmsDetail != null
                    ? wmsDetail
                    : String.format("HTTP %d %s", e.getStatusCode().value(), e.getStatusText());
            log.error("[WMS] PRD_FeedMtrl 推送 HTTP 错误: {}", msg);
            throw new RuntimeException("WMS PRD_FeedMtrl 推送失败: " + msg);
        } catch (RuntimeException e) {
            log.error("[WMS] PRD_FeedMtrl 推送异常（忽略，不影响主流程）: {}", e.getMessage(), e);
            throw e;
        }
    }

    /** 复用 MaterialReturnServiceImpl 里的 ppbomKey 逻辑 */
    private static String ppbomKey(String moBillNo, String materialCode) {
        return moBillNo + "|" + materialCode;
    }

    private static String nvl(String s, String d) { return s == null || s.isEmpty() ? d : s; }
    private static Long nvlLong(Long v) { return v == null ? 0L : v; }
    private static Integer nvlInt(Integer v) { return v == null ? 0 : v; }

    /**
     * 从 WMS HTTP 错误响应 body 中提取 Message 字段。
     * WMS 返回格式如: {"Code":409,"Success":false,"Message":"物料 xxx 不存在...","Data":{...}}
     */
    private String extractWmsMessage(String body) {
        if (body == null || body.isBlank()) return null;
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode msgNode = root.path("Message");
            if (msgNode.isTextual() && !msgNode.asText().isBlank()) {
                return msgNode.asText();
            }
        } catch (Exception ignored) {}
        return body;  // 解析不了就原样返回 body 内容
    }
}
