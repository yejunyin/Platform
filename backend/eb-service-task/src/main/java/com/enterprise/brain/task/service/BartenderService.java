package com.enterprise.brain.task.service;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * BarTender Integration API 公共调用层
 *
 * 职责：
 *   1. BTXML 脚本组装（Print + PrintSetup + Format + RecordSet + TextData/CDATA）
 *   2. HTTP POST 到 Bartender Integration URL（UTF-8 强制 byte[] 解码）
 *   3. 解析响应，统一判定业务成功/失败
 *
 * 业务方（退料单、按箱入库……）只需要：
 *   - 自己拼 CSV 表头 + 每行数据
 *   - 调 submit(jobName, printer, format, copies, csv) 一行完成
 */
@Slf4j
@Service
public class BartenderService {

    @Resource
    private RestTemplate restTemplate;

    /**
     * 提交一条 BTXML 打印任务到 BarTender Integration API
     *
     * @param url       Bartender Integration URL，如 http://192.168.1.236/Integration/数据库/Execute
     * @param jobName   BarTender 打印任务名（模板名/单号等可读标识）
     * @param printer   打印机名称（BarTender 内配置的打印机名）
     * @param format    模板 .btw 文件完整路径
     * @param copies    每次打印份数
     * @param csv       TextData 内容：必须是 CSV 字符串，首行为列名
     * @param logTag    日志标识（业务模块名，方便追踪）
     * @return PrintResult 统一返回 DTO
     */
    public PrintResult submit(String url, String jobName, String printer,
                              String format, int copies, String csv, String logTag) {
        if (url == null || url.isBlank()) {
            return new PrintResult(false, "Bartender URL 未配置", null);
        }
        if (printer == null || printer.isBlank()) {
            return new PrintResult(false, "打印机名称未配置", null);
        }
        if (format == null || format.isBlank()) {
            return new PrintResult(false, "BarTender 模板路径未配置", null);
        }

        String xml = buildXml(jobName, printer, format, copies, csv);
        log.info("[{}] 提交 BarTender: jobName={}, url={}, printer={}, format={}",
                logTag, jobName, url, printer, format);
        log.debug("[{}] BTXML:\n{}", logTag, xml);

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(new MediaType("application", "xml", StandardCharsets.UTF_8));
            headers.setAccept(List.of(new MediaType("application", "xml", StandardCharsets.UTF_8)));
            HttpEntity<String> entity = new HttpEntity<>(xml, headers);

            // 用 byte[] 绕开 StringHttpMessageConverter 对 charset 的猜测：
            // Spring 默认按 Content-Type charset 解，Bartender Integration 返回的 XML 头里
            // 要么没 charset 要么不是 UTF-8，会导致中文乱码；这里强制 UTF-8 解原始字节
            ResponseEntity<byte[]> resp = restTemplate.exchange(
                    url, HttpMethod.POST, entity, byte[].class);
            String body = resp.getBody() == null ? ""
                    : new String(resp.getBody(), StandardCharsets.UTF_8);

            log.info("[{}] Bartender 响应 jobName={}, httpStatus={}",
                    logTag, jobName, resp.getStatusCode());
            log.debug("[{}] Bartender body: {}", logTag, body);

            return parseResponse(body);
        } catch (Exception e) {
            log.error("[{}] Bartender 调用异常 jobName={}: {}", logTag, jobName, e.getMessage(), e);
            return new PrintResult(false, "打印机接口异常: " + e.getMessage(), null);
        }
    }

    // ======================= BTXML 构造 =======================

    private String buildXml(String jobName, String printer, String format, int copies, String csv) {
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        xml.append("<XMLScript Version=\"2.0\">\n");
        xml.append("  <Command>\n");
        xml.append("    <Print JobName=\"").append(escapeAttr(jobName))
                .append("\" SaveAfterPrintCondition=\"IfSerialized\">\n");
        xml.append("      <PrintSetup>\n");
        xml.append("        <IdenticalCopiesOfLabel>").append(copies).append("</IdenticalCopiesOfLabel>\n");
        xml.append("        <Printer>").append(escapeText(printer)).append("</Printer>\n");
        xml.append("      </PrintSetup>\n");
        xml.append("      <Format SaveAtEndOfJob=\"true\">").append(escapeText(format)).append("</Format>\n");
        xml.append("      <RecordSet Type=\"btTextFile\" AddIfNone=\"true\" Name=\"test\">\n");
        xml.append("        <Delimitation>btDelimMixedQuoteAndComma</Delimitation>\n");
        xml.append("        <UseFieldNamesFromFirstRecord>true</UseFieldNamesFromFirstRecord>\n");
        xml.append("        <TextData>\n");
        xml.append("          <![CDATA[\n");
        xml.append(csv);
        xml.append("          ]]>\n");
        xml.append("        </TextData>\n");
        xml.append("      </RecordSet>\n");
        xml.append("    </Print>\n");
        xml.append("  </Command>\n");
        xml.append("</XMLScript>");
        return xml.toString();
    }

    // ======================= 响应解析 =======================

    /**
     * 解析 BarTender Integration API 响应（2022 R8 及以前版本通用）
     *
     * 成功示例:
     *   <Response><Command><Print JobLastStatus="Queued" JobCompleted="true">
     *     <JobStatus Completed="true"><LastStatus>Queued</LastStatus></JobStatus>
     *   </Print></Command></Response>
     *
     * 失败示例 (文本):
     *   Failed to run the '执行 BTXML 脚本' action. Details: BarTender 文档 ... .btw 不存在或无法访问
     * 失败示例 (XML):
     *   <Response>...<Print JobLastStatus="Failed" ...>
     */
    public PrintResult parseResponse(String body) {
        if (body == null || body.isBlank()) {
            return new PrintResult(false, "BarTender 返回空响应", body);
        }
        String bodyTrim = body.trim();

        // 常见失败关键词（中英双语兜底）
        boolean failedByKeyword = bodyTrim.toLowerCase().contains("failed")
                || bodyTrim.contains("失败")
                || bodyTrim.contains("无法访问")
                || bodyTrim.contains("不存在");

        String jobLastStatus = extractAttr(bodyTrim, "Print", "JobLastStatus");

        boolean success;
        String message;
        if (jobLastStatus != null) {
            // 走 XML 结构化判断
            boolean queuedOrSending = "Queued".equalsIgnoreCase(jobLastStatus)
                    || "Sending".equalsIgnoreCase(jobLastStatus)
                    || "Printing".equalsIgnoreCase(jobLastStatus)
                    || "Printed".equalsIgnoreCase(jobLastStatus);
            success = queuedOrSending;
            message = success
                    ? ("打印任务已发送 (JobLastStatus=" + jobLastStatus + ")")
                    : ("BarTender 打印失败: JobLastStatus=" + jobLastStatus);
        } else if (!failedByKeyword) {
            success = true;
            message = "打印任务已发送 (HTTP 200, 无失败关键词)";
        } else {
            success = false;
            int detailsIdx = bodyTrim.indexOf("Details:");
            if (detailsIdx < 0) detailsIdx = bodyTrim.indexOf("详情:");
            message = detailsIdx >= 0
                    ? bodyTrim.substring(Math.min(detailsIdx + 8, bodyTrim.length())).trim()
                    : bodyTrim.length() > 200 ? bodyTrim.substring(0, 200) + "..." : bodyTrim;
        }
        return new PrintResult(success, message, body);
    }

    // ======================= XML 小工具 =======================

    /** 从 XML 字符串里提取某标签某属性值（轻量正则匹配，不引入 XML 解析依赖） */
    private static String extractAttr(String xml, String tag, String attr) {
        Pattern p = Pattern.compile("<" + tag + "\\b[^>]*\\b" + attr + "=\"([^\"]+)\"");
        Matcher m = p.matcher(xml);
        return m.find() ? m.group(1) : null;
    }

    /** 从 XML 字符串里提取标签文本（<Tag>xxx</Tag>） */
    private static String extractTag(String xml, String tag) {
        Pattern p = Pattern.compile("<" + tag + ">([^<]*)</" + tag + ">", Pattern.CASE_INSENSITIVE);
        Matcher m = p.matcher(xml);
        return m.find() ? m.group(1).trim() : null;
    }

    private static String escapeAttr(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    private static String escapeText(String s) {
        return escapeAttr(s);
    }

    // ======================= DTO =======================

    /** BarTender 打印统一返回 DTO */
    public static class PrintResult {
        private final boolean success;
        private final String message;
        private final String rawResponse;

        public PrintResult(boolean success, String message, String rawResponse) {
            this.success = success;
            this.message = message;
            this.rawResponse = rawResponse;
        }

        public boolean isSuccess() { return success; }
        public String getMessage() { return message; }
        public String getRawResponse() { return rawResponse; }

        @Override
        public String toString() {
            return "PrintResult{success=" + success + ", msg='" + message + "'}";
        }
    }
}
