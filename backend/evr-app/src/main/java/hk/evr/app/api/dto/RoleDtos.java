package hk.evr.app.api.dto;

import lombok.Data;

import javax.validation.Valid;
import javax.validation.constraints.NotBlank;
import java.util.ArrayList;
import java.util.List;

/** 角色与权限配置出入参。 */
public final class RoleDtos {

    private RoleDtos() {
    }

    @Data
    public static class View {
        private String id;
        private String code;
        private String name;
        private String deptCode;
        private Boolean isSystem;
        private long permissionCount;
        private long userCount;
        private Integer version;
    }

    @Data
    public static class PermissionView {
        private String permCode;
        private String scope;
        private String fieldPolicy;
    }

    @Data
    public static class UpdatePermissionsRequest {
        @Valid
        private List<PermissionItem> permissions = new ArrayList<>();
    }

    @Data
    public static class PermissionItem {
        @NotBlank(message = "權限碼不可為空")
        private String permCode;

        @NotBlank(message = "數據範圍不可為空")
        private String scope;

        private String fieldPolicy;
    }

    @Data
    public static class CatalogView {
        private String code;
        private String module;
        private String label;
        private List<String> allowedScopes = new ArrayList<>();
    }
}
