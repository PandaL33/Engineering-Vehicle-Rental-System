package hk.evr.common.errors;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Collections;
import java.util.List;

/** 错误包络：{code, message, details, requestId}（方案 §4.0）。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ApiError {

    private final String code;
    private final String message;
    private final List<FieldDetail> details;
    private final String requestId;

    public ApiError(String code, String message, List<FieldDetail> details, String requestId) {
        this.code = code;
        this.message = message;
        this.details = details == null ? Collections.emptyList() : details;
        this.requestId = requestId;
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public List<FieldDetail> getDetails() {
        return details;
    }

    public String getRequestId() {
        return requestId;
    }
}
