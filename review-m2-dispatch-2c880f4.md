# M2 派工与派车 复审报告（提交 2c880f4，对比 70fb1e4）

| 项 | 内容 |
|---|---|
| 复审对象 | 分支 `trae/agent-66d37dd4ac06c271`，提交 `2c880f4`（父提交 `70fb1e4`） |
| 变更规模 | 78 个文件，+8115 / −25 |
| 基线文档 | docs/tech-design-v1.5.md（§3.5、§3.10–3.12、§6.1、§6.2）、docs/requirements.md、docs/test-cases.md |
| 复审角色 | 代码审查员（只审查、不改业务代码） |
| 复审日期 | 2026-12-31 |

## 一、复审结论

**不通过。** 存在 6 项阻断问题，其中 2 项已用可重复的执行证据确认（非 ADMIN 身份大面积 500；排他约束并发兜底必然 500），1 项导致四部门会签（T12–T16）在真实角色下完全走不通。M2 的"时段唯一真源 + 四部门会签 + 部门级数据范围"三条主线目前只有 ADMIN 身份下成立，与验收口径（TC-316、TC-401/402、AC-10、AC-25）不符。

修复后需复审，复审重点是：非 ADMIN 身份的读/写链路 + 并发派工链路 + 会签聚合口径。

### 已执行的验证

```bash
# 全量构建与测试（真 PG16，zonky embedded）
mvn -s settings.xml -pl evr-app -am test
# 结果：Tests run: 20, Failures: 0, Errors: 0 —— BUILD SUCCESS
```

另外用两份**临时探针测试**（仅在本地 /tmp 校验，未提交、已删除，不涉及业务代码改动）取得如下实测结果：

```
PROBE2_SALES_get_order        = BadSqlGrammarException
PROBE2_OPS_byOrder_assignments= BadSqlGrammarException
PROBE2_TOW_tasks_byOrder      = BadSqlGrammarException
PROBE2_TOW_task_get           = BadSqlGrammarException
PROBE2_OPS_requirements       = OK（因 order:read=ALL 不注入片段，问题被掩盖）

PROBE_HOSE_CONFIRM  = BadSqlGrammarException（部门会签确认链路）
PROBE_EXCLUDE       = DataIntegrityViolationException
PROBE_FOLLOWUP_QUERY(in-tx) = UncategorizedSQLException（事务已中止后再查冲突失败）
```

即：现有 20 个测试全绿**并不能**证明 M2 可用，因为 `DispatchDbTest` 的所有用例都以 ADMIN 身份执行（`backend/evr-app/src/test/java/hk/evr/app/DispatchDbTest.java:113-117`），绕过了数据范围注入。

---

## 二、阻断问题（必须修复，修复后复审）

### B-1 数据范围片段限定名与 SQL 别名不一致 → 非 ADMIN 用户普遍 500

设计 §5.3 的 scope 片段以「别名或表名」作限定前缀（`backend/evr-common/src/main/java/hk/evr/common/scope/ScopeSpec.java:43-45`），但 M2 多个语句给资源表起了别名却没在 `@DataScope` 上声明 `alias`，注入后 SQL 直接语法错误：

| 文件与行 | 问题 |
|---|---|
| `backend/evr-infra/src/main/java/hk/evr/infra/mapper/OrderMapper.java:25-31` | `ORDER_VIEW` 把 `rental_order` 起别名 `o`，`selectScopedById` 未声明 `alias="o"`；ORDER 的 DEPT / DEPT_DOWNSTREAM 片段引用 `rental_order.*` → `invalid reference to FROM-clause entry` |
| `backend/evr-infra/src/main/java/hk/evr/infra/mapper/AssignmentMapper.java:24-31`、`backend/evr-infra/src/main/java/hk/evr/infra/mapper/AssignmentMapper.java:38-44` | `ASSIGN_VIEW` 别名 `a/o/r/p/op`，`selectScopedById/byOrder/byRequirement` 均无 `alias` |
| `backend/evr-infra/src/main/java/hk/evr/infra/mapper/AssignmentMapper.java:99-107` | `hoseWorkers/countHoseWorkers` 的 SQL 里**根本没有 assignment 表**，却套 ASSIGNMENT 片段（引用 `assignment.dept_id`）→ 必然语法错误 |
| `backend/evr-infra/src/main/java/hk/evr/infra/mapper/DepartmentTaskMapper.java:23-24`、`backend/evr-infra/src/main/java/hk/evr/infra/mapper/DepartmentTaskMapper.java:38-44`、`backend/evr-infra/src/main/java/hk/evr/infra/mapper/DepartmentTaskMapper.java:68-70` | `TASK_VIEW` 别名 `t/o`，`selectScopedById/byOrder` 无 `alias="t"` |

