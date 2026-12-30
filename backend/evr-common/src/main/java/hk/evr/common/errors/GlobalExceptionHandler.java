package hk.evr.common.errors;

import hk.evr.common.api.RequestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;

import javax.validation.ConstraintViolation;
import javax.validation.ConstraintViolationException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 统一异常出口：所有异常都转成 {code, message, details, requestId}（方案 §4.0）。
 *
 * <p>鉴权异常（{@link BizException} + SEC_*）只回错误码与文案，<b>不携带任何业务字段</b>（AC-18）。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiError> handleBiz(BizException ex) {
        ErrorCode code = ex.errorCode();
        if (code.status().value() >= 500) {
            log.error("biz error code={} requestId={}", code.code(), RequestContext.currentRequestId(), ex);
        } else {
            log.info("biz error code={} requestId={} message={}", code.code(), RequestContext.currentRequestId(),
                    ex.getMessage());
        }
        return ResponseEntity.status(code.status())
                .body(new ApiError(code.code(), ex.getMessage(), ex.details(), RequestContext.currentRequestId()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex) {
        List<FieldDetail> details = ex.getBindingResult().getFieldErrors().stream()
                .map(this::toDetail)
                .collect(Collectors.toList());
        return error(ErrorCode.BIZ_422_VALIDATION, details);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> handleConstraint(ConstraintViolationException ex) {
        List<FieldDetail> details = new ArrayList<>();
        for (ConstraintViolation<?> v : ex.getConstraintViolations()) {
            details.add(new FieldDetail(String.valueOf(v.getPropertyPath()), v.getMessage()));
        }
        return error(ErrorCode.BIZ_422_VALIDATION, details);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiError> handleBadRequest(Exception ex) {
        return error(ErrorCode.BIZ_400_BAD_REQUEST, List.of(new FieldDetail(null, ex.getMessage())));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> handleMethod(HttpRequestMethodNotSupportedException ex) {
        return error(ErrorCode.BIZ_405_METHOD_NOT_ALLOWED, List.of());
    }

    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(NoHandlerFoundException ex) {
        return error(ErrorCode.BIZ_404_NOT_FOUND, List.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex) {
        log.error("unexpected error requestId={}", RequestContext.currentRequestId(), ex);
        return error(ErrorCode.SYS_500_INTERNAL, List.of());
    }

    private FieldDetail toDetail(FieldError fe) {
        return new FieldDetail(fe.getField(), fe.getDefaultMessage());
    }

    private ResponseEntity<ApiError> error(ErrorCode code, List<FieldDetail> details) {
        return ResponseEntity.status(code.status())
                .body(new ApiError(code.code(), code.defaultMessage(), details, RequestContext.currentRequestId()));
    }
}
