# M2 派工与派车 第三轮定点核对（提交 d775300，上一提交 6f689a1）

| 项 | 内容 |
|---|---|
| 核对范围 | 仅本轮指定的 4 项（缓冲口径与文档一致、scope 限定名、动作码与责任部门、上轮 7 条建议） |
| 方式 | 逐条回到代码、SQL、测试断言与文档；不采信提交说明 |
| 执行 | `mvn -pl evr-app -am test` → **54 项全绿**（`DispatchDbTest` 16 项、`ScopeQualifierStaticTest` 1 项、`SchemaGuardTest` 5 项） |

> 说明：`6f689a1` 是代码整改，`d775300` 是文档定稿（`git diff HEAD~1 --stat` 只含 docs 三份）。以下证据均以 `d775300` 工作树为准。

## 结论

**通过。** 本轮 4 项全部落实，未发现阻断问题。剩余 2 项重要问题（不阻塞 M2 收口）：①候选接口缺"实重叠 / 间隔不足"的区分字段，与 §3.11 的 UI 契约要求不一致；②`ScopeQualifierStaticTest` 拦不住它自称要拦的那类写法（"限定名表不在 SQL 中"），存在虚假安全感。

---

## 1. 缓冲口径 — 已关闭（保存路径），文档一致

**代码（保存链路）**

| 要点 | 证据 |
|---|---|
| `occupied` 只存原始作业窗口 | `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:631-641` 用 `OccupiedRange.window(...)`（不含缓冲）生成 `Slot.window`；`:261-262`、`:306-307` 落库传的是 `slot.window`；缓冲只作快照写 `assignment.buffer_before_min/after_min`（`:248-249`、`:314-315`，列见 `V3__m2_dispatch.sql:393-394`） |
| 实重叠 = 硬阻断、不可覆盖 | `DispatchService.java:743-754`：`countOverlap` 用原始窗口，命中即抛 `BIZ_409_SLOT_CONFLICT`，**没有** override 分支 |
| 缓冲不足 = 默认 409、负责人可放行 | `:755-771`：`tight` 非空时仅 `ctx.isDeptHead() && reason 非空` 可放行，并 `overrides.add("WARN_SLOT_TIGHT")`；落库 `override_flags`/`override_reason`（`:252-253`、`:316-318`）；错误明细 `field=buffer`（`:768-769`） |
| 前邻接：`gap ≥ max(前单 after, 本单 before)` | `:778-787`；前单 `after` 取值见 `BookingMapper.java:86-93`（`COALESCE(a.buffer_after_min,0)`） |
| 后邻接：`gap ≥ max(本单 after, 后单 before)` | `:789-799`；后单 `before` 取值见 `BookingMapper.java:98-104`（`COALESCE(a.buffer_before_min,0)`） |
| 边界 `gap = required` 放行 | `:782`、`:793` 用 `gap < required` 判违规 |
| 缓冲取值「单向取大」且服务端决定 | `:632-641`：`before = max(默认, 转场(前单地盤→本单))`、`after = max(默认, 转场(本单→后单地盤))`，默认取 `DEFAULT_BUFFER` 字典（`:664-676`）；客户端传值/负数一律拒（`:614-622`） |

**断言**：`backend/evr-app/src/test/java/hk/evr/app/DispatchDbTest.java:251-273` —— 10:00–13:00 实重叠被拒；12:15（gap 15 < max(30,30)=30）`BIZ_409_SLOT_CONFLICT`；**12:30（gap 30 = max(30,30)）通过**，且返回 `bufferBeforeMin=30 / bufferAfterMin=30`。这条断言正是"相加口径会误拒 12:30"的反证。

**文档一致性（逐条核对）**

| 文档 | 位置 | 与代码是否一致 |
|---|---|---|
| tech-design §3.10 定稿口径 | `docs/tech-design-v1.5.md:632` | 一致（实重叠硬阻断不可覆盖；缓冲不足默认 409 + 负责人留痕） |
| tech-design §3.10 两个出口/落库窗口/邻接判定式 | `:1010-1055`（含 `OccupiedRange.window()` 新签名、`assignment.buffer_*_min` 快照、前后邻接两条判定式、`gap=required` 放行） | 一致 |
| tech-design T-03 决策表 | `:2374` | 一致 |
| tech-design §3.11 候选口径 | `:1116-1131`、`:1179` | 口径声明一致（候选用含缓冲预检窗口、落库用原始窗口），但见下方残留 R-1 |
| requirements X-11 / F-405 / F-502 / H-04 / V-02 / X-01 / X-02 | `docs/requirements.md`（`git diff d775300^..d775300`） | 一致（X-11 给出两条 max 公式与 409/放行规则；X-01/X-02 明确"不可覆盖"） |
| test-cases TC-306 / 306A / 306B / 307 | `docs/test-cases.md`（同上） | 一致（306① 实重叠 `field=occupied` 不可放行、③ `field=buffer`、⑤ 留痕 `WARN_SLOT_TIGHT`；306A 45 而非 75；306B 后邻接方向；307 12:30 通过） |

