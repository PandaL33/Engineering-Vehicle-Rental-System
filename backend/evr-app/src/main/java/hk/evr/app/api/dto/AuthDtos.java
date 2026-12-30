package hk.evr.app.api.dto;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;
import java.util.ArrayList;
import java.util.List;

/** 认证相关出入参。 */
public final class AuthDtos {

    private AuthDtos() {
    }

    @Data
    public static class LoginRequest {
        /** 手机号或工号。 */
        @NotBlank(message = "登入名不可為空")
        private String login;

        @NotBlank(message = "密碼不可為空")
        private String password;
    }

    @Data
    public static class RefreshRequest {
        @NotBlank(message = "refreshToken 不可為空")
        private String refreshToken;
    }

    @Data
    public static class PermissionView {
        private String code;
        private String scope;

        public PermissionView() {
        }

        public PermissionView(String code, String scope) {
            this.code = code;
            this.scope = scope;
        }
    }

    @Data
    public static class MeView {
        private String id;
        private String employeeNo;
        private String name;
        private String phone;
        private String email;
        private String deptId;
        private String deptCode;
        private String deptName;
        private String position;
        private String level;
        private String status;
        private String operatorId;
        private List<String> roles = new ArrayList<>();
        private List<PermissionView> permissions = new ArrayList<>();
        private List<MenuView> menus = new ArrayList<>();
    }

    @Data
    public static class MenuView {
        private String code;
        private String label;
        private String path;
        private String perm;

        public MenuView() {
        }

        public MenuView(String code, String label, String path, String perm) {
            this.code = code;
            this.label = label;
            this.path = path;
            this.perm = perm;
        }
    }

    @Data
    public static class AuthResponse {
        private String accessToken;
        private String refreshToken;
        private String tokenType;
        private long expiresIn;
        private long refreshExpiresIn;
        private MeView user;
    }

    @Data
    public static class ChangePasswordRequest {
        @NotBlank
        private String oldPassword;

        @NotBlank(message = "新密碼不可為空")
        @Size(min = 10, max = 64, message = "密碼長度需 10-64 位")
        private String newPassword;
    }
}
