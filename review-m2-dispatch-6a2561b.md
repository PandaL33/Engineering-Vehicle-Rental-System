# M2 派工与派车 第二轮定点复审（提交 6a2561b，对比 2c880f4）

| 项 | 内容 |
|---|---|
| 复审对象 | `6a2561b`（父 `2c880f4`），分支 `trae/agent-66d37dd4ac06c271`，34 文件 +1468/−293 |
| 复审方式 | 只核上轮 6 项阻断与关键重要项；全部回到代码与测试断言，不采信提交说明 |
| 基线 | docs/tech-design-v1.5.md §3.10–3.12、§6.1/6.2、NB-01/NI-03/M-04/M-07；docs/requirements.md T16/T17a/T19/AC-10/AC-25 |
| 执行结果 | `mvn -pl evr-app -am test` → Tests run 81，全部通过（含 DispatchDbTest 14 项，已改用真实部门角色） |

## 一、结论

**有条件通过。** 上轮 6 项阻断中 **5 项完全关闭**，第 5 项（缓冲）**部分关闭**：客户端传值与负值已被拒、缓冲已改由服务端计算，但「单向取大、不相加」并未真正实现，实测相邻两单仍需 60 分钟间隔（设计 §3.10 要求 30）。该项按**重要项**跟踪，不构成新的阻断。上一轮点出的关键重要项 9 项已关闭，余 3 项（其中 1 项由本次权限补齐新暴露）。

无新增阻断问题。

### 定点复核证据（可重复执行）

在本地临时探针（未提交、已删除）中对以下四项做了真实 PG16 实测：

```
PROBE_R2_SAVEPOINT          = BizException :: 泵車 於 [2027-05-02T00:30:00Z,...) 已被佔用   ← 409 而非 500
PROBE_R2_T17A_BYPASS_APPROVE= BIZ_409_STATE_CONFLICT        ← 驳回后直接 approve 被拒
PROBE_R2_T17A_NOCHANGE      = BIZ_422_NO_ASSIGNMENT_CHANGE  ← 原地重提被拒
PROBE_R2_HOSE_CROSS_ORDER   = SEC_SCOPE_DENIED              ← 不可见订单的駁喉工写入被拒
PROBE_R2_BUFFER_30MIN_GAP   = BIZ_409_SLOT_CONFLICT         ← 设计允许（gap=max(30,30)=30），实际被拒
PROBE_R2_BUFFER_60MIN_GAP   = ALLOWED                       ← 实际要求 30+30=60
PROBE_R2_SEQ_RACE           = BIZ_409_SLOT_CONFLICT | OK(seq=1)
```

---

## 二、六项阻断逐条核对

### ① `@DataScope` 别名 — 已关闭

| 位置 | 现状 |
|---|---|
| `backend/evr-infra/src/main/java/hk/evr/infra/mapper/OrderMapper.java:29`、`:37`、`:53`、`:115` | 补 `alias = "o"` / `"r"`，与 `ORDER_VIEW` 的 `o/c/s`、`requirements` 的 `r` 一致 |
| `backend/evr-infra/src/main/java/hk/evr/infra/mapper/AssignmentMapper.java:30`、`:38`、`:47` | 补 `alias = "a"`，与 `ASSIGN_VIEW` 的 `a/o/r/p/op` 一致 |
| `backend/evr-infra/src/main/java/hk/evr/infra/mapper/AssignmentMapper.java:42-45`、`:112-133` | 会签/订单详情用的 `systemByOrder`、`hoseWorkers`、`countHoseWorkers`、`insertHoseWorker`、`deleteHoseWorker` 改为 `@NoDataScope` + 服务层可见性校验（不再把 `assignment.dept_id` 片段套到没有 assignment 表的 SQL 上） |
| `backend/evr-infra/src/main/java/hk/evr/infra/mapper/DepartmentTaskMapper.java:39`、`:47`、`:59` | 补 `alias = "t"`；`:69-73`、`:75-82` 的会签聚合改 `@NoDataScope` |

**验证**：`DispatchDbTest` 已改用真实账号（`as("E0201"/"E0102"/"E0402"…)`，`backend/evr-app/src/test/java/hk/evr/app/DispatchDbTest.java:551-563`），用例 6/8/10/11 分别以销售、OPS、拖车部、散喉部身份跑通订单详情、派工、会签与驳回，不再有 500。

