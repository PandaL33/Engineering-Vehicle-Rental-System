# M3 B-1 整改定点核对（提交 2c331c1，对比 a22480c）

| 项 | 内容 |
|---|---|
| 范围 | 仅本轮四项：B-1 是否真关闭、SLA 可配与幂等、候选 `requiredGapMin` 真实口径、`PermissionCatalog` 登记 |
| 方式 | 读代码 + **探针实测**（真 PG16，未提交、已删除）；不以"测试变绿"作结论 |
| 全量回归 | `mvn -pl evr-app -am test` → **65 项全绿**（`ApprovalDbTest` 9 项，含新增 2 项） |

## 结论

**通过。** 四项全部关闭，无阻断、无新增重要问题；余 3 条建议见文末。

### 探针实测输出（关键路径）

```
# ① 0 名駁喉工经审批中心通过（需求 hose_worker_qty=2）
PROBE_FX_NO_HOSE=BizException :: 駁喉工人數不足需求（X-07）
PROBE_FX_NO_HOSE_APPROVAL_TASK=PENDING        ← 审批事实未落库（不是"先批后校验"）
PROBE_FX_NO_HOSE_DEPT_TASK=PENDING            ← 执行记录未被半途改状态

# ② 补齐 2 名駁喉工后，同一入口通过
PROBE_FX_HOSE_AFTER=APPROVED/CONFIRMED/T14=1  ← 审批事实/执行记录/流水三者一致

# ③ 四部门全部从待办中心通过
PROBE_FX_FINAL_ORDER=READY
PROBE_FX_DEPT_TASKS=[CONFIRMED, CONFIRMED, CONFIRMED, CONFIRMED]
PROBE_FX_TRANSITIONS=[T10, T12, T13, T14, T15, T16]
PROBE_FX_INSTANCE=APPROVED

# ④ SLA
PROBE_FX_SLA_HOURS=[2, 2, 2, 2]               ← 建任务时按配置写入
PROBE_FX_SLA_SCAN first=1 second=0 outbox=1 instance=ESCALATED   ← 重复扫描不重复升级

# ⑤ 候选需求间隔（P-101 前有相邻单）
PROBE_FX_GAP_DEFAULT=P-101:30/…               ← 无矩阵时取默认 30
PROBE_FX_GAP_MATRIX=P-101:45/…                ← 插入 ST-02→ST-02 45 分钟后取 45（max 生效）
```

---

## 1. B-1 是否真关闭 — 已关闭

| 要求 | 结论 | 证据 |
|---|---|---|
| 在 `decideIfPending` **之前**按 `round_no + dept_code` 调 `DepartmentTaskGuards` | ✓ | `backend/evr-app/src/main/java/hk/evr/app/service/ApprovalService.java` 的 `decide()`：`countersign && APPROVED` 时先 `departmentTaskGuards.checkBeforeApprove(instance.getOrderId(), instance.getRoundNo(), task.getDeptCode())`，之后才 `taskRepository.decide(...)`（探针①证明校验失败时 `approval_task` 仍 `PENDING`）。校验组件见 `DepartmentTaskGuards.java:47-81`，X-06 在 `:58-64`、X-07 在 `:66-77` |
| 通过后 `department_task` 由审批事实同步为 `CONFIRMED` 并补 T12–T15 流水 | ✓ | 同文件 `syncExecutionRecords(...)`：对 `checkBeforeApprove` 返回的记录 `departmentTaskRepository.confirm(...)` + `addTransition(DISPATCHED→DISPATCHED, T12/T13/T14/T15)`；探针②③实测 `T14=1`、四条执行记录全 `CONFIRMED`、流水含 T12–T15 |
| `DepartmentTaskService.confirm` 走同一路径、不再双写 | ✓ | `DepartmentTaskService.java:101-112` 现在只剩：归属/负责人校验 + 状态前置 + `approvalService.decide(...)`，**已删除**原先独立的 X-06/X-07 校验与 `taskRepository.confirm/addTransition`（这两件事只剩 `ApprovalService` 一处） |
| 0 名駁喉工经审批中心仍被 422 挡下且审批事实不落库 | ✓ | 探针①（`BIZ_422_X07_HOSE_SHORT`，两表均 `PENDING`）；X-06 同样在 `checkBeforeApprove` 内，新增用例 `ApprovalDbTest.approvalCenterEnforcesHoseAndTowingGuards` 覆盖两条 |
| 补"经审批中心走完四部门会签"的真实身份用例 | ✓ | `ApprovalDbTest.approvalCenterCountersignKeepsSingleTruth`（全部走 `approvalService.decide`，员工号 `E0402/E0501/E0601/E0701`，断言 APPROVED→READY、执行记录无 PENDING、流水含 T12–T15、事后走部门确认入口明确报"已处理"）；`ApprovalDbTest` 由 7 项增至 9 项 |

附带改善（顺带确认）：`resolveApprovalTask` 的文案已按状态区分（已通过/已作废/不存在），不再一律"當前沒有在途"。

