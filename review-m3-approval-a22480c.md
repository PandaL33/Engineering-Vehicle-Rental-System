# M3 审批引擎与会签迁移 复审报告（提交 a22480c，对比 d775300）

| 项 | 内容 |
|---|---|
| 复审对象 | `a22480c`（父 `d775300`），分支 `trae/agent-66d37dd4ac06c271`，52 文件 +3002/−236 |
| 复审范围 | 用户列出的 6 个取证方向（审批引擎一致性、会签迁移、接口与归属、鉴权与 scope、M2 两项遗留、真实角色测试） |
| 执行 | `mvn -pl evr-app -am test` → **63 项全绿**（`ApprovalDbTest` 7、`DispatchDbTest` 17、`ScopeQualifierStaticTest` 2、`SchemaGuardTest` 5） |
| 方式 | 代码 + SQL + 测试断言 + 前端调用链交叉核对；对关键怀疑点另写临时探针在真 PG16 实测（未提交、已删除） |

## 结论

**不通过。** 有 1 项阻断：**待办中心（审批中心）通过会签的路径绕过了部门业务的硬校验（X-06/X-07），且不联动 `department_task` 执行记录**，导致「会签通过但拖车时间/駁喉人数从未校验」与「执行记录永久停在 PENDING、事后无法确认」。这正是新前端默认走的路径（`ApprovalsView.vue` 直接调 `/approvals/tasks/{id}/approve`），而现有测试全流程用的是部门任务页路径，所以没暴露。

其余 5 个方向基本达标：审批引擎口径（expected 同源、findInFlight 含 ESCALATED、EXPIRED 计数、行锁、NB-02 AFTER_COMMIT、NC-01 resume）经代码与测试逐条确认闭合；会签迁移的作废/轮次对齐正确；归属与代审实现干净；scope 与 SchemaGuard 登记到位；M2 两项遗留已收。

### 阻断实证（探针输出，真 PG16）

```
PROBE_M3_CENTER_APPROVE=ALLOWED hoseWorkers=0        ← 駁喉人数 0 仍可通过 HOSE 会签（X-07 被绕过）
PROBE_M3_DEPT_TASK_STATUS=PENDING                    ← 执行记录仍 PENDING
PROBE_M3_APPROVAL_TASK_STATUS=APPROVED               ← 审批事实已 APPROVED（两真相源分叉）
PROBE_M3_DEPT_CONFIRM_AFTER=BizException :: 該審批任務已被處理，請刷新   ← 事后无法补确认，且文案误导
```

---

## 一、阻断问题

### B-1 审批中心路径绕过 X-06/X-07 且不同步执行记录

| 位置 | 问题 |
|---|---|
| `backend/evr-app/src/main/java/hk/evr/app/service/ApprovalService.java:121-174` | `decide()` 只校验实例状态、驳回原因、任务 CAS；**没有**任何部门业务前置校验，APPROVED 分支只更新 assignment/order（`:177-196`），不碰 `department_task` |
| `backend/evr-app/src/main/java/hk/evr/app/service/DepartmentTaskService.java:120-141` | X-06（拖车时间早于整单最早开工）与 X-07（駁喉人数 ≥ 需求）只写在这里，即只有「部门任务页确认」才校验 |
| `frontend/src/views/ApprovalsView.vue:114-122`、`frontend/src/api/approvals.ts:58-70` | 待办中心一键通过直接调 `/approvals/tasks/{id}/approve`，不经过 `DepartmentTaskService.confirm` |
| `ApprovalService.java:177-196`（`applyCountersignApprove`） | 会签完成只更新 `assignment`→`DEPT_CONFIRMED` 与订单 S6→S7，`department_task` 保持 `PENDING` |

**影响**：① P0 硬约束 X-06/X-07 可在主流程被完全绕过（拖车晚于开工、駁喉工不足都能签过）；② 执行记录与会签进度分叉，看板显示"未确认"、部门再点确认报 409（文案还错报"已被处理"）；③ AC「四部门会签全流程」实际上只在测试用的部门任务页路径成立。