### ② `23P01` 的 SAVEPOINT 回滚与 40001/40P01 重试 — 已关闭

- `backend/evr-app/src/main/java/hk/evr/app/service/BookingService.java:55`：插入前 `createSavepoint()`；`:65`：捕获 `23P01` 后 `rollbackToSavepoint()` 再回查冲突；`:82-88` 维修路径同款。类注释 `:25-27` 与实现一致。
- `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:214-217`、`:272-275`：`assign`/`updateAssignment` 走 `executeWithRetry(...)`；`:753-785` 只对 `40001`/`40P01` 退避重试 3 次，`23P01` 不重试。
- 断言：`backend/evr-app/src/test/java/hk/evr/app/DispatchDbTest.java:460-494` 两线程同车同时段 → 恰一个 `OK`、一个 `BIZ_409_SLOT_CONFLICT`（不是 500）。
- 探针二次确认：事务内第二次冲突占用返回 `BizException`（含占用明细），不再出现 `UncategorizedSQLException`。

### ③ 会签跨部门计数与四部门 confirm 鉴权 — 已关闭

- `backend/evr-infra/src/main/java/hk/evr/infra/mapper/DepartmentTaskMapper.java:75-78`、`:80-82`：`countPendingAll/countAll` 按 `order_id + round_no` 全量统计（`@NoDataScope`），不再被 `owner_dept_id` 收窄。
- `backend/evr-app/src/main/java/hk/evr/app/service/DepartmentTaskService.java:142-154`：完成判定改用上述全量计数，派工状态回写改走 `dispatchRepository.systemByOrder`（`AssignmentMapper.java:42-45`，无 `dispatch:read` 依赖），订单推进走 `OrderMapper.updateStatus`（`backend/evr-infra/src/main/java/hk/evr/infra/mapper/OrderMapper.java:84-90`，`@NoDataScope` + 服务层状态机校验）。
- 鉴权：`:106`、`:162` 的 `assertOwnDept` + `isDeptHead`；任务读取 `taskRepository.get`（DEPT 范围）使跨部门确认先命中 404/403。
- 断言：`DispatchDbTest.java:330-354`（3 个部门确认仍 `DISPATCHED`，第 4 个 → `READY`，流水含 T12–T16）；`:388-414`（BLD_HEAD 确认 HOSE 任务 → `SEC_SCOPE_DENIED`；HOSE 驳回后 1 轮任务只剩 `REJECTED/VOIDED`，`approval_instance` 为 `REJECTED`）。

### ④ T17a 实质变更、`round_no+1`、`reroute_count`、旧轮作废 — 已关闭

- `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:456-507`：守卫链完整——必须是 `ASSIGNED`（`:460`）、上一轮必须 `REJECTED`（`:467-471`）、`revisionSum` 必须大于上轮快照（`:472-476`）、重跑 3.1/3.2 硬约束（`:478-483`）、非取消需求行仍须派满（`:484-492`）、作废旧轮任务（`:493`）、`reroute_count+1`（`:494`，`OrderMapper.java:101-103`）、开新轮（`:495`，`ApprovalRepository.java:39-50` 取 `maxRound+1`）。
- 变更计数来源：`backend/evr-infra/src/main/java/hk/evr/infra/mapper/AssignmentMapper.java:88`（改派 `revision+1`）、`:139-142`（駁喉工增删 `bumpRevision`）。
- 旁路封堵：驳回后直接 `approve()` → `approvalRepository.requireSubmitted` 抛 `BIZ_409_STATE_CONFLICT`（探针实测）；无变更重提 → `BIZ_422_NO_ASSIGNMENT_CHANGE`（探针实测，与 `DispatchDbTest.java:432-434` 断言一致）。
- 断言：`DispatchDbTest.java:418-456`（`round_no=2`、`reroute_count=1`、新一轮 4 条任务、`action_code='T17a'` 恰 1 条）。

### ⑤ 服务端缓冲「单向取大」+ 客户端传值/负值被拒 — **部分关闭**

已关闭的部分：