**影响**：销售/财务/四部门查看订单详情（`GET /api/v1/orders/{id}` 走 `OrderService.get` → `orderRepository.get` → `selectScopedById`）500；OPS 成员派工看板/派工详情 500；四部门任务列表与确认 500。异常最终被 `backend/evr-common/src/main/java/hk/evr/common/errors/GlobalExceptionHandler.java:79-83` 兜底成 `SYS_500_INTERNAL`。

**修改建议**：
1. 给上述注解补 `alias = "o" / "a" / "t"`（与 SQL 别名一致）；
2. `hoseWorkers/countHoseWorkers` 改写 SQL 为 `... FROM assignment_hose_worker h JOIN assignment a ON a.id = h.assignment_id ...` 后在 `@DataScope` 用 `alias="a"`，或改 `@NoDataScope` + 服务层先做 `dispatchRepository.get(assignmentId)` 校验（后者已在 `removeHoseWorker` 使用）；
3. 补最小回归：以 SALES-M、TOW-H、OPS-M 身份各跑一条读接口，断言不是 500（期望 200 或 403）；
4. 建议在 `StartupGuard` 增加"语句别名 vs 片段限定名"的静态自检，避免同类问题在第 3 个里程碑再犯。

### B-2 `23P01` 兜底路径缺少 SAVEPOINT → 并发冲突必然 500 而非 409

`backend/evr-app/src/main/java/hk/evr/app/service/BookingService.java:47-60`（维修路径 `backend/evr-app/src/main/java/hk/evr/app/service/BookingService.java:66-79` 同款）：

```java
} catch (DataIntegrityViolationException e) {
    if (isExclusionViolation(e)) {
        throw conflictError(label, dispatchRepository.conflicts(...), range); // ← 事务已中止
    }
```

PostgreSQL 语句出错后整个事务进入 aborted 状态，此处的回查会抛 `25P02`（实测 `UncategorizedSQLException`），最终返回 500，而不是 `BIZ_409_SLOT_CONFLICT`。这与设计 §3.10 第 3 点、B-06 表明确要求的 *"必须先 `ROLLBACK TO SAVEPOINT` 再回查，否则 25P02"* 相反；类头注释（`backend/evr-app/src/main/java/hk/evr/app/service/BookingService.java:21-24`）声称"语义与 savepoint 等价且更简单"，实测不成立。

**影响**：正是"两个 Operation 同时给同一台车派单"这一核心竞态（X-01/X-02）的兜底路径失效——预检通过后并发插入的那一方拿到 500，前端无法给出"与哪张单冲突"。

**修改建议**：
1. 按设计在插入前 `SAVEPOINT sp_booking`，捕获 `23P01` 后 `ROLLBACK TO SAVEPOINT sp_booking` 再查冲突（`backend/evr-app/src/main/resources/db/migration/V3__m2_dispatch.sql:290-294` 的排他约束本身是对的，问题只在 Java 侧处理）；
2. 或把"冲突回查"放到 `Propagation.REQUIRES_NEW` 的独立事务；
3. 补 B-06 表里 `40001`/`40P01` 的重试包装（当前完全没有，死锁/序列化失败直接 500）；
4. 补并发集成测试：两个线程同时派同一泵車同一时段，断言恰一个成功、另一个 `BIZ_409_SLOT_CONFLICT`。

### B-3 四部门会签（T12–T16）在真实角色下不可用，且完成判定可提前放行

三处独立缺陷叠加，任一都会让会签失效：