**残留（重要 R-1）**：候选接口无法支撑 §3.11 要求的"两类冲突分开渲染"。候选仍用对称预检窗口（`DispatchService.java:117-128`），且响应只有 `conflictOrderNo / conflictWindow`（`OrderDtos.java:168-169`、`PumpCandidateRow.java:35-36`），没有"实重叠 / 间隔不足"标志位与所需间隔值，而 `tech-design-v1.5.md:1179` 要求 v1.5 起 UI 必须区分二者（"不得统一显示为已被佔用"）。建议候选响应补 `timeConflictKind ∈ {OVERLAP, BUFFER_TIGHT}`、`requiredGapMin`、`actualGapMin` 三个字段（`okV02Time=false` 时非空）。

**建议（不阻断）**：
- 后邻接方向（TC-306B）与"负责人放行落 `WARN_SLOT_TIGHT`"（TC-306⑤/TC-307④）**没有自动化断言**，只在前邻接方向有覆盖（`DispatchDbTest.java:251-273`）。建议补两条。
- 邻接判定是 check-then-act：`EXCLUDE` 只兜实重叠，两个并发派工可同时通过间距判定（各自窗口不重叠）。因该约束已定为"可放行"的软约束，风险有限，建议在 §3.10 注明此性质，避免被理解为强一致。

## 2. scope 限定名 — 代码已关闭；守护测试只拦一半（重要 R-2）

**注入已移除，改服务层可见性校验**

| 语句 | 修复 |
|---|---|
| `pump_status_log` | `backend/evr-infra/src/main/java/hk/evr/infra/mapper/PumpMapper.java:119-121` 改 `@NoDataScope("狀態流水跟隨泵車可見性…")`；`PumpRepository.java:112-114` 先 `get(pumpId)`（走 `PUMP_READ` 范围）再查流水 |
| `operator_license` | `OperatorMapper.java:91-93` 改 `@NoDataScope`；`OperatorRepository.java:82-84` 先 `get(operatorId)` 再查证件 |
| 同类新增 | `PumpMapper.java:126-129`（其它 OPEN 维修）、`:131-134`（型号字典）同样 `@NoDataScope` + 服务层归属校验 |

仓库部（`pump:read=DEPT`，`V4__seed_m2.sql:155`）现在走 `get()` → 命中本部门泵车后正常返回，不再 42703。

**`ScopeQualifierStaticTest` 的真实检出能力**（`backend/evr-infra/src/test/java/hk/evr/infra/schema/ScopeQualifierStaticTest.java:78-96`）：按其 `check()` 的两条分支原样复算：

| 场景 | 该测试结果 |
|---|---|
| SQL 已起别名但 `@DataScope` 未声明 `alias` | **拦下**（"SQL 已把 X 起別名 …，但 @DataScope 未聲明 alias"） |
| 声明了 `alias` 但 SQL 中没有该别名 | **拦下** |
| **查询的是别的表、限定名表根本不在 SQL 中**（上轮两起事故的形态） | **放行**：`qualifier == table` 时它只检查"是否存在 `FROM <table> <alias>`"，匹配不到就直接 `return`，从不校验表是否出现 |

实测（用该测试完全相同的正则与关键字集合复算）：`SELECT * FROM pump_status_log WHERE pump_id = ?` + `@DataScope(PUMP)` → 无告警；`SELECT * FROM operator_license WHERE operator_id = ?` + `@DataScope(OPERATOR)` → 无告警。即它**能防"漏写 alias"，但拦不住"限定名不在 FROM/别名中"**，与类注释宣称的目标（"限定名与 SQL 别名不一致…会直接让构建失败"）不符，容易让人误以为该事故类别已封堵。另外它只扫注解式 mapper 的 `target/classes`（`:50-53`），XML mapper 不在范围内。

**修改建议**：在 `qualifier.equals(table)` 分支补一条反向断言——SQL 中必须存在 `\b(?:from|join|update|into)\s+<table>\b`（后接空白或语句边界），否则同样记入 `problems`；并把 XML mapper 的语句一并纳入扫描。

## 3. 动作码与责任部门 — 已关闭

| 项 | 证据 |
|---|---|
| `deleteAssignment` 写 T11 | `backend/evr-app/src/main/java/hk/evr/app/service/DispatchService.java:355-360`：`addTransition(..., ASSIGNED→OP_CONFIRMED, OrderAction.DISPATCH_REJECT.transitionCode() ...)`，注释明确"T19 僅適用 S7 開工前取消"；T19 已不再出现于派工取消路径 |
| T16 后 `owner_dept_id` 写 SALES | `DepartmentTaskService.java:148-152`：`updateStatus(..., DISPATCHED→READY, salesDeptId(ctx), ...)`；`salesDeptId` 见 `:225-226`（`departmentRepository.findByCode("SALES")`） |
| 回归 | `DispatchDbTest.departmentSignOffMovesOrderToReady`（第 7 项用例）断言四部门依次确认后 S6→S7 且 T12–T16 流水齐全 |

