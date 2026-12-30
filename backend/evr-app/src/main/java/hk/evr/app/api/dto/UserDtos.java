package hk.evr.app.api.dto;

import lombok.Data;

import javax.validation.constraints.Email;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 用户出入参。 */
public final class UserDtos {

    private UserDtos() {
    }

    @Data
    public static class View {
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
        private Boolean isExternal;
        private String operatorId;
        private OffsetDateTime lastLoginAt;
        private Integer version;
        private List<String> roleIds = new ArrayList<>();
        private List<String> roleCodes = new ArrayList<>();
    }

    @Data
    public static class CreateRequest {
        @NotBlank(message = "工號不可為空")
        @Size(max = 32)
        private String employeeNo;

        @NotBlank(message = "姓名不可為空")
        @Size(max = 64)
        private String name;

        @NotBlank(message = "手機號不可為空")
        @Pattern(regexp = "^[0-9+\\- ]{6,20}$", message = "手機號格式不正確")
        private String phone;

        @Email(message = "Email 格式不正確")
        private String email;

        @NotBlank(message = "初始密碼不可為空")
        @Size(min = 10, max = 64, message = "密碼長度需 10-64 位")
        private String password;

        @NotNull(message = "必須歸屬唯一部門（P-01）")
        private String deptId;

        private String position;

        private String level;

        private Boolean isExternal;

        private List<String> roleIds = new ArrayList<>();
    }

    @Data
    public static class UpdateRequest {
        @NotBlank(message = "姓名不可為空")
        @Size(max = 64)
        private String name;

        @NotBlank(message = "手機號不可為空")
        @Pattern(regexp = "^[0-9+\\- ]{6,20}$", message = "手機號格式不正確")
        private String phone;

        @Email(message = "Email 格式不正確")
        private String email;

        @NotNull(message = "必須歸屬唯一部門（P-01）")
        private String deptId;

        private String position;

        private String level;

        private String status;

        private Boolean isExternal;

        @NotNull(message = "version 必填（樂觀鎖）")
        private Integer version;
    }

    @Data
    public static class AssignRolesRequest {
        private List<String> roleIds = new ArrayList<>();
    }

    @Data
    public static class ResetPasswordRequest {
        @NotBlank(message = "新密碼不可為空")
        @Size(min = 10, max = 64, message = "密碼長度需 10-64 位")
        private String newPassword;
    }
}
