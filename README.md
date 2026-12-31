# 工程車租賃管理系統（泵車租賃 / 混凝土泵送業務）

香港泵車租賃公司的業務管理系統，替代「WhatsApp 群接單 + 共享 Excel 派工 + SAP 報價 + QuickBooks 收款」的分散流程。
技术方案与需求以 `docs/tech-design-v1.5.md`（§2 模块、§3 数据、§4 接口、§5 权限、§10 里程碑）与 `docs/requirements.md` v1.2 为准。

本仓库当前交付 **M0 地基 + M1 权限与组织**；后续里程碑（接单、派车、施工单、报价/Invoice/收款）按方案 §10 顺序推进。

## 0. 文檔索引

| 文檔 | 用途 |
| --- | --- |
| [docs/tech-design-v1.5.md](docs/tech-design-v1.5.md) | 技術方案 v1.5（已簽發）：模組/目錄、資料模型、接口、權限與數據隔離、里程碑與驗收錨點 |
| [docs/requirements.md](docs/requirements.md) | 需求規格 v1.2：角色、流程、功能清單（F-xxxx）與非功能要求 |
| [docs/decisions.md](docs/decisions.md) | 決策記錄：規則衝突裁決、假設（A-xx）、待確認事項 |
| [docs/test-cases.md](docs/test-cases.md) | 測試用例：權限矩陣、流程、資料校驗（對應 §12） |

## 1. 技术栈与结构

| 层 | 选型 |
| --- | --- |
| 后端 | OpenJDK 11 · Spring Boot 2.7.18 · MyBatis-Plus 3.5.7 · Flyway 9.22 · PostgreSQL 16 |
| 鉴权 | JWT（HS256，access 30 分钟 / refresh 7 天）· argon2id 口令 · 部门级 RBAC + 数据范围 |
| 前端 | Vue 3 · Vite 5 · TypeScript · Element Plus · Pinia |
| 工程 | Maven 多模块 · 嵌入式 PostgreSQL 16 集成测试 · GitHub Actions |

```
backend/
  pom.xml                 # evr-parent（依赖与版本收敛）
  evr-common/             # 错误包络、JWT、ScopeContext、@DataScope 拦截器、SchemaGuard 元数据
  evr-domain/             # 纯领域常量（不依赖 Spring/MyBatis）
  evr-infra/              # Mapper / 仓储 / SchemaGuard / argon2 / 权限上下文加载
  evr-app/                # 启动、接口、应用服务、Flyway 迁移、MyBatis XML
    src/main/resources/db/migration/V1__baseline_org.sql   # 组织/权限/字典/审计/outbox 基线
    src/main/resources/db/migration/V2__seed_org.sql       # 8 部门 × 3 层级 + 演示账号
    src/main/resources/mapper/*.xml
    src/main/resources/schema-guard/required-objects.txt   # 启动自检清单
frontend/                 # Vue3 + Vite + TS + Element Plus（登录 / 部门 / 用户 / 角色权限 / 我的资料）
deploy/docker-compose.yml # postgres 16 / redis 7 / minio（本机依赖）
.github/workflows/ci.yml  # 后端 verify（含嵌入式 PG16 IT）+ 前端 lint/typecheck/build
```

## 2. 本機啟動

### 2.1 依賴（PostgreSQL 16 / Redis / MinIO）

```bash
docker compose -f deploy/docker-compose.yml up -d
```

### 2.2 後端

```bash
cd backend
mvn -B -ntp verify          # 編譯 + 單元測試 + 整合測試（嵌入式 PG16，無需 Docker）
mvn -pl evr-app spring-boot:run
```

> 本機 Maven 不在 `PATH` 時用絕對路徑（本輪實測環境為 `/opt/maven/bin/mvn`，JDK 11.0.33、Node 24 / npm 11）。
> 若 Maven Central 連線被重置，可加 `-s` 指向鏡像 settings（勿把鏡像寫進倉庫）。

環境變量（皆有開發默認值）：

