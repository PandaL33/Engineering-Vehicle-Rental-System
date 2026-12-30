package hk.evr.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import hk.evr.common.errors.BizException;
import hk.evr.common.errors.ErrorCode;
import hk.evr.common.rbac.UserLevel;
import hk.evr.common.scope.ScopeContext;
import hk.evr.common.scope.ScopeContextHolder;
import hk.evr.common.scope.ScopeFragmentFactory;
import hk.evr.common.scope.ScopeRegistry;
import hk.evr.common.scope.ScopeType;
import hk.evr.common.scope.Resource;
import hk.evr.infra.db.entity.UserRow;
import hk.evr.infra.repository.UserRepository;
import hk.evr.infra.schema.JdbcSchemaCatalog;
import hk.evr.infra.schema.SchemaGuard;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * M1 验收锚点（真 PG16，嵌入式 Postgres 启动，无需 Docker）：
 * <ul>
 *   <li>Flyway 基线 + SchemaGuard 在真实库上通过（列名可校验）；</li>
 *   <li>权限范围正反成对：管理员全量 vs 销售只看本人；</li>
 *   <li>越权详情 403 且响应体无业务字段；</li>
 *   <li>写路径注入：跨部门 UPDATE 改不到行，仓库层明确 403。</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OrgAccessDbTest {

    private static final String PASSWORD = "Evr@2026!";
    private static final EmbeddedPostgres POSTGRES;

    static {
        try {
            POSTGRES = EmbeddedPostgres.builder().start();
        } catch (IOException e) {
            throw new IllegalStateException("無法啟動嵌入式 PostgreSQL", e);
        }
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private ScopeRegistry scopeRegistry;
    @Autowired
    private ScopeFragmentFactory scopeFragmentFactory;
    @Autowired
    private UserRepository userRepository;

    @AfterEach
    void clearScope() {
        ScopeContextHolder.clear();
    }

    @Test
    @Order(1)
    void migrationsAndSchemaGuardPassOnRealDatabase() {
        Integer depts = jdbcTemplate.queryForObject("SELECT count(*) FROM department", Integer.class);
        assertThat(depts).isEqualTo(8);

        new SchemaGuard(new JdbcSchemaCatalog(dataSource, "public"), scopeRegistry, scopeFragmentFactory,
                SchemaGuard.loadManifest(null)).verify();

        // scope 登记已覆盖用户/部门/角色/字典四类 Mapper
        assertThat(scopeRegistry.activeResources()).contains(Resource.USER, Resource.DEPARTMENT,
                Resource.ROLE, Resource.DICT_ITEM);
        assertThat(scopeRegistry.violations()).isEmpty();
    }

    @Test
    @Order(2)
    void adminLoginReturnsAllScopePermissions() throws Exception {
        JsonNode login = login("90000001");
        assertThat(login.path("user").path("level").asText()).isEqualTo("ADMIN");
        JsonNode permissions = login.path("user").path("permissions");
        assertThat(permissions.toString()).contains("org:manage", "ALL");
    }

    @Test
    @Order(3)
    void adminListsAllUsers() throws Exception {
        String token = login("90000001").path("accessToken").asText();
        MvcResult result = mockMvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(body.path("meta").path("total").asLong()).isGreaterThanOrEqualTo(6);
    }

    /** 正向：销售只能看到自己（SELF_CREATED），看不到同部门/他部门的人。 */
    @Test
    @Order(4)
    void salesMemberSeesOnlyOwnRow() throws Exception {
        String token = login("90000004").path("accessToken").asText();
        MvcResult result = mockMvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(body.path("meta").path("total").asLong()).isEqualTo(1);
        assertThat(body.path("data").get(0).path("employeeNo").asText()).isEqualTo("E0201");
    }

    /** 反向：越权详情 403，且响应体只有错误包络、没有任何业务字段（AC-18）。 */
    @Test
    @Order(5)
    void crossScopeDetailIsForbiddenWithoutBusinessFields() throws Exception {
        String token = login("90000004").path("accessToken").asText();
        String opsUserId = jdbcTemplate.queryForObject(
                "SELECT id::text FROM app_user WHERE employee_no = 'E0102'", String.class);

        MvcResult result = mockMvc.perform(get("/api/v1/users/" + opsUserId)
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(403);

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(body.path("code").asText()).isEqualTo(ErrorCode.SEC_SCOPE_DENIED.code());
        assertThat(body.has("name")).isFalse();
        assertThat(body.has("phone")).isFalse();
        assertThat(body.has("data")).isFalse();

        Integer denied = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM audit_log WHERE result = 'DENIED'", Integer.class);
        assertThat(denied).isGreaterThan(0);
    }

    /** 反向：无 org:manage 的角色不能调管理接口。 */
    @Test
    @Order(6)
    void memberCannotCallManagementApi() throws Exception {
        String token = login("90000004").path("accessToken").asText();
        String body = objectMapper.writeValueAsString(Map.of(
                "employeeNo", "E9999", "name", "非法建號", "phone", "91110000",
                "password", "Evr@2026!", "deptId", deptId("SALES")));
        MvcResult result = mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(objectMapper.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).path("code").asText())
                .isEqualTo(ErrorCode.SEC_NO_PERMISSION.code());
    }

    /** 写路径：即便持有 org:manage，DEPTA 用户也改不到 DEPTB 的行（UPDATE 注入 + 仓库断言 → 403）。 */
    @Test
    @Order(7)
    void crossDeptUpdateIsBlockedAtSqlAndRepositoryLayer() {
        UUID salesDept = UUID.fromString(deptId("SALES"));
        UUID salesUser = UUID.fromString(userId("E0201"));
        UserRow opsUser = userRepository.findRaw(UUID.fromString(userId("E0102")));
        assertThat(opsUser).isNotNull();
        String originalName = opsUser.getName();
        opsUser.setName("被越權改動");
        opsUser.setVersion(opsUser.getVersion());

        ScopeContextHolder.set(ScopeContext.builder(salesUser, salesDept, "SALES", UserLevel.MEMBER)
                .permission("org:manage", ScopeType.DEPT)
                .build());

        assertThatThrownBy(() -> userRepository.update(opsUser, salesUser))
                .isInstanceOf(BizException.class)
                .satisfies(e -> assertThat(((BizException) e).errorCode()).isEqualTo(ErrorCode.SEC_SCOPE_DENIED));

        String after = jdbcTemplate.queryForObject(
                "SELECT name FROM app_user WHERE employee_no = 'E0102'", String.class);
        assertThat(after).isEqualTo(originalName);
    }

    /** 正向：管理员改同一条记录成功（ALL 范围不注入谓词）。 */
    @Test
    @Order(8)
    void adminCanUpdateUser() throws Exception {
        String token = login("90000001").path("accessToken").asText();
        String userId = userId("E0102");
        MvcResult getResult = mockMvc.perform(get("/api/v1/users/" + userId)
                .header("Authorization", "Bearer " + token)).andReturn();
        JsonNode user = objectMapper.readTree(getResult.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).path("data");

        String body = objectMapper.writeValueAsString(Map.of(
                "name", "營運調度(已更新)",
                "phone", user.path("phone").asText(),
                "deptId", deptId("OPS"),
                "level", "MEMBER",
                "status", "ACTIVE",
                "version", user.path("version").asInt()));
        MvcResult patchResult = mockMvc.perform(patch("/api/v1/users/" + userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(patchResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(objectMapper.readTree(patchResult.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                .path("data").path("name").asText()).isEqualTo("營運調度(已更新)");

        // 再次提交同一 version → 409（乐观锁）
        MvcResult conflict = mockMvc.perform(patch("/api/v1/users/" + userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header("Authorization", "Bearer " + token))
                .andReturn();
        assertThat(conflict.getResponse().getStatus()).isEqualTo(409);
    }

    private JsonNode login(String login) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("login", login, "password", PASSWORD));
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return objectMapper.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).path("data");
    }

    private String deptId(String code) {
        return jdbcTemplate.queryForObject("SELECT id::text FROM department WHERE code = ?", String.class, code);
    }

    private String userId(String employeeNo) {
        return jdbcTemplate.queryForObject("SELECT id::text FROM app_user WHERE employee_no = ?", String.class,
                employeeNo);
    }
}