**修法（两处都必须补）**：
1. 把 X-06/X-07（以及后续 T12–T15 的其他前置校验）抽成 `DepartmentTaskGuards.check(DepartmentTaskRow)`，在 `ApprovalService.decide()` 的 APPROVED 分支按 `task.getDeptCode()` 找到对应执行记录后调用；校验失败抛原业务码（`BIZ_422_X06_TOW_TIME_CONFLICT` / `BIZ_422_X07_HOSE_SHORT`），并阻止审批事实落库（必须在 `decideIfPending` 之前校验，否则会出现"已批但校验失败"）。
2. `decide()` 判定通过后同步执行记录：`department_task` 同部门同轮次置 `CONFIRMED`（或改为**不落库状态**、由 `approval_task` 派生展示值——更彻底，避免双真相源）。同时修正 `resolveApprovalTask` 的报错文案，区分"已在審批中心通過"与"已被其他請求處理"。
3. 补一条测试：以 `approvalService.decide` 走完四部门会签，断言 X-07 不足被拒、`department_task` 与 `approval_task` 状态一致。

---

## 二、其余五个方向逐条核对（均达标，附证据）

### ① 审批引擎与 §6.2/§3.8 一致性 — 达标

| 口径 | 证据 |
|---|---|
| expected 与实建任务同源 | `ApprovalEngine.java:76-80` 构造期断言 `plan.size() == node.expectedTaskCount()`；`ApprovalNode.java:73-75` 会签＝部门数、串签恒 1；`openCountersign` 的 plan 直接由 `node.deptCodes()` 生成（`:50-54`）；V8:8 注释与 `expected_task_count` 列（V8:20/54-55）同源 |
| `findInFlight` 含 ESCALATED | `ApprovalMapper.java:38-43` `status IN ('PENDING','ESCALATED')`；`ApprovalInstanceRepository.java:23-35`；`countInFlightByOrder` 同口径（`:56-58`） |
| EXPIRED 计数口径 | `ApprovalTaskMapper.java:51-56` `alive = APPROVED+PENDING+REJECTED`，`expired` 单列；`ApprovalCounts.java:47-57` `complete=approved==expected`、`needsEscalation=!complete && alive<expected` |
| `decide` 行锁 | `ApprovalService.java:126` `instances.selectForUpdate`；任务侧另有 CAS（`ApprovalTaskMapper.java:59-66` 仅 `status='PENDING'` 可更新，0 行→409） |
| 缺签升级走 AFTER_COMMIT 独立事务（NB-02） | `ApprovalService.java:166-170` 只发布事件；`ApprovalEscalationListener.java:20-23` `@TransactionalEventListener(AFTER_COMMIT)`；`ApprovalService.java:224-227` `REQUIRES_NEW`；`escalate` SQL 只允许 `PENDING→ESCALATED`（`ApprovalMapper.java:66-69`），重复升级抛错被捕获（`:230-236`） |
| resume 真恢复并可继续审批（NC-01） | `ApprovalService.java:252-283`：ESCALATED→PENDING、`findExpiredOrOrphan` 重派并保留 `original_assignee_id`、`repair_count+1`；`ApprovalDbTest.expiredTaskEscalatesAndResumeReassignsIt`（`:232-275`）断言 ESCALATED→outbox 1 条→升级后审批被拒 `BIZ_409_INSTANCE_ESCALATED`→resume 后 PENDING/repair=1/重派→继续审批到 READY |

### ② 会签迁移 — 达标（执行记录状态同步问题见 B-1）

- `department_task` 退化为执行记录：V8:113-119 建 `fk_dept_task_approval`；`DispatchService.java:602-633` 按 `approval_task` 的部门映射写 `approval_task_id`；判定逻辑全部走 `approval_task`（`ApprovalService.java:145-173`）。
- 驳回只作废未决：`ApprovalTaskMapper.java:68-71` `voidPendingOf` 仅 `PENDING→VOIDED`（保留 APPROVED/REJECTED 审批事实）；执行记录按轮次全量作废且保留那条 REJECTED（`DepartmentTaskMapper.java:114-120`，`status IN ('PENDING','CONFIRMED')`）。
- T17a 两轮重提无唯一键冲突：V8:60-70 删掉订单维度 `uq_approval_round`，改为 `uq_instance_round`（含 `round_no`）与 `uq_instance_open`（仅 PENDING）；`ApprovalDbTest.rejectAndResubmitTwiceBumpsRoundWithoutUniqueViolation` 连续两轮通过。
- 轮次共用不会错位：`DispatchService.java:427-429` 会签沿用 AP-2 的 `roundNo`；`ApprovalEngine.java:59-64` AP-2 用 `maxRoundByOrder+1`，同一轮的 AP-2 与 AP-3~6 共享轮号；`DepartmentTaskService.currentRoundNo`（`:195-198`）与执行记录 `round_no` 同源。实测两轮后 `round_no` 严格递增且无 23505。