## 2. SLA 可配 + 扫描幂等 — 已关闭

- **各自配置**：`backend/evr-app/src/main/java/hk/evr/app/config/ApprovalSlaProperties.java:19-31` 暴露 `evr.approval.sla.ap2-hours`（默认 4）与 `countersign-hours`（默认 2），`hoursFor(node)` 对非正数回退 `ApprovalNode.defaultSlaHours()`；`EvrApplication.java:15` 已 `@EnableConfigurationProperties`。
- **建任务与 resume 同源**：`ApprovalEngine.java:116` `task.setSlaDueAt(now.plusHours(sla.hoursFor(node)))`；`ApprovalService.java:308` `taskRepository.reassign(..., sla.hoursFor(node), ...)` —— 两处同一个 `hoursFor`，不存在"建任务是 2h、重派是 24h"的漂移。
- **扫描带 `notified_at` 条件**：`ApprovalTaskMapper.java:86-96` `WHERE status='PENDING' AND sla_due_at < now() AND notified_at IS NULL`，同时 `SET notified_at = now()`；`reassign`（`:78-84`）清空 `notified_at` 让重派重新计时。
- **重复扫描不重复升级**：探针④ `first=1 second=0`，`outbox_event` 仅 1 条 `CONSIGN_ESCALATED`，实例仅 `ESCALATED` 一次；`ApprovalDbTest` 也新增了对应断言。

## 3. 候选 `requiredGapMin` — 已关闭

- 公式为 `GREATEST(前单 buffer_after, 转场矩阵(前单地盤→本单地盤), 后单 buffer_before, 默认缓冲)`，与落库判定 `max(前单 after, 本单 before)`（其中 before/after 已取 `max(默认, 矩阵)`）等价：
  - `backend/evr-infra/src/main/java/hk/evr/infra/mapper/PumpMapper.java:91-113`
  - `backend/evr-infra/src/main/java/hk/evr/infra/mapper/OperatorMapper.java:73-95`
- 泵车与机手**同一段 SQL、同一口径**（仅 `resource_type` 不同）。
- 实测：无矩阵时 `P-101 requiredGapMin=30`，插入 `site_transfer_matrix(ST-02→ST-02, 45)` 后同一条候选变为 `45`，其余无相邻单的车仍为 30 —— 证明"取邻接单 + 矩阵 + max"而非恒取默认值。

## 4. `PermissionCatalog` 登记 — 已关闭

`backend/evr-common/src/main/java/hk/evr/common/rbac/PermissionCatalog.java:85-91` 新增：

```java
register(PermCode.APPROVAL_READ,   "M3", "審批待辦與詳情檢視", ScopeType.SELF_CREATED, ScopeType.DEPT, ScopeType.ALL);
register(PermCode.APPROVAL_DECIDE, "M3", "審批通過/駁回",     ScopeType.SELF_CREATED, ScopeType.DEPT, ScopeType.ALL);
register(PermCode.APPROVAL_RESUME, "M3", "會簽升級後恢復（重派）", ScopeType.DEPT, ScopeType.ALL);
```

与 `V8__m3_approval_engine.sql:123-141` 的种子一致（部门负责人 `SELF_CREATED`、`ADMIN` 为 `ALL`），不会再出现"已种但未登记"的权限码。

---

## 建议（不阻断）

| 编号 | 内容 |
|---|---|
| S-1 | 生产部署需显式配置 `evr.approval.sla.ap2-hours / countersign-hours`：代码默认会签仍为 **2 小时**，四部门 2 小时未齐签就会升级，建议按业务给 24h 级默认并在 `application.yml` 固化 |
| S-2 | `notified_at` 现在被复用为"已在 SLA 扫描中推进过"的标记（`expireOverdue` 写入、`reassign` 清空），与列名语义（通知时间）不符；将来接提醒任务时会互相干扰，建议改名为 `sla_scanned_at` 或拆成两列 |
| S-3 | 候选的 `ok_v02_time / conflict_type` 仍按"默认缓冲对称窗口"判定，而 `required_gap_min` 已按真实 `max(…矩阵…)` 计算，两者可能不一致；且相邻单恰好落在窗口边界时 `actual_gap_min` 返回 `null`（探针⑤ P-101 即此情形，实际 gap=30）。建议 `ok_v02_time` 改用 `requiredGapMin` 重算、`actual_gap_min` 取最近邻接（不要求与缓冲窗口重叠），避免前端出现"显示需要 45 分钟但实际间隔为空" |

## 核对方法

- 四项均先读实现，再用临时探针在真 PG16 上跑通五条关键路径（0 駁喉工拦截、补齐后同步、四部门全通过、SLA 二次扫描、矩阵影响候选），探针文件已删除、未提交。
- 全量测试 65 项通过；工作区仓库仍在 `trae/agent-8db53dd9b6bc8480` 分支，仅新增本报告。