1. **完成判定被数据范围收窄**：`backend/evr-app/src/main/java/hk/evr/app/service/DepartmentTaskService.java:107` 用 `countPending(orderId)`，而 `backend/evr-infra/src/main/java/hk/evr/infra/mapper/DepartmentTaskMapper.java:103-105` 带 `@DataScope(DEPARTMENT_TASK, TASK_READ)`。四部门只有 `task:read=DEPT`（`backend/evr-app/src/main/resources/db/migration/V4__seed_m2.sql:137-144`），片段为 `owner_dept_id = 本部门` → **本部门最后一条任务确认后计数即为 0 → 订单直接进 READY**。TC-401/AC-10"仅 3 个部门确认仍停 S6"必然失败。
2. **跨权限调用**：同一方法 `backend/evr-app/src/main/java/hk/evr/app/service/DepartmentTaskService.java:95`（HOSE 校验）与 `backend/evr-app/src/main/java/hk/evr/app/service/DepartmentTaskService.java:108`（回写派工状态）调用 `dispatchRepository.get/byOrder`，需要 `dispatch:read`；四部门未被授予该权限 → 403。探针实测确认（当前先被 B-1 的语法错误拦截，修好 B-1 后将变为 `SEC_NO_PERMISSION`）。
3. **状态推进权限缺位**：`backend/evr-app/src/main/java/hk/evr/app/service/DepartmentTaskService.java:113` 调 `orderRepository.updateStatus` → `backend/evr-infra/src/main/java/hk/evr/infra/mapper/OrderMapper.java:83-89` 要求 `order:update`；四部门只有 `order:read` → 403。

**修改建议**：
- 会签聚合类查询（`countPending` / 期望任务数 / 四部门齐备判定）改用 `@NoDataScope` 的专用语句 + 服务层已存在的 `assertOwnDept`（`backend/evr-app/src/main/java/hk/evr/app/service/DepartmentTaskService.java:150-157`）保证越权不可发生；**不要**把"内部聚合"套在请求者部门范围上。
- 订单状态推进改由系统级语句（`ORDER_SYSTEM` 权限码或独立 mapper 方法）执行，避免要求四部门具备订单编辑权。
- 派工/需求行读取改为不依赖 `dispatch:read` 的专用方法（或按需捕获权限缺失）。
- 补集成测试：TOW/BLD/HOSE/WH 四个真实账号依次确认，第 3 个确认后仍 S6，第 4 个后 S7（TC-401/AC-10）。

### B-4 T17a 未实现，`reroute_count` / `round_no` 缺失 → 可"原地重提"绕过会签

- `backend/evr-domain/src/main/java/hk/evr/domain/order/OrderAction.java:33-35` 声明了 `ASSIGN_RESUBMIT`（T17a），但全仓无任何调用点（`grep ASSIGN_RESUBMIT` 仅定义处）——T17a 事实上未实现。
- `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:325-357` 只要订单是 `ASSIGNED` 即可再次通过，不校验"自驳回起是否有实质变更（機手/泵車/时段/駁喉人数）"。部门驳回后 Operation 可立即原样重提 → 直接违反 requirements §5.4「禁止以原地重提绕过会签」与 AC-25。
- `backend/evr-app/src/main/resources/db/migration/V3__m2_dispatch.sql:316` 的 `reroute_count` 全仓从未写入（`grep reroute_count` 仅建表与实体），"驳回 3 次标红升级"无法实现；`approval_instance/approval_task` 表未建，`backend/evr-app/src/main/resources/db/migration/V3__m2_dispatch.sql:449` 的 `approval_task_id` 无 FK，`round_no` 无载体。

**修改建议**：按 §6.1/§6.2 落地 `ASSIGN_RESUBMIT`（守卫 `ASSIGNMENT_CHANGED_SINCE_REJECT`、作废旧实例、`round_no+1`、`reroute_count+1`），并补 AC-25 两条负向断言（无变更重提被拒 / 有变更重提重开会签）。

### B-5 缓冲分钟由客户端控制且无校验 → 可用负值缩小占用窗口绕过排他约束

- `backend/evr-app/src/main/java/hk/evr/app/api/dto/OrderDtos.java:230-231`：`bufferBeforeMin/bufferAfterMin` 无 `@Min/@Max`。
- `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:209-212`（派工）与 `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:263-266`（改派）直接采用客户端值。
- `backend/evr-domain/src/main/java/hk/evr/domain/dispatch/OccupiedRange.java:33-41` 不做下限/时长校验。

**后果**：传负值（如 −240）可让 `resource_booking.occupied` 小于真实作业窗口，两台车/两名機手在同一真实时段被派给两单而排他约束不触发；也可传 0 让"缓冲"名存实亡，与 M-04 口径无从审计。这是"排他约束是唯一无竞态方案"前提下的直接绕过面。