| 變量 | 默認 | 說明 |
| --- | --- | --- |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/evr` | JDBC URL |
| `DATABASE_USER` / `DATABASE_PASSWORD` | `evr` / `evr` | 數據庫賬號 |
| `JWT_SECRET` | 開發用固定值 | **生產必須覆蓋**，≥ 32 字節 |
| `SCHEMA_GUARD_ENABLED` | `true` | 關閉僅限本機除錯 |

啟動後：
- 健康檢查 `GET /healthz`、`GET /readyz`（含 DB 連通性）
- OpenAPI `GET /v3/api-docs`、`/swagger-ui.html`
- Flyway 自動執行 `V1`–`V4`，`StartupGuard` 會做 scope 登記自檢與 SchemaGuard 結構自檢，失敗即拒絕啟動

### 2.3 前端

```bash
cd frontend
npm ci
npm run dev        # http://localhost:5173，/api 代理到 8080
npm run lint
npm run typecheck
npm run build
```

### 2.4 演示帳號（口令均為 `Evr@2026!`）

| 帳號（手機/工號） | 部門 | 層級 | 說明 |
| --- | --- | --- | --- |
| `90000001` / `E0001` | MGMT | ADMIN | `org:read=ALL`、`org:manage=ALL`、`audit:read=DEPT` |
| `90000002` / `E0101` | OPS | DEPT_HEAD | `org:read=DEPT` |
| `90000003` / `E0102` | OPS | MEMBER | `org:read=SELF_CREATED` |
| `90000004` / `E0201` | SALES | MEMBER | 越權用例：只能看到自己 |
| `90000005` / `E0301` | FIN | MEMBER | 崗位 `FIN_ORDER` |
| `90000006` / `E0401` | TOW | MEMBER | 崗位 `TOW_DRIVER` |

## 3. 已落地的接口

統一包絡：成功 `{data, meta?, requestId}`；失敗 `{code, message, details[], requestId}`（`X-Request-Id` 必帶並回寫）。

| 方法 | 路徑 | 權限碼 | 說明 |
| --- | --- | --- | --- |
| POST | `/api/v1/auth/login` | 公開 | 手機/工號 + 密碼；失敗 5 次鎖 15 分鐘 |
| POST | `/api/v1/auth/refresh` | 公開 | refresh 輪換 |
| POST | `/api/v1/auth/logout` | `org:read` | 無狀態註銷（見 §6 已知限制） |
| GET | `/api/v1/me` | `org:read` | 本人 + 部門 + 權限碼/範圍 + 菜單 |
| GET/POST/PATCH | `/api/v1/departments[/{id}]` | 讀 `org:read` / 寫 `org:manage` | 部門樹；停用前校驗下級與人員 |
| GET/POST/PATCH | `/api/v1/users[/{id}]` | 讀 `org:read` / 寫 `org:manage` | 唯一部門（P-01）、崗位字典校驗、`level=ADMIN` 僅 MGMT |
| PUT | `/api/v1/users/{id}/roles` | `org:manage` | 角色指派 |
| POST | `/api/v1/users/{id}/reset-password` | `org:manage` | 重置密碼並解鎖 |
| GET | `/api/v1/roles` | `org:read` | 角色 + 權限數/人數 |
| GET/PUT | `/api/v1/roles/{id}/permissions` | 讀 `org:read` / 寫 `org:manage` | 權限碼 + 數據範圍（按服務端目錄校驗） |
| GET | `/api/v1/permissions/catalog` | `org:read` | 權限碼目錄（前端配置頁同源） |
| GET | `/api/v1/dict-items?type=POSITION` | `org:read` | 崗位等字典 |

### 3.1 M2 派工派車（方案 §4.2–§4.5，已落地）

| 方法 | 路徑 | 權限碼 | 說明 |
| --- | --- | --- | --- |
| GET/POST/PATCH | `/api/v1/customers[/{id}]` | `customer:read/create/update` | 客戶建檔、`check-duplicate` 查重（同名/同電話提示不阻斷） |
| GET/POST/PATCH | `/api/v1/sites[/{id}]` | `site:read/update` | 地盤檔案（指定型號、進場窗、占地/底盤上限、驗機要求） |
| GET/POST/DELETE | `/api/v1/sites/{id}/blacklist[/{blacklistId}]` | `site:read` / `site:blacklist` | 機手黑名單（H-02） |
| GET/POST/PATCH | `/api/v1/orders[/{id}]` | `order:read/create/update` | 訂單 + 多日/多車型需求行；`PATCH .../requirements/{rid}` 改期（T08） |
| POST | `/api/v1/orders/{id}/confirm-call` | `order:confirm` | T06 電話確認 → `OP_CONFIRMED` |
| POST | `/api/v1/orders/{id}/cancel` | `order:cancel` | T07 取消（釋放全部占用、作廢部門任務） |
| GET | `/api/v1/orders/{id}/history` | `order:read` | 狀態遷移流水（append-only） |
| GET | `/api/v1/dispatch/candidates?requirementId=` | `dispatch:read` | 泵車/機手候選，逐項返回 V-01～V-06、H-01～H-05 結果與缺口提示 |
| POST/PATCH/DELETE | `/api/v1/dispatch/assignments[/{id}]` | `dispatch:assign` | 派工（時段占用 + 排他約束）、改派、取消；T09 全行派滿 → `ASSIGNED` |
| POST | `/api/v1/dispatch/orders/{id}/approve` | `dispatch:approve` | T10 負責人審核 → `DISPATCHED`，生成四部門任務 |
| POST | `/api/v1/dispatch/orders/{id}/reject` | `dispatch:approve` | T11 駁回 → `OP_CONFIRMED` 並釋放占用 |
| POST/DELETE | `/api/v1/dispatch/assignments/{id}/hose-workers[/{operatorId}]` | `hose:assign` | 駁喉實派（X-07 按人數校驗） |
| GET/POST/PATCH | `/api/v1/pumps[/{id}]`、`/api/v1/pumps/models` | `pump:read/update` | 泵車台賬（`admin_status` 為唯一可寫狀態位） |
| POST | `/api/v1/pumps/{id}/status` | `pump:status` | 人工狀態（ACTIVE/DISABLED/MAINTENANCE_LOCK）+ 流水 |
| GET | `/api/v1/pumps/{id}/calendar`、`/status-log` | `pump:read` | 泵車占用日曆與狀態流水 |
| GET/POST/PATCH | `/api/v1/pumps/maintenance[/{id}]` | `pump:maintenance` | 維修工單（建單即鎖車 + MAINTENANCE 占用，完成釋放） |
| GET/POST/PATCH | `/api/v1/operators[/{id}]`、`/{id}/licenses` | `operator:read/update` | 機手檔案與證件 |
| GET/PATCH/POST | `/api/v1/department-tasks[/{id}]`、`/{id}/confirm|reject` | `task:read/update/approve` | 四部門任務；全數確認 → `READY`（T16），任一駁回 → `ASSIGNED`（T17） |
| GET | `/api/v1/alerts/shortage` | `alert:read` | 泵車缺口（需求 vs 當日可用，冪等落庫，§3.12） |

## 4. 權限與數據隔離（方案 §5）

### 4.1 四道強制點

1. **認證 + 功能碼**：`JwtAuthenticationFilter` 解析 token 並建立 `ScopeContext`；`PermissionInterceptor` 校驗 `@RequirePermission`，缺失或無碼 → 403（未聲明的 `/api` 路由 fail-closed）。
2. **SQL 層範圍注入**：`DataScopeInterceptor` 按 Mapper 聲明的 `@DataScope(resource, perm)` 注入 scope 片段。
3. **寫路徑斷言**：`ScopedRepository.afterWrite` 要求 `affected == 1`；0 行時區分 403（越權）/ 409（樂觀鎖）。
4. **詳情二次校驗**：`ScopedRepository.findVisible` 以「SQL 已過濾 + Java 可見性」雙判，越權返回 403 且**不攜帶任何業務字段**，同時寫 `audit_log(result=DENIED)`。

啟動期再兜一層：`StartupGuard`（scope 登記完整性 + SchemaGuard 結構/列名）與 `ApiGuardVerifier`（每條 `/api` 路由必須聲明權限與數據範圍），任一不滿足直接拒絕啟動。

### 4.2 DataScopeInterceptor 口徑

- 只對 **UPDATE / DELETE** 注入；`Executor.update` 同時承載 INSERT，給 INSERT 追加 WHERE 會語法錯誤（R-4），故 INSERT 一律放行；SELECT 走 `query` 簽名注入。
- **clone MappedStatement**，不修改全局緩存物件（NC-08 並發串味），原語句保持不變。
- 片段只產出 `?` 佔位符 + 有序參數（`ScopeParam`），杜絕字符串拼接注入；參數以 `BoundSql.additionalParameter` 綁定，不改變原 `parameterObject`。
- 插入點在頂層 `ORDER BY / LIMIT / OFFSET / RETURNING / FOR UPDATE / UNION` 之前，且按「插入點前的 `?` 個數」同步調整參數映射順序。
- 支援六種範圍：`SELF_OPERATOR`（經 `assignment` / `assignment_hose_worker`，施工單無 operator 列 → NC-02）、`SELF_CREATED`、`DEPT`、`DEPT_DOWNSTREAM`（任務驅動 NB-01）、`DEPT_CUSTOMER`（經 `customer.dept_id`）、`ALL`；未定義組合一律 `1 = 0`（fail-closed）。
- `scope=SELF_OPERATOR` 但賬號未綁定 `operator_id` → 403 `SEC_NO_OPERATOR_BINDING`，**不降級為部門範圍**（B-01）。

### 4.3 SchemaGuard

啟動時斷言 `schema-guard/required-objects.txt` 中的表/列/索引/約束/分區父表/複合主鍵，並把**當前已登記語句**涉及的資源的 scope 片段列（`ColumnRef`）逐條比對 `information_schema.columns`，缺失即啟動失敗（避免運行期 42703）。新遷移只需追加清單；業務資源（`rental_order` 等）在 M2 落庫後自動納入校驗。

## 5. 測試與驗收錨點（方案 §10 M0/M1、§12）

```bash
cd backend && mvn -B -ntp verify
```

| 錨點 | 用例 | 結果 |
| --- | --- | --- |
| 權限範圍正反成對 | `ScopeFragmentFactoryTest`（6 範圍 × 5 業務資源 + 組織資源；正向斷言片段文本/參數，反向斷言未定義組合 `1=0`）、`ScopeVisibleTest`（同行可見 / 他部門不可見、本人 / 他人） | PASS |
| 越權拒絕且無業務字段 | `OrgAccessDbTest#crossScopeDetailIsForbiddenWithoutBusinessFields`（銷售查他部門用戶 → 403 `SEC_SCOPE_DENIED`，響應體僅 `code/message/details/requestId`，並生成 DENIED 審計） | PASS |
| 寫路徑越權 | `OrgAccessDbTest#crossDeptUpdateIsBlockedAtSqlAndRepositoryLayer`（DEPTA + `org:manage` 改 DEPTB 行 → 0 行 → 403，數據未變） | PASS |
| 列名可校驗 | `SchemaGuardTest`（缺列 / 缺分區 / 主鍵不含分區鍵 / 未知指令均失敗）、`OrgAccessDbTest#migrationsAndSchemaGuardPassOnRealDatabase`（真實 PG16 上通過） | PASS |
| INSERT 不被注入 | `DataScopeInterceptorTest#insertIsNeverRewritten` | PASS |
| 未聲明路由 fail-closed | `PermissionInterceptorTest`、`ApiGuardAnnotationTest` | PASS |
| 樂觀鎖 | `OrgAccessDbTest#adminCanUpdateUser`（重複 version → 409） | PASS |
| **M2 硬約束** | `DispatchDbTest#hardConstraintsBlockIllegalAssignments` / `#narrowSiteRejectsOversizedPump`（H-01/H-02/H-03/H-05、V-01/V-03/V-04/V-05/V-06 全部給出對應錯誤碼；H-02 負責人覆蓋並留 `override_flags`）、`DispatchRulesTest` | PASS |
| **M2 時段衝突** | `DispatchDbTest#overlappingSlotIsRejectedButAdjacentIsAllowed`（重疊 → 409 `BIZ_409_SLOT_CONFLICT`；相鄰不算重疊）、`OccupiedRangeTest`（跨零點/緩衝/左閉右開） | PASS |
| **M2 狀態流轉** | `DispatchDbTest#rejectReleasesBookingsAndApproveGeneratesFourTasks` / `#departmentSignOffMovesOrderToReady` / `#departmentRejectSendsOrderBackToDispatch` / `#cancelReleasesEverythingAndBlocksFurtherDispatch`（T06/T07/T09/T10/T11/T16/T17）、`OrderFsmTest` | PASS |
| **M2 會簽校驗** | `DispatchDbTest#departmentChecksEnforceTowingTimeAndHoseCount`（X-06 拖車時間、X-07 駁喉人數） | PASS |
| **M2 缺口與重啟複核** | `DispatchDbTest#shortageAlertIsPersistedAndRestartGuardsStillPass`（缺口冪等落庫；在已有 M2 數據上重跑 `StartupGuard`/`SchemaGuard`，並斷言排他約束與派工觸發器仍在） | PASS |

