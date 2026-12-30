package hk.evr.common.errors;

import org.springframework.http.HttpStatus;

/**
 * 业务/安全错误码（方案 §4.0 错误包络、§5 安全语义）。
 *
 * <p>命名口径：SEC_* 为鉴权语义（401/403），BIZ_4xx 为业务校验，SYS_* 为系统级。
 * HTTP 状态码与 code 一一对应，前端据 code 决定交互（不要解析 message）。
 */
public enum ErrorCode {

    // ---------- 鉴权 / 认证 ----------
    SEC_UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "SEC_UNAUTHENTICATED", "未登入或登入已失效"),
    SEC_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "SEC_TOKEN_EXPIRED", "登入憑證已過期，請重新登入"),
    SEC_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "SEC_TOKEN_INVALID", "登入憑證無效"),
    SEC_LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "SEC_LOGIN_FAILED", "帳號或密碼錯誤"),
    SEC_ACCOUNT_LOCKED(HttpStatus.FORBIDDEN, "SEC_ACCOUNT_LOCKED", "帳號已鎖定，請稍後再試或聯絡管理者"),
    SEC_ACCOUNT_DISABLED(HttpStatus.FORBIDDEN, "SEC_ACCOUNT_DISABLED", "帳號已停用"),
    SEC_NO_PERMISSION(HttpStatus.FORBIDDEN, "SEC_NO_PERMISSION", "缺少功能權限"),
    SEC_SCOPE_DENIED(HttpStatus.FORBIDDEN, "SEC_SCOPE_DENIED", "無權存取該資料"),
    SEC_NO_OPERATOR_BINDING(HttpStatus.FORBIDDEN, "SEC_NO_OPERATOR_BINDING", "此帳號未綁定機手檔案，無法使用移動端業務介面"),
    SEC_NOT_DEPT_HEAD(HttpStatus.FORBIDDEN, "SEC_NOT_DEPT_HEAD", "僅本部門負責人可執行此動作"),
    SEC_TASK_NOT_ASSIGNED(HttpStatus.FORBIDDEN, "SEC_TASK_NOT_ASSIGNED", "該審批任務不屬於你"),
    SEC_ROUTE_NOT_GUARDED(HttpStatus.FORBIDDEN, "SEC_ROUTE_NOT_GUARDED", "介面未宣告權限，已預設拒絕"),

    // ---------- 业务 ----------
    BIZ_400_BAD_REQUEST(HttpStatus.BAD_REQUEST, "BIZ_400_BAD_REQUEST", "請求格式不正確"),
    BIZ_404_NOT_FOUND(HttpStatus.NOT_FOUND, "BIZ_404_NOT_FOUND", "資料不存在"),
    BIZ_405_METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "BIZ_405_METHOD_NOT_ALLOWED", "不支援的請求方法"),
    BIZ_409_STATE_CONFLICT(HttpStatus.CONFLICT, "BIZ_409_STATE_CONFLICT", "資料狀態已變更，請重新整理"),
    BIZ_409_OPTIMISTIC_LOCK(HttpStatus.CONFLICT, "BIZ_409_OPTIMISTIC_LOCK", "資料已被他人修改，請重新整理後再提交"),
    BIZ_409_DUPLICATE(HttpStatus.CONFLICT, "BIZ_409_DUPLICATE", "資料重複"),
    BIZ_422_VALIDATION(HttpStatus.UNPROCESSABLE_ENTITY, "BIZ_422_VALIDATION", "欄位校驗未通過"),
    BIZ_422_UNKNOWN_PERMISSION(HttpStatus.UNPROCESSABLE_ENTITY, "BIZ_422_UNKNOWN_PERMISSION", "未知的權限碼"),
    BIZ_422_UNKNOWN_SCOPE(HttpStatus.UNPROCESSABLE_ENTITY, "BIZ_422_UNKNOWN_SCOPE", "未知的資料範圍"),
    BIZ_422_UNKNOWN_POSITION(HttpStatus.UNPROCESSABLE_ENTITY, "BIZ_422_UNKNOWN_POSITION", "未知的崗位"),
    BIZ_422_UNKNOWN_DEPARTMENT(HttpStatus.UNPROCESSABLE_ENTITY, "BIZ_422_UNKNOWN_DEPARTMENT", "未知的部門"),
    BIZ_422_DEPT_MUST_BE_LEAF(HttpStatus.UNPROCESSABLE_ENTITY, "BIZ_422_DEPT_MUST_BE_LEAF", "部門仍有下級或人員，不可停用"),
    BIZ_422_ADMIN_MUST_BE_MGMT(HttpStatus.UNPROCESSABLE_ENTITY, "BIZ_422_ADMIN_MUST_BE_MGMT", "管理者層級僅允許設於管理部門"),

    // ---------- 系统 ----------
    SYS_500_INTERNAL(HttpStatus.INTERNAL_SERVER_ERROR, "SYS_500_INTERNAL", "系統暫時無法處理，請聯絡管理員"),
    SYS_503_NOT_READY(HttpStatus.SERVICE_UNAVAILABLE, "SYS_503_NOT_READY", "服務尚未就緒");

    private final HttpStatus status;
    private final String code;
    private final String defaultMessage;

    ErrorCode(HttpStatus status, String code, String defaultMessage) {
        this.status = status;
        this.code = code;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