**修改建议**：缓冲一律服务端决定（`dict_item('DEFAULT_BUFFER')` / 转场矩阵，见 M-04），DTO 删除或仅保留"申请值"；`OccupiedRange.of` 增加 `buffer >= 0` 与最短占用时长断言；最终采用值写审计。

### B-6 駁喉工写入越权（`addHoseWorker` 未校验派工可见性）

`backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:576-589`：只 `operatorRepository.get(...)` 校验機手存在，随后直接 `INSERT assignment_hose_worker`，**没有**校验 `assignmentId` 是否属于当前用户可见订单/需求行；对照 `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:592-595` 的 `removeHoseWorker` 是有 `dispatchRepository.get(assignmentId)` 的。任何持有 `hose:assign` 的账号可对任意订单、任意派工写入/改变駁喉工配置（影响 T14「駁喉工人数 ≥ 需求」的会签依据）。

同时存在反向缺陷：该方法要求 `operator:read`（`backend/evr-infra/src/main/java/hk/evr/infra/repository/OperatorRepository.java:82-85` 走的都是 `OPERATOR_READ`），而 HOSE 角色未被授予 `operator:read`（`backend/evr-app/src/main/resources/db/migration/V4__seed_m2.sql:137-149`）→ HOSE 实际无法派工（403），但一旦为其补上 `operator:read` 就越权成立。

**修改建议**：入口统一先 `dispatchRepository.get(assignmentId)`（并补 `assertOrderVisible`），再校验"该派工所属订单状态允许改派工"；機手档案读取改为不做数据范围的轻量存在性校验（`@NoDataScope` + 只返回必要字段）；补越权负向用例。

---

## 三、重要问题（须在 M2 收口前处理）

### I-1 T17 驳回只作废本部门任务，其余部门任务僵留

`backend/evr-infra/src/main/java/hk/evr/infra/mapper/DepartmentTaskMapper.java:93-96` 的 `voidPendingByOrder` 带 `@DataScope(TASK_APPROVE)`，UPDATE 会被追加上 `owner_dept_id = 本部门` → 只作废驳回部门自己的任务，其他三部门的 PENDING 记录保留，订单已回 S5。设计与 NB-04 要求"全量作废"。结果是：看板出现僵尸待办、其他部门点确认得到 409、审计上无法区分"作废"与"未处理"。
**建议**：改为 `@NoDataScope` 的订单级作废语句（服务层已用 `assertOwnDept` 把关），并断言作废条数 = 本轮 PENDING 数。

### I-2 T10/T11 需求行口径与 DC-08 不一致（含 CANCELLED 行）

- `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:376-378` 无差别把**所有**需求行（含 `CANCELLED`）改回 `PENDING` → 复活已取消的需求行。
- `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:339-344` 对**所有**需求行（含 `CANCELLED`）要求"已派满" → 只要有一行被取消，T10 永久 422，订单卡死在 S5。
- 与设计 §6.1 DC-08「全部**非 CANCELLED** 需求行」、§5.1「全取消自动 X1」不符。
**建议**：`approve`/`reject` 统一使用 `status <> 'CANCELLED'`；全取消时按设计转 `CANCELLED`。

### I-3 `seq_no` 生成无并发保护，X-09 未落地

`backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:218` `maxSeq + 1` 无行锁，`backend/evr-infra/src/main/java/hk/evr/infra/mapper/AssignmentMapper.java:51-54` 无 `FOR UPDATE`；并发接力派工撞 `backend/evr-app/src/main/resources/db/migration/V3__m2_dispatch.sql:409` 的 `uq_assignment_seq` → 23505 未翻译 → 500。`ErrorCode.BIZ_409_DUPLICATE_ASSIGNMENT` 已定义但全仓未使用（X-09 应有明确业务码）。
**建议**：按 `(requirement_id, pump_id)` 加锁取号（`SELECT ... FOR UPDATE` 或 advisory lock），冲突翻译成 `BIZ_409_DUPLICATE_ASSIGNMENT`。

### I-4 缓冲语义与 M-04「单向取大」相反，且未接配置字典