集成測試使用 **zonky embedded-postgres（PG16 二進制，Maven 依賴下載）**，因此 CI/本機都無需 Docker；生產與 CI 的目標版本仍是 PostgreSQL 16。

本機實測（OpenJDK 11.0.33 / Maven 3.9.9，`/opt/maven/bin/mvn`）：`mvn -B -ntp verify` = **77 個用例全綠**
（common 30 / domain 17 / infra 10 / app 20），前端 `lint` + `typecheck` + `build` 全通過。

## 6. 已知限制與偏差

1. **註銷不撤銷 refresh**：當前無狀態，refresh 在 7 天內仍可用；Redis 黑名單待 M2 接 Redis 後實現（`docker-compose` 已備 redis）。
2. **權限上下文每請求查庫**（3 條索引查詢）：後續可按 `role_permission.version` 做 Redis 緩存，語義不變。
3. **M1 尚未使用 Redis / MinIO**：已在 compose 中提供，等附件上傳（M2）與緩存啟用。
4. **`org:read` / `org:manage` 為 M1 新增權限碼**：方案 §5.2 未列組織碼，為實現「查自/管理」而補充，已納入 `PermissionCatalog` 服務端目錄。
5. **崗位用字典表**（`dict_item.type='POSITION'`）承載，未單獨建 `position` 表（方案 §3.2 只給 `app_user.position` 文本列）。
6. **SchemaGuard 只校驗「已登記語句」涉及的資源**：業務表未落庫前不校驗，避免 M0/M1 被未來表阻塞。
7. **M2 已補 `operator` 表並為 `app_user.operator_id` 加 FK**；機手休假尚未單獨建 `operator_absence` 表（用 `operator.status=LEAVE` 承載，請假占車時段待 M3 補）。
8. **`DeleteByIds` 等 MyBatis-Plus 注入方法**按命名空間聲明統一登記，避免自檢誤報。
9. **前端未做 i18n**：文案為繁體中文（香港口徑），後續可接 vue-i18n。
10. **M2 僅交付後端接口**：前端尚未接派工/泵車/機手頁面；`ApproveRequest` 的審核意見暫未落庫（`payload` 已預留）。
11. **派工重派會遞增 `seq_no`**（`is_relay` 隨之為 true），同一需求行同一泵車的歷史派工保留在案；接力/多車排序語義待 M3 細化。
12. **SAP / QuickBooks / WhatsApp 適配層未開始**：按計劃屬 M3/M4，本輪未引入外部依賴。