- 客户端传值一律拒绝：`backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:215`、`:273`、`:570-579`，负数报 `BIZ_422_VALIDATION`，任意非空值报 `BIZ_422_CLIENT_BUFFER_FORBIDDEN`（`ErrorCode.java` 新增码）。
- 缓冲由服务端计算：`:584-597` 取 `DEFAULT_BUFFER` 字典（`:618-630`，`DictItemMapper.selectByTypeInternal` 已豁免 `org:read`）+ `site_transfer_matrix`（`V5__review_fixes.sql:42-55`、`BookingMapper.java:60-80`）。
- 断言：`DispatchDbTest.java:222-241`（负数 422 / 传 0 也 422 / 默认 30 分钟）。

**未关闭的部分**：占位区间仍是「两端各加缓冲后写入 `resource_booking.occupied`」，排他约束比较两个已加缓冲的区间，等效于 `前单 after + 后单 before` **相加**。设计 `docs/tech-design-v1.5.md:1039` 明确要求「间隔要求 = `max(前单 after, 后单 before)`，**不再相加**」。实测：09:00–12:00 之后 12:30 起（间隔 30 分钟）被拒 `BIZ_409_SLOT_CONFLICT`，13:00 起（间隔 60 分钟）才允许。

测试也把这一偏差固化成了"正确"：`DispatchDbTest.java:259-262` 用 13:00 而非 12:30，注释写"前一单占用到 12:30，后一单 13:00 起（自带 30 分钟前置缓冲到 12:30）"——正好说明是双向相加。`OccupiedRange`/`BookingService` 的结构决定了：只要 `occupied` 存的是"已加缓冲"的区间，`EXCLUDE` 就不可能表达 `max` 语义。

### ⑥ `addHoseWorker` 可见性校验与 HOSE 的 `operator:read` — 已关闭

- `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:832-860`：`addHoseWorker/removeHoseWorker` 统一先 `requireVisibleAssignment`（`findRaw` + `orderRepository.get(orderId)` 订单级可见性），写入/删除前不再有"任意 assignment"口子；插入语句本身改为 `INSERT ... SELECT ... FROM assignment a WHERE a.id = ?`（`AssignmentMapper.java:112-117`），assignent 不存在时 0 行。
- 权限补齐：`V5__review_fixes.sql:57-61` 给 `HOSE_MEMBER/HOSE_HEAD` 授 `operator:read = ALL`；同时给 OPS 补 `site:read = ALL`（`:63-67`）。
- 断言：`DispatchDbTest.java:379-386`（HOSE_HEAD 实派 2 名駁喉工后 HOSE 任务可确认）；探针：HOSE 对未下发订单的派工写入 → `SEC_SCOPE_DENIED`。

---

## 三、其他指定项核对