`backend/evr-domain/src/main/java/hk/evr/domain/dispatch/OccupiedRange.java:33-41` + `backend/evr-app/src/main/java/hk/evr/app/service/BookingService.java:52-53`：两端各加缓冲后写入 `occupied`，排他约束比较的是"双端已加缓冲"的区间，等效于 **前单 after + 后单 before 相加**。默认 30/30 时，相邻的 08–12 与 12–16 直接判冲突（需空 60 分钟），正是 M-04 要消除的"单车日容量被压到 1 单"。另外 `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:69-70` 用 `@Value` 硬编码默认缓冲，`backend/evr-app/src/main/resources/db/migration/V4__seed_m2.sql:74-77` 种下的 `DEFAULT_BUFFER` 字典与 `site_transfer_matrix` 均未被读取。
**建议**：先与产品确认 M-04 的最终口径（若确为单向取大，需把"原始窗口"与"缓冲需求"分开存储，排他约束不能直接比较双端已加缓冲的区间），再统一 `dict_item` / 转场矩阵取值；当前实现至少要补一条"相邻两单在默认缓冲下可派"的用例并给出业务结论。

### I-5 缺口计算口径偏离 §3.12 / B-12，且告警不自愈

- `backend/evr-infra/src/main/java/hk/evr/infra/mapper/ShortageMapper.java:32-33`：只统计 `requirement.status = 'PENDING'` 且订单状态白名单 → **已派工但未派满**的需求从缺口里消失（设计是 `r.status <> 'CANCELLED'`、订单 `NOT IN (CANCELLED,VOID,CLOSED)`）。
- 可用量只数 `admin_status = 'ACTIVE'`（`backend/evr-infra/src/main/java/hk/evr/infra/mapper/ShortageMapper.java:25`、`backend/evr-infra/src/main/java/hk/evr/infra/mapper/PumpMapper.java:130-137`），与 B-12「`<> 'DISABLED'`」不一致（维修锁定的车被算作不可用 → 缺口虚高）。
- `backend/evr-app/src/main/java/hk/evr/app/service/ShortageService.java:35-38` 只在 `gap > 0` 时 upsert，缺口消失后旧告警（`gap>0`、`level=HIGH`）永久残留；`backend/evr-app/src/main/java/hk/evr/app/service/ShortageService.java:34` `gap > 1` 才置 HIGH，与"有缺口即告警"不一致。
**建议**：按设计统一需求/可用口径；`gap<=0` 时置 `gap=0`（或在查询侧过滤 `updated_at`）；`level` 用 `gap>0`。

### I-6 维修工单把"计划维修"立即转成 V-01 永久不可用

`backend/evr-app/src/main/java/hk/evr/app/service/PumpService.java:174-177`：只要建维修工单就把 `admin_status` 置 `MAINTENANCE_LOCK`，即使维修在两周后。设计 B-12 明确"维修/已派/作业中一律由 `resource_booking` 判定，`admin_status` 只表人工永久停用"，否则会把明天的车今天锁死（TC-X06/TC-313 场景会误拦）。`backend/evr-app/src/main/java/hk/evr/app/service/PumpService.java:196-203` 又在任一工单 DONE/CANCELLED 时无条件解锁，忽略其他未完成工单。
**建议**：取消 `MAINTENANCE_LOCK` 的自动置位（或仅在"当前时间落在维修区间"时使用派生视图 `v_pump_live_status`）；解锁改为"该车无未完成且未结束的维修 booking"。

### I-7 订单详情对非 OPS 角色不可用（权限串味）

`backend/evr-app/src/main/java/hk/evr/app/service/OrderService.java:84-98` 在返回详情时调用 `dispatchRepository.byOrder`（需 `dispatch:read`）。四部门、财务只有 `order:read`（`backend/evr-app/src/main/resources/db/migration/V4__seed_m2.sql:137-163`）→ 即使修好 B-1，这些角色打开订单详情仍 403。会签、Invoice 前置都依赖订单详情。
**建议**：订单详情中的派工摘要改为可选装配（无权限时不返回该段或返回空集），或为只读场景引入不带数据范围限制的投影查询（订单可见性已由订单本身决定）。

### I-8 M-07 一致性兜底不完整