## 7. 下一步（M3 起）

M2（客戶/地盤/訂單需求行、泵車台賬、機手、派工派車與四部門會簽、缺口告警）已落地；下一輪按方案 §10 進入
施工單移動端與多部門審批流 → 報價/Invoice/收款。新增 Mapper 只需加 `@DataScope`，`StartupGuard` 會強制校驗，
SchemaGuard 清單隨遷移追加即可。

## 8. 離線交付包（bundle / 源碼 zip）

本輪因沙箱無 GitHub 推送憑據，改以離線包交付，位於 `exports/`：

| 文件 | 內容 |
| --- | --- |
| `exports/evr-m0-m1-<commit>.bundle` | 全部分支與提交（`main`、`trae/agent-66d37dd4ac06c271`、`refs/remotes/origin/main`），`<commit>` 為該次導出的短提交號 |
| `exports/evr-m0-m1-<commit>-source.zip` | `main` 分支工作樹快照（僅源碼，不含 `target/`、`node_modules/`） |

### 8.1 把 bundle 應用到本地倉庫（fetch + checkout）

```bash
cd /path/to/Engineering-Vehicle-Rental-System        # 你本地的同一個倉庫
git bundle verify /path/to/evr-m0-m1.bundle          # 先校驗完整性
git fetch /path/to/evr-m0-m1.bundle \
  'refs/heads/*:refs/remotes/bundle/*'               # 取回全部分支到 bundle/* 遠端
git checkout -b feature/m0-m1 bundle/trae/agent-66d37dd4ac06c271
# 或者直接用 bundle 裡的 main：
# git checkout -B main bundle/main
```

推送回 GitHub（在你本地有憑據的環境）：

```bash
git push origin feature/m0-m1        # 或 git push origin main
```

### 8.2 直接驗證包內容（可選）

```bash
git clone exports/evr-m0-m1.bundle /tmp/evr-check && cd /tmp/evr-check && git log --oneline -3
cd backend && mvn -B -ntp verify     # 77 個用例
```

