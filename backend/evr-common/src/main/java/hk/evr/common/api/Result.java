package hk.evr.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.LinkedHashMap;
import java.util.Map;

/** 统一成功包络：{data, meta, requestId}（方案 §4.0）。 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public class Result<T> {

    private final T data;
    private final Map<String, Object> meta;
    private final String requestId;

    private Result(T data, Map<String, Object> meta, String requestId) {
        this.data = data;
        this.meta = meta;
        this.requestId = requestId;
    }

    public static <T> Result<T> ok(T data, String requestId) {
        return new Result<>(data, null, requestId);
    }

    public static <T> Result<T> page(T data, long page, long pageSize, long total, String requestId) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("page", page);
        meta.put("pageSize", pageSize);
        meta.put("total", total);
        return new Result<>(data, meta, requestId);
    }

    public T getData() {
        return data;
    }

    public Map<String, Object> getMeta() {
        return meta;
    }

    public String getRequestId() {
        return requestId;
    }
}