- `backend/evr-app/src/main/resources/db/migration/V3__m2_dispatch.sql:520-531` 只校验 booking 的类型/`source_id`/非空，**不校验 `occupied` 与需求行 `window_start_at/window_end_at` 一致** → 可以持有一个 1 分钟窗口或跨日错窗的 booking 而通过；`work_date` 只与需求行比对（符合 NI-03），但与 booking 无关联校验。
- 触发器只挂在 assignment 侧（`backend/evr-app/src/main/resources/db/migration/V3__m2_dispatch.sql:535-538`），直接 `UPDATE resource_booking SET occupied=...` 不受任何约束 → 两真源可漂移。
- 设计要求的 `v_assignment`（对外唯一读视图，含 buffer 快照与 `pump_admin_status`）、`v_pump_live_status`、每日一致性任务（三类差异 HIGH 告警）均未落地；`backend/evr-app/src/main/resources/db/migration/V3__m2_dispatch.sql:391-392` 的 `pump_booking_id/operator_booking_id` 缺 M-07 要求的 `UNIQUE`。
**建议**：补 bookmarking 侧触发器（`BEFORE UPDATE OF occupied ON resource_booking`）或把 booking 的更新收口到 `BookingService` 并加"只能 RELEASE"的语句约束；补视图与一致性任务（可放 M3，但需在 M2 文档/清单显式登记为未完成项）。

### I-9 审计与可追溯缺口

- 黑名单覆盖（H-02 放行）只写 `override_flags/override_reason`（`backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:466-482`），未写审计日志/`order_state_transition`，不满足 AC-05「绕过即必填且写审计」。
- `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:316` 写入 `action_code = "CANCEL_ASSIGNMENT"`，不在 T01–T40 迁移表内，状态流水与需求编号失联。
- `reject`（T11）未记录"退回项（機手/泵車/时段）"（T11 必填项）；`approve` 未记录通过依据。
- assignment 直接置 `RELEASED` 只写 `assignment` 审计，未进 `order_state_transition`。

### I-10 事务边界与自调用

- `backend/evr-app/src/main/java/hk/evr/app/service/BookingService.java:82-94` 的 `release/releaseAssignment/releaseMaintenance` 无 `@Transactional`，正确性依赖调用方事务；一旦被非事务路径（如未来移动端补录）调用，会出现"派工已释放、订单未推进"的部分提交。
- `backend/evr-app/src/main/java/hk/evr/app/service/BookingService.java:36-43` 的 `holdPump/holdOperator` 各自 `@Transactional` 并调用同类私有 `hold`（当前无自调用问题，但接口语义上"两条 booking 必须同事务"应显式由一个事务方法表达）。
**建议**：占用变更收口为 `BookingService` 上唯一的 `@Transactional` 门面（`holdBoth` / `releaseBoth`），内部私有方法不加事务注解。

### I-11 `owner_dept_id` 语义未按 NB-01 实现

`backend/evr-app/src/main/resources/db/migration/V3__m2_dispatch.sql:318` 允许为空，但代码里 `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:230-232` 与 `backend/evr-app/src/main/java/hk/evr/app/service/OrderService.java:136-137` 一律写 OPS，流转时又原样回写（`updateStatus(... owner.getOwnerDeptId() ...)`），会签期间也未置 NULL → "当前待办部门"无法用于待办/看板，"我的待办"与 SLA 统计将失真。
**建议**：状态机推进时按目标状态写入责任部门（会签期间 NULL），并在设计文档中固化为守卫的一部分。

---

## 四、建议（可排期，不阻断）