### ③ 接口与归属 — 达标

- ActionGuard 覆盖决定动作：`approve/reject` 共用 `decide()` → `ActionGuard.claimApprovalTask`（`ApprovalService.java:124`、`ActionGuard.java:50-77`）；`DepartmentTaskService.confirm/reject` 也走同一 Guard（`:113-114`、`:155-156`）；`resume` 用「ADMIN 或本部门负责人」判定（`ApprovalService.java:260-264`）。
- 代审仅 ADMIN 且原因必填：`ActionGuard.java:58-70`（非本人时仅 `ctx.isAdmin()` + 非空 `proxyReason`，否则 `BIZ_422_PROXY_REASON_REQUIRED`）；DB 侧双重保障 `ck_approval_task_proxy`（V8:101-103）；`ApprovalDbTest.actionGuardRejectsNonAssigneeAndProxyNeedsReason` 覆盖。
- actor/assignee 语义：`decideIfPending` 写 `updated_by = actor`，`assignee_id` 保留归属人，`is_proxy/proxy_reason` 落库（`ApprovalTaskMapper.java:59-66`）；审计动作名区分 `approval.decide.proxy`（`ApprovalTaskRepository.java:53-55`）。
- 越权 403 无字段：`new BizException(ErrorCode.SEC_TASK_NOT_ASSIGNED)` 无 message、无 details（`ActionGuard.java:76`）。

### ④ 鉴权与 scope — 达标（有一处登记缺口见 R-3）

- 三个路由均 `@RequirePermission` + `@DataScope`（`ApprovalController.java:55-86`），`ApiGuardVerifier` 通过。
- `approval_task/approval_instance` **未**进 `Resource` 枚举，按设计以「assignee + ActionGuard」兜底，mapper 显式 `@NoDataScope` 并写明理由（`ApprovalTaskMapper.java:16-25`）——属有意豁免，但建议在 §5.3 文档登记该豁免，避免后人误加片段。
- SchemaGuard 已登记：`required-objects.txt:96-128` 覆盖 `approval_instance/approval_task`、5 个 CHECK、`fk_dept_task_approval`、`department_task.approval_task_id`。
- 待办只返回本人可决：`ApprovalTaskMapper.java:43-46`（`assignee_id = 本人 AND status='PENDING'`）；`ApprovalDbTest.inboxOnlyShowsOwnPendingTasks` 断言 HOSE 负责人只看到自己那一条、TOW 负责人只看到 TOW。

### ⑤ M2 两项遗留 — 达标

- 候选三类字段泵车/机手同口径：`PumpMapper.java:85-100` 与 `OperatorMapper.java:67-80` 均产出 `conflict_type`（OVERLAP/GAP）、`required_gap_min`、`actual_gap_min`（相邻且不实重叠的最近距离，`GREATEST` 取方向）；DTO 透出（`DispatchService.java:194-197`、`:222-227`）。
- `ScopeQualifierStaticTest` 反向断言确实能拦住上次两起事故：对 SELECT 要求出现 `FROM|JOIN|USING <table>`、对 UPDATE 要求 `UPDATE <table>`（测试 `:178-196`）。上次形态 `SELECT * FROM pump_status_log` + `@DataScope(PUMP)` 会命中"SQL 並未訪問該表"；XML mapper 另加 `xmlMappersFollowSameScopeRules`（`:78-118`）并以 `checked > 0` 防止空覆盖，`ScopeQualifierStaticTest` 现为 2 个测试且通过。

### ⑥ 真实角色测试 — 达标

`ApprovalDbTest`（7 项，全部真实员工号身份）：四部门全流程（4/4 后 APPROVED→READY、assignment DEPT_CONFIRMED、执行记录挂 `approval_task_id`）、待办隔离、驳回+两轮重提、EXPIRED→升级→resume→继续审批、SLA 扫描升级、AP-2 单审通过/驳回、代审与越权。加上 `DispatchDbTest` 17 项，共 63 项全绿。

