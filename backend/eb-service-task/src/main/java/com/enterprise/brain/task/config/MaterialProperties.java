package com.enterprise.brain.task.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 补退料（生产补料/生产退料）配置
 *
 * 所有配置项都从 application.yml 读取：
 *   material.wms.*   → Wms
 *   material.dingtalk.* → DingTalk
 *   material.print.*  → Print（退料单 + 按箱入库 汇总/明细 标签打印共用）
 */
@Data
@Component
@ConfigurationProperties(prefix = "material")
public class MaterialProperties {

    private Wms wms = new Wms();
    private DingTalk dingTalk = new DingTalk();
    private Print print = new Print();

    /** 补退料允许的生产订单状态（金蝶FStatus，逗号分隔；3下达 4开工） */
    private String allowMoStatus = "2,3,4";

    public Set<String> allowMoStatusSet() {
        return Arrays.stream(allowMoStatus.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }

    /**
     * WMS 出库申请对接配置（M7）
     */
    @Data
    public static class Wms {
        /** 是否启用WMS对接；false时所有仓库视为非WMS仓库 */
        private boolean enabled = false;
        /** WMS base url（生产领料申请 / 出库申请 共用） */
        private String baseUrl = "http://192.168.15.20:8081";
        /** M7 出库申请接口 path */
        private String outboundPath = "/outbound/apply";
        /** 生产领料申请接口 path */
        private String pickingPath = "/prod-api/api/upperSystem/productionMaterial/push";
        /** PRD_FeedMtrl 生产补料单（金蝶格式）推送 WMS 的接口 path */
        private String feedPushPath = "/prod-api/api/upperSystem/prd/feedmtrl/push";
        /** 生产订单逐箱绑箱入库推送 WMS 的接口 path */
        private String bindBoxPath = "/prod-api/api/upperSystem/productionOrderIn/bindBox";
        private int connectTimeoutMs = 5000;
        private int readTimeoutMs = 15000;
        /** 启用WMS管理的仓库编码清单；为空且enabled=true时所有仓库都走WMS */
        private List<String> warehouseCodes = new ArrayList<>();

        /** 判断仓库是否启用WMS */
        public boolean isWmsWarehouse(String stockNumber) {
            if (!enabled) return false;
            if (warehouseCodes == null || warehouseCodes.isEmpty()) return true;
            return stockNumber != null && warehouseCodes.contains(stockNumber);
        }
    }

    /**
     * 钉钉消息推送配置（M8）
     */
    @Data
    public static class DingTalk {
        /** 是否启用；未配置webhook时降级为日志 */
        private boolean enabled = false;
        private String webhook = "";
    }

    /**
     * BarTender 打印配置（退料单 + 按箱入库 汇总/明细 标签打印共用）
     *
     * 从 application.yml 的 material.print.* 段读取。
     * 各业务可通过 boxInboundSummary / boxInboundDetail 独立覆盖 printer / format / copies / jobName。
     */
    @Data
    public static class Print {
        /** 是否启用打印；false 时所有打印接口直接跳过 */
        private boolean enabled = true;
        /** BarTender Integration 接口 URL */
        private String url = "http://192.168.1.236/Integration/数据库/Execute";
        /** 打印机名称（BarTender 内配置的打印机名） */
        private String printer = "TSC TTP-244 Pro金工";
        /** BarTender 标签模板 .btw 文件完整路径 */
        private String format = "C:\\Users\\Administrator\\Desktop\\装配退料\\装配退料模板.btw";
        /** 每次打印份数 */
        private int copies = 1;
        private int connectTimeoutMs = 5000;
        private int readTimeoutMs = 15000;
        /** BarTender JobName（直接传给 XML Print@JobName） */
        private String jobName = "EmployeeList";

        /** 按箱入库「汇总标签」打印机配置（默认复用主配置，可独立覆盖） */
        private Label boxInboundSummary = new Label();
        /** 按箱入库「明细标签」打印机配置（默认复用主配置，可独立覆盖） */
        private Label boxInboundDetail = new Label();

        /** 单项标签打印覆盖配置（复用 Bartender URL，只覆盖打印机/模板/份数/JobName） */
        @Data
        public static class Label {
            /** 是否启用；false 时走主配置 enabled */
            private boolean enabled = true;
            /** 打印机名称；空则复用主 printer */
            private String printer = "";
            /** 模板 .btw 完整路径；空则复用主 format */
            private String format = "";
            /** 份数；0 则复用主 copies */
            private int copies = 0;
            /** BarTender JobName；空则复用主 jobName */
            private String jobName = "EmployeeList";
        }

        /** 取汇总标签生效配置 */
        public Label effectiveBoxInboundSummary() {
            return boxInboundSummary != null ? boxInboundSummary : new Label();
        }
        /** 取明细标签生效配置 */
        public Label effectiveBoxInboundDetail() {
            return boxInboundDetail != null ? boxInboundDetail : new Label();
        }
    }
}
