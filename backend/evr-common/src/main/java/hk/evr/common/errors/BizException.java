package hk.evr.common.errors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 业务异常：携带错误码与可选字段级明细（方案 §4.0 错误包络 details）。 */
public class BizException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final ErrorCode errorCode;
    private final List<FieldDetail> details;

    public BizException(ErrorCode errorCode) {
        super(errorCode.defaultMessage());
        this.errorCode = errorCode;
        this.details = Collections.emptyList();
    }

    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
        this.details = Collections.emptyList();
    }

    public BizException(ErrorCode errorCode, String message, List<FieldDetail> details) {
        super(message);
        this.errorCode = errorCode;
        this.details = Collections.unmodifiableList(new ArrayList<>(details));
    }

    public static BizException of(ErrorCode code, String field, String reason) {
        return new BizException(code, code.defaultMessage(),
                Collections.singletonList(new FieldDetail(field, reason)));
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public List<FieldDetail> details() {
        return details;
    }
}