---

## 三、重要问题（不阻断，但建议 M3 收口前处理）

| 编号 | 问题 | 位置 | 建议 |
|---|---|---|---|
| R-1 | AP-3~6 的 SLA 硬编码 **2 小时**，四部门 2 小时内未齐签即 EXPIRED→ESCALATED，生产上会大量落入人工 resume | `ApprovalNode.java:22`（`AP_3_6(..., 2, ...)`）、`ApprovalEngine.java:113` | 设计未给该值（tech-design:2042 只规定兜底升级），建议按 `dict_item`/流程配置给 24h 级默认值，并与产品确认 |
| R-2 | 候选 `required_gap_min` 恒等于默认缓冲，未按 `max(前单 after, 本单 before)` 计算，提示值与真实准入（可到 45+ 分钟）不一致，用户按提示排 30 分钟仍会 409 | `PumpMapper.java:88`、`OperatorMapper.java:72`（`#{bufferMin}` 直传） | 在候选子查询里 join `assignment` 取邻接单缓冲，按与 `assertSlotAllowed` 同一公式计算；或前端文案改为"最低要求，实际以后端判定为准" |
| R-3 | `PermissionCatalog` 未注册 `approval:read/decide/resume`（仅 `PermCode.java:47-49` 与 V8 种子），权限矩阵页与"权限码合法范围"自检会出现未登记码 | `PermissionCatalog`（无 APPROVAL 项）、V8:121-141 | `register(PermCode.APPROVAL_*, "M3", ..., SELF_CREATED, DEPT, ALL)`，与种子一致 |
| R-4 | 执行记录与审批事实为双真相源，B-1 修好后仍需处理历史 PENDING 记录 | `department_task` / `approval_task` | 提供一次性对账 SQL（按 `approval_task_id` 回填执行状态），并把 `byOrder` 的展示状态改为派生，避免再次分叉 |
| R-5 | SLA 扫描条件与设计不一致：设计为 `sla_due_at < now() AND notified_at IS NULL`，实现只判 `status='PENDING' AND sla_due_at < now()`，`notified_at` 从未写入 | `ApprovalTaskMapper.java:89-92`、`V8:92` | 要么补 `notified_at`（首次提醒时写）与查询条件，要么同步修订设计；否则"已通知未超时"统计与去重无法实现 |
| R-6 | `resume` 权限判定只要求"本部门在实例里 + 是负责人"，未限制必须是该部门**当前**任务负责人；代审人（ADMIN）之外的跨部门负责人不能恢复，运营上可能卡住 | `ApprovalService.java:258-267` | 与产品确认：建议允许"该实例任一部门负责人或 ADMIN"，并在审计里记录恢复人部门；当前实现已满足 AC，但需确认 |

## 四、建议

1. `inbox` 固定 `limit 100` 且无分页（`ApprovalTaskMapper.java:44-46`），待办积压时会被截断，建议加上游标分页。
2. `view()` 仅 assignee/本部门可看（`ApprovalService.java:109-114`），OPS 与销售看不到会签进度，只能退回部门任务页；建议对 `ORDER_DISPATCH` 节点开放 OPS 只读。
3. `ApprovalController.java:88-93` 在 decide **已提交**后抛 409，前端需按 `BIZ_409_COUNTERSIGN_ESCALATED` 提示"已生效并已升级"，否则用户会重复提交。
4. `decide()` 未处理 `quorum=ANY`（当前节点配置全为 ALL），建议在 `ApprovalNode` 构造期断言"仅支持 ALL"，避免后续配置静默走错分支。
5. XML mapper 静态检查依赖相对路径 `../evr-app/src/main/resources/mapper`，目录不存在时静默跳过（测试 `:80-84`）；建议改为 classpath 扫描 + 显式失败，避免 CI 工作目录变化后失效。

## 五、复审方法

- 6 个方向均回到代码、SQL、测试断言与前端调用链核对；对"审批中心是否绕过硬校验/是否同步执行记录"另写临时探针在真 PG16 上实测（见开头输出），确认后已删除，未提交、未改任何业务代码。
- 工作区仓库仍位于 `trae/agent-8db53dd9b6bc8480` 分支，仅新增本报告。
