package com.enterprise.brain.task.po.support;

import com.enterprise.brain.task.po.adapter.kingdee.KingdeeException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 采购下单模块的统一错误信封 —— 必须对齐 Skill 包 client.py 的解析契约。
 * <p>Skill 包期望的失败响应：</p>
 * <pre>
 * {
 *   "error": {
 *     "code":      "ERP_LOGIN_FAILED",
 *     "message":   "金蝶拒绝登录：应用密钥无效",
 *     "userAction": "请 ERP 管理员重新生成 appId/appSecret 并注入环境变量",
 *     "retryable": false,
 *     "details":   {"formId": "KDSServiceError", ...},
 *     "traceId":   "trc-abc123def456"
 *   }
 * }
 * </pre>
 *
 * <p>成功响应可以继续用 Result（有 data 字段），Skill 包自动取 data 字段。</p>
 */
@Slf4j
@RestControllerAdvice(basePackages = "com.enterprise.brain.task.po")
public class PoControllerAdvice {

    // ====================== KingdeeException 家族 ======================

    @ExceptionHandler(KingdeeException.LoginFailed.class)
    public ResponseEntity<Map<String, Object>> handleLoginFailed(KingdeeException.LoginFailed e) {
        return err(HttpStatus.BAD_GATEWAY, "ERP_LOGIN_FAILED", e.getMessage(),
                "登录失败，可能是 appId/appSecret 无效、签名被篡改或 ERP 服务异常；请让 ERP 管理员确认配置。", false);
    }

    @ExceptionHandler(KingdeeException.SessionExpired.class)
    public ResponseEntity<Map<String, Object>> handleSessionExpired(KingdeeException.SessionExpired e) {
        return err(HttpStatus.UNAUTHORIZED, "ERP_SESSION_EXPIRED", e.getMessage(),
                "会话已失效，重新发起即可。", true);
    }

    @ExceptionHandler(KingdeeException.Timeout.class)
    public ResponseEntity<Map<String, Object>> handleTimeout(KingdeeException.Timeout e) {
        if (e.isWrite()) {
            // 写操作超时 = 结果未知，禁止重试（设计文档 §7.2 铁律第 7 条）
            return err(HttpStatus.GATEWAY_TIMEOUT, "UPSTREAM_TIMEOUT", e.getMessage(),
                    "写操作超时意味着结果未知，绝对不能自动重试。"
                            + "请先用 query_trace 脚本或 ERP 反查确认是否已建单。", false);
        }
        return err(HttpStatus.GATEWAY_TIMEOUT, "UPSTREAM_TIMEOUT", e.getMessage(),
                "上游超时，请稍后重试。", true);
    }

    @ExceptionHandler(KingdeeException.ValidationFailed.class)
    public ResponseEntity<Map<String, Object>> handleValidationFailed(KingdeeException.ValidationFailed e) {
        return err(HttpStatus.BAD_REQUEST, "ERP_VALIDATION_FAILED", e.getMessage(),
                "ERP 拒绝了本次操作——可能是主数据问题（物料/供应商/组织不存在）。"
                        + "请按错误提示修复后重试。", false);
    }

    @ExceptionHandler(KingdeeException.SaveFailed.class)
    public ResponseEntity<Map<String, Object>> handleSaveFailed(KingdeeException.SaveFailed e) {
        return err(HttpStatus.BAD_REQUEST, "ERP_SAVE_FAILED", e.getMessage(),
                "保存失败，请检查单据字段是否完整。", false);
    }

    @ExceptionHandler(KingdeeException.NetworkError.class)
    public ResponseEntity<Map<String, Object>> handleNetworkError(KingdeeException.NetworkError e) {
        log.warn("[PO] ERP 网络异常: {}", e.getMessage());
        return err(HttpStatus.BAD_GATEWAY, "UPSTREAM_UNREACHABLE", e.getMessage(),
                "无法连接 ERP，请稍后重试；持续失败请联系运维检查 ERP 服务状态。", true);
    }

    // ====================== 参数 / 校验 ======================

    @ExceptionHandler({MethodArgumentNotValidException.class, IllegalArgumentException.class,
            MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String, Object>> handleValidation(Exception e) {
        String msg = e.getMessage();
        if (e instanceof MethodArgumentTypeMismatchException typeEx) {
            String reqType = typeEx.getRequiredType() == null ? "?" : typeEx.getRequiredType().getSimpleName();
            msg = "参数 '" + typeEx.getName() + "' 类型不对：期望 " + reqType
                    + "，实际值 '" + typeEx.getValue() + "'";
        }
        log.warn("[PO] 参数校验失败: {}", msg);
        return err(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", msg == null ? "参数校验失败" : msg,
                "这是调用方参数问题，不是系统故障。请按字段名修正查询条件。", false);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Map<String, Object>> handleMediaType(HttpMediaTypeNotSupportedException e) {
        log.warn("[PO] Content-Type 不支持: {}", e.getMessage());
        return err(HttpStatus.BAD_REQUEST, "CONTENT_TYPE_UNSUPPORTED", e.getMessage(),
                "请求 Content-Type 不对——PO 接口仅接受 application/json。", false);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleJsonParse(HttpMessageNotReadableException e) {
        log.warn("[PO] 请求体 JSON 解析失败: {}", e.getMessage());
        return err(HttpStatus.BAD_REQUEST, "JSON_PARSE_ERROR", e.getMessage(),
                "请求体不是合法 JSON，请检查 body 结构。", false);
    }

    // ====================== 404 ======================

    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(NoHandlerFoundException e) {
        return err(HttpStatus.NOT_FOUND, "ROUTE_NOT_FOUND", "接口不存在: " + e.getRequestURL(),
                "请确认 Skill 包版本是否最新，或联系开发补齐此接口。", false);
    }

    // ====================== 兜底 ======================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnknown(Exception e) {
        log.error("[PO] 未预期的异常: traceId={}", PoTraceContext.traceId(), e);
        return err(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR",
                "系统内部错误，请把 traceId 提供给运维排查。",
                "这是开发/运维问题，不是您的操作问题。"
                        + "请把 traceId 连同操作场景反馈给开发方。", false);
    }

    // ====================== 工具方法 ======================

    private ResponseEntity<Map<String, Object>> err(
            HttpStatus status, String code, String message, String userAction, boolean retryable) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);
        error.put("userAction", userAction);
        error.put("retryable", retryable);
        error.put("traceId", PoTraceContext.traceId());
        error.put("timestamp", LocalDateTime.now().toString());
        error.put("tenantId", PoTraceContext.tenantId());
        error.put("version", "1.0.0");

        Map<String, Object> wrapper = new LinkedHashMap<>();
        wrapper.put("error", error);
        return ResponseEntity.status(status).body(wrapper);
    }
}
