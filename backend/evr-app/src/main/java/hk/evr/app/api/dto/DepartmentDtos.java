package hk.evr.app.api.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.time.OffsetDateTime;

/** 部门出入参。 */
public final class DepartmentDtos {

    private DepartmentDtos() {
    }

    @Data
    public static class View {
        private String id;
        private String code;
        private String name;
        private String nameEn;
        private String parentId;
        private Integer sort;
        private Boolean isActive;
        private Integer version;
        private OffsetDateTime updatedAt;
    }

    @Data
    public static class CreateRequest {
        @NotBlank(message = "部門代碼不可為空")
        @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,31}$", message = "部門代碼需為大寫英文開頭，僅含 A-Z0-9_")
        private String code;

        @NotBlank(message = "部門名稱不可為空")
        @Size(max = 64)
        private String name;

        @Size(max = 64)
        private String nameEn;

        private String parentId;

        private Integer sort;
    }

    @Data
    public static class UpdateRequest {
        @NotBlank(message = "部門名稱不可為空")
        @Size(max = 64)
        private String name;

        @Size(max = 64)
        private String nameEn;

        private String parentId;

        private Integer sort;

        private Boolean isActive;

        @NotNull(message = "version 必填（樂觀鎖）")
        private Integer version;
    }
}