| 编号 | 内容 |
|---|---|
| S-1 | `backend/evr-domain/src/main/java/hk/evr/domain/dispatch/DispatchRules.java:40-54` 的 `required` 由 `inspectionRequired = needInspection \|\| site.requiresInspection` 传入（`backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:447-464`），把"地盤要求驗機"当成"機手证件必检"开关；ST-02（不要求驗機）因此完全不校验证件。H-03 的触发条件需产品确认（建议用独立的"证件要求"字段）。 |
| S-2 | 同一方法要求"所有证件都未过期"（`backend/evr-domain/src/main/java/hk/evr/domain/dispatch/DispatchRules.java:48-52`），一个機手持多类证件时会被旧证误拦；建议按 `license_type` 取各自最新有效期判定。 |
| S-3 | 候选的 `next_busy_at` 语义与设计相反：`backend/evr-infra/src/main/java/hk/evr/infra/mapper/PumpMapper.java:76-78` 取"与本窗口重叠的占用"，设计是"窗口之后的下一次占用（`occupied > 上界`）"。 |
| S-4 | X-06 拖车时间校验取全订单最早的 `window_start_at`（`backend/evr-app/src/main/java/hk/evr/app/service/DepartmentTaskService.java:86-93`），多需求行/多日订单会误判；应取该任务所属派工的需求行窗口。 |
| S-5 | `backend/evr-domain/src/main/java/hk/evr/domain/order/OrderAction.java:20-23` 的 `CANCEL` 缺 S1(`NEW`) 出边，与 T07「S1,S3–S7」不符；`OrderFsmTest` 只抽查 5 条，未实现设计 §6.1 第 1 点要求的"T01–T40 全量映射 + 非终态必有出边"穷举断言。 |
| S-6 | 结构与重复：`backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java` 641 行混装候选/写入/约束/映射，建议拆查询与命令两侧；冲突预检存在两份（`backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:216`、`backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:497-511` 与 `backend/evr-app/src/main/java/hk/evr/app/service/BookingService.java:47`），保留一处即可；`ErrorCode.BIZ_409_DUPLICATE_ASSIGNMENT` 定义未用；`backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:553-560` 在 `workStartAt` 为空时静默返回空 `busyFrom/busyTo`。 |
| S-7 | `backend/evr-infra/src/main/java/hk/evr/infra/mapper/DepartmentTaskMapper.java:27-36` 的 `DO UPDATE` 会把 `VOIDED` 复活为 `PENDING`，但不清 `version`；建议显式注释"复活语义"并补 T17→T17a 复活用例。 |
| S-8 | `OccupiedRange.of(workDate, from, to, ...)` 未校验 `timeFrom == timeTo`（被当作 24 小时跨零点）；建议显式拒绝或加注释，并在需求行录入侧加 CHECK。 |

---

## 五、M2 验收用例覆盖缺口（对照 docs/test-cases.md）

| 缺口 | 现状 | 应补 |
|---|---|---|
| 全量用例均在 ADMIN 身份下执行 | `backend/evr-app/src/test/java/hk/evr/app/DispatchDbTest.java:113-117` | TC-316、TC-P02/P03/P08 的 403 断言；四部门真身份（TOW-H/BLD-H/HOSE-H/WH-H）跑 TC-401/402 |
| 并发/竞态 | 只有串行预检（`backend/evr-app/src/test/java/hk/evr/app/DispatchDbTest.java:204-222`） | 设计 §3.11「候选 ok 必成功 / not ok 必 409」对照断言；两线程同车同时段（B-2）；`40001/40P01` 重试 |
| T17a / AC-25 | 无 | `round_no/reroute_count` 递增、无变更重提被拒、有变更重提重开会签 |
| 改派（TC-X03） | 无 | PATCH 改期释放旧 booking、历史保留 1 条 RELEASED |
| X-09 重复派工 | 无 | 同需求行同车同 seq 撞唯一键 → 明确业务码 |
| 跨零点夜班 | 仅纯函数 `OccupiedRangeTest` | 落库级用例（`timeTo < timeFrom` + 缓冲），验证 `work_date` CHECK 与排他约束 |
| 非法缓冲 | 无 | 负数/超大缓冲被拒（B-5） |
| 越权写入 | 无 | 非可见订单的 `addHoseWorker` 被拒（B-6）；部门用户读订单返回 403 而非 500（B-1） |
| 缺口口径 | 仅"需求 6 / 可用 3"正向（`backend/evr-app/src/test/java/hk/evr/app/DispatchDbTest.java:314-333`） | 已派工未派满仍计入需求；缺口消失后告警收敛（I-5） |

---

## 六、复审通过条件

1. B-1 ~ B-6 全部修复，且每项带一条可重复的集成测试（非 ADMIN 身份 + 并发 + 会签真身份）；
2. `mvn test` 全绿的前提下，新增用例必须包含至少 5 条负向断言（越权、并发、非法缓冲、原地重提、跨部门确认）；
3. I-1 ~ I-5 给出修复或"明确延后 + 文档登记 + 影响面说明"（I-1/I-2/I-3 建议随 B 系列一起修，属数据一致性范畴）；
4. 设计与实现偏差（`v_assignment`/`v_pump_live_status`/`approval_instance`/`round_no`/`reroute_count`/`site_transfer_matrix`）在 tech-design 或 M2 交付清单中显式登记状态，避免"文档写了、代码没有"。

> 说明：本报告只做审查与建议，未改动任何业务代码；用于取证的临时探针测试未提交，工作区仓库仍保持在 `main` 分支。