## 4. 上轮 7 条建议 — 6 条到位，1 条部分

| # | 建议 | 结论 | 证据 |
|---|---|---|---|
| 1 | `resubmit` 并发撞 `uq_approval_round` → 409 | **到位** | `DispatchService.java:517-527` `submitRound` 捕获 `DataIntegrityViolationException` + `isUniqueViolation`（`:528-535`，判 `23505`）→ `BIZ_409_STATE_CONFLICT` |
| 2 | 内容指纹防"加了再删刷计数" | **到位（注释略有夸大）** | `:537-551` 指纹 = `assignment.id｜requirement｜pump｜operator｜work_date｜seq_no｜駁喉人数`，按 id 排序；`:478-482` 与上轮快照相同即拒 `BIZ_422_NO_ASSIGNMENT_CHANGE`。注释写"覆盖…時段"，实际只含 `work_date` 不含 `time_from/time_to`；因需求行派工后即冻结（`OrderService.java:207` 仅 `OP_CONFIRMING` 可改期），暂无可利用缺口，建议把注释改成"日期"以免误导 |
| 3 | 重复实派 23505 → 业务错误 | **到位** | `:940-949` 捕获唯一键冲突 → `BIZ_409_DUPLICATE`（"該駁喉工已實派到此條派工"） |
| 4 | M-07 补 `UNIQUE` | **到位** | `backend/evr-app/src/main/resources/db/migration/V7__second_review_fixes.sql:17-20`（`uq_assignment_pump_booking` / `uq_assignment_operator_booking`）；`SchemaGuardTest` 通过 |
| 5 | 维修全结清才解锁 | **到位** | `PumpService.java:200-206`：`countOtherOpenMaintenance(pumpId, id) > 0` 不解锁；SQL 见 `PumpMapper.java:126-129`。未来维修不锁车同处校验（`:174-179`） |
| 6 | X-06 取整单最早窗口 | **到位** | `DepartmentTaskService.java:118` `orderRepository.earliestWindowStart(order.getId())`（按本次约定口径） |
| 7 | 补三条断言 | **到位** | `DispatchDbTest.java:251-273`（缓冲单向取大）、`:543-585`（同需求行两车并发 seq 严格 1/2）、`:588-611`（未来维修不锁车 / 已开工立即锁车） |

顺带修复（本轮额外确认）：`V7:26-28` 把 `uq_assignment_seq` 从 `(requirement_id, pump_id, seq_no)` 改为 `(requirement_id, seq_no)`，`AssignmentMapper.java:55-59` `maxSeq` 同步改为按需求行取号，与 `DispatchService.java:241-242` 的需求行级 `pg_advisory_xact_lock` 口径一致——上一轮遗留的"同需求行两车可同拿 seq=1"已消除，并由 `:543-585` 断言锁死。

---

## 剩余问题汇总

**阻断：无。**

| 编号 | 级别 | 问题 | 位置 |
|---|---|---|---|
| R-1 | 重要 | 候选响应缺"实重叠 / 间隔不足"标志与所需/实际间隔值，前端无法按 §3.11 定稿口径分开渲染两类冲突 | `DispatchService.java:117-128`、`OrderDtos.java:168-169`、`PumpCandidateRow.java:35-36` vs `tech-design-v1.5.md:1179` |
| R-2 | 重要 | `ScopeQualifierStaticTest` 拦不住"限定名表不在 SQL 中"（上轮两起事故的形态），仅能防漏写 `alias`；且只覆盖注解式 mapper | `ScopeQualifierStaticTest.java:78-96`、`:50-53` |
| S-1 | 建议 | 后邻接（TC-306B）与"负责人放行落 `WARN_SLOT_TIGHT`"缺自动化断言 | `DispatchDbTest.java:251-273` |
| S-2 | 建议 | 指纹注释称覆盖"时段"，实际只含 `work_date` | `DispatchService.java:537-551` |
| S-3 | 建议 | 邻接判定为 check-then-act，DB 仅兜实重叠；建议在 §3.10 注明该软约束不保证并发强一致 | `DispatchService.java:755-800` |
| S-4 | 建议 | 维修"多 OPEN 工单才全部结清解锁"无断言 | `PumpService.java:200-206` |

## 核对方法说明

- 4 项均以代码 + SQL + 测试断言 + 文档四处交叉核对；对 `ScopeQualifierStaticTest` 的检出能力，用与其完全一致的正则和关键字集合做了独立复算（未修改测试文件）。
- 未改动任何业务代码与文档；工作区仓库仍在 `trae/agent-8db53dd9b6bc8480` 分支，仅新增本报告。