| 项 | 判定 | 证据 |
|---|---|---|
| T17 是否全量作废 | 已关闭 | `DepartmentTaskMapper.java:110-119` 按 `order_id+round_no` 作废 `PENDING/CONFIRMED`（`@NoDataScope`），驳回那条保留 `REJECTED`；`DepartmentTaskService.java:177-178` 调用；`DispatchDbTest.java:409-411` 断言仅 `REJECTED/VOIDED`。旧的"只作废本部门"已消除。 |
| CANCELLED 行是否复活 | 已关闭 | `DispatchService.java:379-390`（approve 跳过 `REQ_CANCELLED`，只把 `REQ_PENDING→REQ_ASSIGNED`）、`:428-432`（T11 只把 `REQ_ASSIGNED→REQ_PENDING`），不再无差别复位为 PENDING。 |
| `seq_no` 并发 | 基本关闭（缺用例） | `AssignmentMapper.java:67-70` 新增 `pg_advisory_xact_lock(hashtextextended(requirement_id))`，`DispatchService.java:239-241` 在 `maxSeq` 前取锁，同事务内有效；唯一键 `uq_assignment_seq (requirement_id, pump_id, seq_no)`（`V3:409`）与锁粒度匹配。但现有并发用例（`DispatchDbTest.java:460-494`）两线程用的是同一台车，先撞的是占用冲突，**没有**断言"同需求行不同车 → seq 1/2 均成功、无 23505"。 |
| 缺口口径与自愈 | 已关闭 | `ShortageMapper.java:28-41`：需求 `r.status <> 'CANCELLED'` 且订单 `NOT IN ('CANCELLED','VOID','CLOSED')`；可用 `admin_status <> 'DISABLED'` 且当日无未释放占用；`ShortageService.java:43-54` 缺口归零即 `deleteByDayAndModel/deleteByDayExcept`；`DispatchDbTest.java:498-514` 断言取消后告警清空。 |
| 维修未到开工不锁车 | 已关闭（无断言） | `PumpService.java:174-179`：仅 `plannedStart <= now()` 才置 `MAINTENANCE_LOCK`，未来维修只落 booking。**缺测试断言**（`DispatchDbTest` 未覆盖 X-08/V-01 的"未来维修不锁车"）。 |
| 订单详情非 OPS 可读 | 已关闭 | `OrderService.java:88-103` 改用 `dispatchRepository.systemByOrder`，不再依赖 `dispatch:read`；`DispatchDbTest.java:267-294`（销售读详情、拖车部下发后可见、下发前 403）。 |
| M-07 触发器是否校验 `occupied` | 达标（按设计口径） | `V6__assignment_booking_guard.sql:31-54` 校验 `resource_type`、`source_type='ASSIGNMENT'`、`source_id=assignment.id`、`resource_id=pump_id/operator_id`、`status<>'RELEASED'`、`occupied` 非空且 `NOT isempty()`；设计 `tech-design-v1.5.md:1102` 只要求"非空 + 类型 + 来源"，已满足。仍**未**校验 `occupied` 与需求窗口一致（设计未要求，属加固建议）。 |
| 审计 `action_code` 是否在 T01–T40 | 基本关闭，1 处语义错配 | 会签 T12–T16 由 `DepartmentTaskService.java:204-217` 按部门映射，`DispatchDbTest.java:351-353` 断言存在；T17a 由 `DispatchService.java:496-498` 写入。**但** `DispatchService.java:351-353` 在 S5→S4「取消派工」写的是 `action_code="T19"`，而需求 `docs/requirements.md:585` 的 T19 是「S7 开工前取消 → X1」，编号在表内但语义错配。 |
| `owner_dept_id` 是否按 NB-01 | 基本关闭，1 处偏差 | 会签期间置 NULL：`DispatchService.java:398-400`（T10）✅；T11/T19 回 OPS ✅（`:434`、`:349`）；T09 回 OPS ✅（`:712`）。**但** T16 → READY 写的是 OPS（`DepartmentTaskService.java:149-150` `opsDeptId(ctx)`），按 NB-01「会签结束由状态机写回下一责任部门」，S7 的下一责任部门是销售（生成报价），应为 SALES。 |

---

## 四、剩余阻断

**无。**

## 五、剩余重要项（3 项）

| 编号 | 问题 | 证据 | 建议 |
|---|---|---|---|
| R-1 | **缓冲仍为"相加"，与 M-04「单向取大」不符**：`occupied` 存的是双端已加缓冲区间，两单之间要求 `after+前 + before+后`（默认 60 分钟），实测 30 分钟间隔被拒。直接把相邻班次挤掉，与 M-04 立项目标（单车日容量 ≥2 单）相悖。 | `DispatchService.java:584-597`；`BookingService.java:57-58`；`V3__m2_dispatch.sql` `ex_booking_no_overlap`；实测 `PROBE_R2_BUFFER_30MIN_GAP`；测试固化 `DispatchDbTest.java:259-262` | 二选一：①`resource_booking` 只存**原始窗口**，另加 `buffer_before_min/after_min` 快照列，`.occupied` 的排他约束改为"原始窗口不重叠 + 应用层按 `max(前 after, 后 before)` 判间隔"（需同步改 §3.10 与 M-07）；②确认接受"相加"口径，则回写设计 §3.10 第 1039 行与 M-04，并把测试注释与用例（12:30/13:00）按新口径对齐。二者都必须在 M2 收口前落定文档与用例，不能代码与文档各说一套。 |
| R-2 | **M1 子表查询仍缺片段限定名，被本次权限补齐暴露**：`pump_status_log` 查询注入 `pump.dept_id` 但 FROM 里没有 `pump` 表；仓库部（`WH_MEMBER/WH_HEAD`，`V4__seed_m2.sql:155` 授予 `pump:read=DEPT`）调用维修/状态日志即 42703 → 500。`operator_license` 同类（`operator:read` 目前全 `ALL`，属潜在）。 | `PumpMapper.java:118-120`（`SELECT * FROM pump_status_log ...` + `@DataScope(PUMP, PUMP_READ)` 无 alias）；`OperatorMapper.java:90-92`；`SiteMapper.java:23-25`（同类写法，因表名与片段一致暂不触发） | 统一规则：凡语句 FROM 的不是资源主表，必须 `@NoDataScope` + 服务层校验，或 `JOIN` 回主表后 `alias`；并在 `StartupGuard` 加"片段限定名必须在 SQL 中出现"的静态自检（上轮 B-1 已建议，仍未落地，故同类问题再次出现）。 |
| R-3 | **两处语义/口径偏差**：①`deleteAssignment` 用 `T19` 记录 S5→S4「取消派工」，与需求 T19（S7 开工前取消→X1）语义不符；②T16（→READY）把 `owner_dept_id` 写成 OPS，按 NB-01 应为下一责任部门（SALES）。 | `DispatchService.java:351-353`；`DepartmentTaskService.java:149-150`；`docs/requirements.md:585`；`tech-design-v1.5.md:611` | ①为"取消派工"定义一个不与 T19 冲突的编号（或按需求表说明降级为 T09 的反向事件并补进 §6.1，同时满足"每条迁移可映射"的 CI 门禁）；②READY 写 SALES 部门 id，并在状态机守卫里固定"目标状态 → 责任部门"映射，避免各服务手写。 |

## 六、建议（不阻断）

1. `resubmit` 无并发保护：两个并发重提都读到 `REJECTED` → 同 `round_no` 插入触发 `uq_approval_round` → 23505 未翻译（500）。建议加订单级 CAS（`version`）或把 23505 翻译成 `BIZ_409_STATE_CONFLICT`。证据：`ApprovalRepository.java:39-50`、`V5:22`。
2. `revisionSum` 可被"加一名駁喉工再删掉"刷成 +2 而净变更为 0，仍可重提。建议改为快照比对（機手/泵車/时段/人数四元组指纹），或对 `assignment_hose_worker` 的增删按净变化计数。证据：`AssignmentMapper.java:57-60`、`:139-142`。
3. `addHoseWorker` 重复实派同一人：`assignment_hose_worker` 有 `UNIQUE(assignment_id, worker_operator_id)`（设计 §3.5），插入冲突将抛 23505 → 500，建议翻译成 409/422。证据：`DispatchService.java:833-842`。
4. M-07 结构约束仍缺 `assignment.pump_booking_id/operator_booking_id` 的 `UNIQUE` 声明（目前由触发器 `source_id = NEW.id` 隐含保证）。建议显式声明，便于 `EXPLAIN`/审计与后续加一致性任务。证据：`V3:391-392`、`V6:36-53`。
5. 维修解锁未考虑同车其它 `OPEN` 工单：任一工单 `DONE/CANCELLED` 即 `MAINTENANCE_LOCK→ACTIVE`。建议改为"该车无未完成且未结束的维修 booking 才解锁"。证据：`PumpService.java:198-205`。
6. X-06 拖车时间仍与"全订单最早窗口"比较（多需求行/多日订单会误判），应取该任务所属派工的需求行窗口。证据：`DepartmentTaskService.java:116-123`。
7. 补三条缺失断言：`seq_no` 并发（同需求行不同车 → seq 1/2 均成功）、"未来维修不锁车"（X-08/V-01）、`resubmit` 并发。证据：`DispatchDbTest.java` 现无对应用例。

## 七、复审方法说明

- 逐条回到代码与测试断言核对，未采信提交说明；对 5 处易"看起来已修"的点（SAVEPOINT、T17a 旁路、HOSE 越权、缓冲语义、seq 并发）另写临时探针在真 PG16 上实测，探针文件未提交、已删除。
- 未改动任何业务代码；工作区仓库仍位于 `trae/agent-8db53dd9b6bc8480` 分支，仅新增本报告。
