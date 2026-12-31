# M4 复审报告（提交 7ec3912 · 施工單 + 报价/销售订单/Invoice + 移动端 /m）

| 项 | 内容 |
|---|---|
| 审查对象 | `origin/trae/agent-66d37dd4ac06c271` → `7ec3912`（对比上一已验收 `2c331c1`），82 文件 / +9649 −45 |
| 审查方式 | 读实现 + **探针实测**（真 PG16，临时用例已删除、未提交）；不以"测试变绿"作结论 |
| 全量回归 | `mvn -pl evr-app -am test` → **BUILD SUCCESS，113 项全绿**（app 43 / infra 12 / common 30 / domain 28） |
| 探针覆盖 | 施工單状态机与锁定、工时修正留痕、AP-7 驳回/重开/轮次、三层 1 分钱篡改、并发取号与作废留号、签名版本失效、SELF_OPERATOR 与驳喉工可见性、附件闭环、岗位权限分离、移动端重放 |

---

## 结论

**不通过（需修复后复审）。**

金额链、取号、审批锁定、附件闭环、权限分离这五块经探针实测**均为真闭合**，质量明显高于前几轮；但有 **2 项阻断**：

- **B-1 移动端真实身份不可用**：`FIELD_WORKER`（"移動端輕帳號"）在全部迁移中只被授予 `org:read`，没有任何 `worksheet:*` / `attachment:*` / `material:read` 授权，`/api/v1/m/tasks` 对该角色直接 403，C3「手机看单 + 施工单上传」在真实機手身份下无法跑通；且 `WorksheetDbTest` / `BillingDbTest` 全部用 `OPS_MEMBER/OPS_HEAD`，**从未以機手身份验证过** SELF_OPERATOR 链路。
- **B-2 离线队列重放不收敛**：重放**只产生一张单**（这点合格），但"绑照片→提交"两段没有幂等语义，"提交成功、响应丢失"后重放永久 409、队列永不出队、每次重试再上传一张孤儿附件。

另有 5 项重要、6 项建议（见文末清单）。

---

## 探针实测输出（关键路径）

```
# ① 施工單三步与锁定
PROBE1_CREATE status=DRAFT hours=8.00/2.00 copies=3 photos=0 version=0
PROBE1_SUBMIT_NO_PHOTO=BIZ_422_VALIDATION          ← 未绑照片不能进 PENDING
PROBE1_REVIEW_BEFORE_SUBMIT=BIZ_409_STATE_CONFLICT ← 不能跳过提交直接审
PROBE1_AFTER_SUBMIT=PENDING instance=[1:PENDING]
PROBE1_EDIT_AFTER_SUBMIT=BIZ_409_STATE_CONFLICT
PROBE1_BIND_AFTER_SUBMIT=BIZ_409_STATE_CONFLICT    ← 提交后不能再绑照片
PROBE1_RESUBMIT=BIZ_409_STATE_CONFLICT
PROBE1_APPROVED=APPROVED reviewBy=b0000000-…-000000000002
PROBE1_EDIT_AFTER_APPROVE=BIZ_409_STATE_CONFLICT
PROBE1_REOPEN_BY_DEPT_HEAD=SEC_NO_PERMISSION       ← 重开仅管理者
PROBE1_REOPEN_NO_REASON=BIZ_422_VALIDATION
PROBE1_REOPENED=DRAFT version=3 rejectReason=客戶補簽

# ② 工时/加班与人工修正留痕（11.5h 作业）
PROBE2_AUTO=8.00/3.50 adjusted=false
PROBE2_ADJUST_NO_REASON=BIZ_422_VALIDATION
PROBE2_ADJUST_OK=7.00/2.00 adjusted=true reason=客戶現場確認 5.5h
PROBE2_KEEP_ADJUST=7.00/2.00 adjusted=true materials=1   ← 只改材料不回退自动值

# ③ AP-7 驳回/重提/重开轮次
PROBE3_REJECTED status=REJECTED reason=照片模糊，請重拍 instance=[1:REJECTED] round=1
PROBE3_INSTANCES=[{round_no=1, status=REJECTED}, {round_no=2, status=APPROVED}]
PROBE3_AFTER_REOPEN=[{round_no=1,REJECTED},{round_no=2,APPROVED},{round_no=3,PENDING}] sheetStatus=PENDING

# ④ 金额链 1 分钱篡改
PROBE4_QUOTE_TOTAL=29536.00
PROBE4_SO_ON_TAMPERED_QUOTE=BIZ_422_VALIDATION     ← 报价单头 +0.01 被拦，且 0 行落库
PROBE4_SO_ROWS_AFTER_TAMPER=0
PROBE4_INVOICE_ON_TAMPERED_SO=DataIntegrityViolationException（ck_invoice_balance）
PROBE4_INVOICE_ROWS_AFTER_TAMPER=0
PROBE4_APPROVE_ON_TAMPERED_INVOICE=BIZ_422_VALIDATION
PROBE4_AFTER_FAIL status=PENDING_REVIEW invoiceNo=null instance=[1:PENDING] task=PENDING
                                                   ← 审批事实未落库、未取号
PROBE4_APPROVED=ISSUED no=INV202612-0003 total=29536.00
PROBE4_AFTER_RULE_CHANGE=29536.00 unitPrice=2600.00 ← 切规则不影响历史票据

# ⑤ 并发取号 / 作废留号 / 签名版本
PROBE5_CONCURRENT_NOS=[INV202612-0001, INV202612-0002]
PROBE5_SEQ_TABLE={INVOICE, period=202612, next_val=3}
PROBE5_ISSUED_ROWS=[{0001,seq=1,ISSUED},{0002,seq=2,ISSUED}]
PROBE5_AFTER_REJECT status=DRAFT version=2 signedVersion=1 signatures=[{invoice_version=1}]
PROBE5_APPROVE_WITHOUT_RESIGN=BIZ_409_STATE_CONFLICT ← 旧签名不被复用

# ⑥ 移动端身份与可见性
PROBE6_FIELD_WORKER_PERMS=[{org:read, SELF_CREATED}]   ← 機手无任何 M4 权限
PROBE6_FW_LIST_WITHOUT_GRANT=OK                        ← 服务层直接放行（HTTP 层才 403）
PROBE6_FW_MYTASKS=12 list=1                            ← 授权后：只看本人派工
PROBE6_HOSE_MYTASKS=0 list=1 PROBE6_HOSE_GET=OK        ← 驳喉工：列表 0，按 id 可读（不一致）
PROBE6_SALES_READ_WORKSHEET=SEC_NO_PERMISSION
PROBE6_TOW_READ_WORKSHEET=SEC_NO_PERMISSION            ← 跨部门 403 无字段

# ⑦ 附件闭环
PROBE7_SAME_ASSIGNMENT_TWO_SHEETS=true                 ← 一单一机一张
PROBE7_EXIF={exif_stripped=true, magic_ok=true, size=8} storedLen=8 hasApp1=false
PROBE7_SECOND_UPLOAD=BIZ_409_STATE_CONFLICT            ← 内容不可覆写
PROBE7_BIND_A=OK  PROBE7_BIND_OTHER_SHEET=BIZ_409_DUPLICATE  BIND_A_AGAIN=OK（幂等）
PROBE7_DOWNLOAD_SAME_DEPT=OK  OTHER_DEPT=SEC_SCOPE_DENIED  UNBOUND=SEC_SCOPE_DENIED

# ⑧ 岗位权限
PROBE8_MEMBER_APPROVE_INVOICE=SEC_TASK_NOT_ASSIGNED    ← FIN_MEMBER 无 invoice:approve
PROBE8_OPS_HEAD_APPROVE_INVOICE=SEC_NO_PERMISSION
PROBE8_HEAD_APPROVE_INVOICE=OK → PROBE8_ORDER_STATUS=INVOICE_ISSUED
PROBE8_SALES_MEMBER={invoice:read ALL, invoice:sign ALL}  ← 全公司发票可读可签

# ⑨ 职责分离
PROBE9_SELF_APPROVE=OK PROBE9_STATUS=APPROVED          ← 部门负责人可自建自审
PROBE9_MEMBER_EDIT_OTHERS_DRAFT=SEC_SCOPE_DENIED
PROBE9_MEMBER_READ_OTHERS_DRAFT=OK

# ⑩ 离线队列重放（提交成功但响应丢失）
PROBE10_FIRST sheet=… sheets=1 photos=1
PROBE10_REPLAY_SAME_SHEET=true sheets=1                ← 只产生一张单 ✔
PROBE10_REPLAY_BIND=BIZ_409_STATE_CONFLICT
PROBE10_REPLAY_SUBMIT=BIZ_409_STATE_CONFLICT
PROBE10_AFTER_REPLAY photos=1 orphans=2 instances=1    ← 孤儿附件累加、队列永不出队
```

---

## 逐项核对

### 1. 施工單：状态机 / 工时 / AP-7 锁定 / 轮次 / 重开 — 通过

| 关注点 | 结论 | 证据 |
|---|---|---|
| 三步不可绕过（DRAFT 直接 PENDING、跳过绑照片） | ✓ 关闭 | 唯一写入口是 `submit()`：先 `WorksheetStatus.editable`（[WorksheetService.java:208](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/WorksheetService.java#L208)），再 `countPhotos==0 → 422`（[L213-215](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/WorksheetService.java#L213-L215)），再 `workHours<=0 → 422`；`review()` 要求 `PENDING` 且必须有在途实例（[L236-242](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/WorksheetService.java#L236-L242)）。探针①②③全被拦 |
| 工时/加班规则 | ✓ | 8h 台班 + 超出 1.5 倍：11.5h → 8.00/3.50（[PricingEngine.splitActual:70-75](file:///tmp/m4/backend/evr-domain/src/main/java/hk/evr/domain/billing/PricingEngine.java#L70-L75)）；施工單用 `splitActual`（不套最低计费），报价用 `split`（套最低计费 8h）——两侧口径分开，注释也已说明 |
| 人工修正留痕 | ✓ | 差异与自动值不等时必须填原因（[L427-432](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/WorksheetService.java#L427-L432)），DB 侧 `ck_worksheet_adjust`（[V9:194](file:///tmp/m4/backend/evr-app/src/main/resources/db/migration/V9__m4_worksheet_billing.sql#L194)）兜底；只改材料不回退自动值（[L160-167](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/WorksheetService.java#L160-L167)），探针②验证 |
| AP-7 通过后真锁定 | ✓ | `markApproved` 只从 PENDING 推进（[WorksheetMapper:94-97](file:///tmp/m4/backend/evr-infra/src/main/java/hk/evr/infra/mapper/WorksheetMapper.java#L94-L97)），`updateDraft`/`submit` 的 WHERE 都限定 `DRAFT/REJECTED`（[L81](file:///tmp/m4/backend/evr-infra/src/main/java/hk/evr/infra/mapper/WorksheetMapper.java#L81)、[L89](file:///tmp/m4/backend/evr-infra/src/main/java/hk/evr/infra/mapper/WorksheetMapper.java#L89)），服务层再加 `requireEditable`；探针实测改/绑/重提均 409 |
| 驳回重提轮次 | ✓ | `round = maxRoundByObject(objectType, objectId, node) + 1`（[ApprovalEngine:89](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/ApprovalEngine.java#L89)），实测 1:REJECTED → 2:APPROVED → 重开后 3:PENDING，旧实例保留不覆盖 |
| 重开仅管理者 | ✓ | `ctx.isAdmin()` 前置校验（[L251-253](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/WorksheetService.java#L251-L253)）+ 原因必填 + 仅 APPROVED 可重开；`worksheet:reopen` 在 V10 只授 ADMIN |

### 2. 金额链 — 基本通过，1 处未翻译为业务异常

| 关注点 | 结论 | 证据 |
|---|---|---|
| 报价行快照 | ✓ | `unit_price_snapshot + rule_snapshot(jsonb) + qty + discount + amount` 全部 NOT NULL（[V9:264-290](file:///tmp/m4/backend/evr-app/src/main/resources/db/migration/V9__m4_worksheet_billing.sql#L264-L290)）；切换 `pricing_rule` 后历史行单价/金额不变（探针④） |
| 销售订单深拷贝 | ✓ | 逐行原值复制、**不重算**（[FinanceSalesOrderService:85-102](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/FinanceSalesOrderService.java#L85-L102)），且拷贝前后跑 `checkLines + checkTotals(报价折扣, 报价合计)`（[L103-109](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/FinanceSalesOrderService.java#L103-L109)）——报价单头被 +0.01 时直接 422 且 0 行落库 |
| Invoice 深拷贝 | ✓ | 同上（[InvoiceService:121-136](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/InvoiceService.java#L121-L136)），并做 `checkSources`（源行不重复） |
| 1 分钱能否拦住 | **部分** | 报价→SO：**422 拦住**；Invoice 审核：`checkLines + checkTotals + 小计−折扣+税额=合计`（[InvoiceApprovalHandler:51-59](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/InvoiceApprovalHandler.java#L51-L59)）→ 422 且审批事实不落库；但 **SO 单头被篡改（subtotal 与 total 不再自洽）时，`InvoiceService.create` 没做这一条校验**，直接撞 `ck_invoice_balance`，抛 `DataIntegrityViolationException`（探针④第 4 行）→ 见 I-3 |
| 协议价偏差标记 | ✓ | 命中即覆盖单价、与标准价不等则 `price_deviation_flag=true`（[QuotationService:443-452](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/QuotationService.java#L443-L452)）；实测 2600/3900 生效、合计 29536 与手算一致 |
| 0 元发票 | ✓ | 服务层 `so.total<=0 → problems`（[InvoiceService:140-142](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/InvoiceService.java#L140-L142)）+ DB `ck_invoice_total(total>0)`（[V9:382](file:///tmp/m4/backend/evr-app/src/main/resources/db/migration/V9__m4_worksheet_billing.sql#L382)）双保险 |

### 3. Invoice 编号与签名版本 — 通过

- **取号连续不跳号**：`allocateNumber()` 走 `number_sequence` 的行锁 UPSERT（`NumberSequenceMapper`），**与业务写同事务**——事务回滚则号回滚，因此"审核失败不烧号"。实测并发两张发票 → `0001/0002`，序号表 `next_val=3`，无空洞。
- **作废留号不复用**：`voidInvoice` 只改 `status='VOID'` 不动 `invoice_no/seq`（[InvoiceMapper:110-114](file:///tmp/m4/backend/evr-infra/src/main/java/hk/evr/infra/mapper/InvoiceMapper.java#L110-L114)），且重开票按 `status <> 'VOID'` 判重（[L117](file:///tmp/m4/backend/evr-infra/src/main/java/hk/evr/infra/mapper/InvoiceMapper.java#L117)）。
- **签名绑定提交版本**：`sign()` 写 `invoice_version = version+1` 并同步推进状态（[InvoiceService:190-202](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/InvoiceService.java#L190-L202)）；审核时按 **当前版本** 取签名（[InvoiceApprovalHandler:44](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/InvoiceApprovalHandler.java#L44)），版本一旦变化（驳回回 DRAFT 后 version=2）旧签名自然失效——实测未重签直接审核被 409 挡下。

### 4. 权限/越权 — 通过（有两处口径需产品确认）

- **财务/会计分离**：`FIN_MEMBER` 无 `invoice:approve / finso:approve / invoice:sign`，`FIN_HEAD` 才有；成员越权审批实测 `SEC_TASK_NOT_ASSIGNED`，跨部门（OPS_HEAD）`SEC_NO_PERMISSION`。制单/审核确为两人。
- **销售签名**：`SALES_MEMBER` 持 `invoice:read/invoice:sign`，可对发票签名并推进 AP-10（探针⑤⑧）。
- **跨部门 403 无字段泄露**：`ScopedRepository` 先采样例、再判 403/404，异常体不含业务字段（销售、拖车负责人读施工單均 `SEC_NO_PERMISSION`）。
- **SELF_OPERATOR 可见性**：授权后機手只见本人派工（`PROBE6_FW_MYTASKS=12` 全为本人），且 `ScopeFragmentFactory` 的 WORKSHEET 片段已按 A-03 含 `assignment_hose_worker`（[L77-85](file:///tmp/m4/backend/evr-common/src/main/java/hk/evr/common/scope/ScopeFragmentFactory.java#L77-L85)）。
  ⚠️ 但**移动端任务列表没跟上**：`myTasks` 只按 `a.operator_id` 过滤（[WorksheetMapper:184-186](file:///tmp/m4/backend/evr-infra/src/main/java/hk/evr/infra/mapper/WorksheetMapper.java#L184-L186)），驳喉工实测 `MYTASKS=0` 却能按 id 读到单 → 见 I-2。

### 5. 附件 — 通过

上传声明校验（MIME/大小）→ 魔法数校验 → **EXIF 剥离后落盘**（原件不落盘，探针确认 APP1 段已消失、`exif_stripped=true`）→ 内容**不可二次覆写**（`WHERE storage_path IS NULL`，[AttachmentMapper:46](file:///tmp/m4/backend/evr-infra/src/main/java/hk/evr/infra/mapper/AttachmentMapper.java#L46)）→ 一次性绑定（已绑他单 409，重复绑本单幂等）→ 下载走 ATTACHMENT 资源 scope（同部门 OK、异部门/未绑定 403）。DB 侧另有 `ck_attachment_owner` 与 `trg_attachment_bind_once` 兜底。

### 6. 移动端离线队列 — **不通过（B-2）**

- 幂等键**只覆盖"建单"**：`replay()` 每次重放都重新 `uploadPhoto` 并再 `bindWorksheetPhotos`（[offlineQueue.ts:82-93](file:///tmp/m4/frontend/src/utils/offlineQueue.ts#L82-L93)），而 `submit()` 用的是**另一个** `submitRequestId`，服务端 `COALESCE(client_request_id, …)` 直接忽略它（[WorksheetMapper:86-89](file:///tmp/m4/backend/evr-infra/src/main/java/hk/evr/infra/mapper/WorksheetMapper.java#L86-L89)）。
- "只产生一张单"这一条**成立**（`uq_worksheet_assignment` + 幂等回查，实测 `sheets=1 instances=1`）。
- 但"提交成功但响应丢失"的场景下：重放先命中 PENDING 单据 → 绑照片 409 → `flushQueue` 捕获后 `break`（[L75-77](file:///tmp/m4/frontend/src/utils/offlineQueue.ts#L75-L77)）→ **队列永不清理**，每次重试再上传一张孤儿附件（实测 `orphans=2` 且累加）。

### 7. 真身份测试 — **不通过（B-1）**

`WorksheetDbTest` / `BillingDbTest` 用 `E0102/E0101/E0202/E0302/E0402/E0501/E0601/E0701`，确实是真实部门角色（不是 ADMIN），这部分值得肯定；但**没有一条用例以 `FIELD_WORKER`（機手轻帐号）身份跑** `myTasks / create / bindPhotos / submit`，也正因为如此，B-1 的权限缺口一直没被发现。

---

## 问题清单

### 阻断（必须修复后复审）

**B-1 移动端轻帐号没有任何 M4 授权，真实機手无法使用 `/m`**

- 现象：`FIELD_WORKER` 角色只有 `org:read`（[V2__seed_org.sql:41-42](file:///tmp/m4/backend/evr-app/src/main/resources/db/migration/V2__seed_org.sql#L41-L42)）；V10 只给 `OPS_MEMBER/OPS_HEAD` 授 `worksheet:*`（[V10__seed_m4.sql:46-59](file:///tmp/m4/backend/evr-app/src/main/resources/db/migration/V10__seed_m4.sql#L46-L59)）。`/api/v1/m/tasks` 要求 `worksheet:read`（[MobileController:29](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/api/m4/MobileController.java#L29)），故機手 403；前端菜单也因 `hasPermission(WORKSHEET_READ)` 为假而不显示（[AuthService:164-167](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/AuthService.java#L164-L167)）。
- 影响：C3「手机看单 → 拍照上传 → 财务开票」在真实机手身份下整条链路不可用；`PermissionCatalog` 已声明 `SELF_OPERATOR` 支持，实现与授权脱节。
- 修法：在新增迁移里授予 `FIELD_WORKER`：`worksheet:read/create/update/submit`、`attachment:read/upload`、`material:read`，**scope 一律 `SELF_OPERATOR`**；补一条以 `app_user.operator_id` 绑定的機手身份用例（`myTasks` 只见本人 + 驳喉工、跨機手 403、`create→bind→submit` 走通）。

**B-2 离线队列重放不收敛（绑照片/提交无幂等，队列死锁 + 孤儿附件）**

- 位置：[offlineQueue.ts:82-93](file:///tmp/m4/frontend/src/utils/offlineQueue.ts#L82-L93)、[L65-80](file:///tmp/m4/frontend/src/utils/offlineQueue.ts#L65-L80)。
- 修法（最小改动）：
  1. `replay()` 先 `createWorksheet` 拿回 `draft`，**若 `draft.reviewStatus` 已是 `PENDING/APPROVED` 则视为成功直接出队**，不再上传/绑定/提交；
  2. 仅当 `draft.reviewStatus ∈ {DRAFT, REJECTED}` 时才上传并绑定，且绑定接口 409 视为"已绑过"继续；
  3. 队列项记录已上传的 `fileIds`（`QueuedWorksheet` 加 `uploadedFileIds?: string[]`），重放时复用，避免每次重传；
  4. 提交返回 409 `STATE_CONFLICT` 时按成功出队（服务端状态已是终态）。
- 验收：模拟"提交后丢响应"重放一次，应满足 `photos` 不增、`orphans=0`、队列清空。

### 重要（本迭代内修）

**I-1 施工單写入无归属校验，幂等回查返回他人单据完整视图**

`create()` 的第二次回查 `findByClientRequestId / findByAssignment` 走 `@NoDataScope`（[WorksheetMapper:200-208](file:///tmp/m4/backend/evr-infra/src/main/java/hk/evr/infra/mapper/WorksheetMapper.java#L200-L208)），命中即 `view(existing)`（[WorksheetService:89-110](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/WorksheetService.java#L89-L110)），未过 WORKSHEET scope。任何持 `worksheet:create` 的人只要猜到 `assignmentId`/幂等键，就能拿到别部门施工單（客户名、工时、材料、照片 id）。修法：命中后仍按 `worksheets.get(id)` 走 scoped 读取，或校验 `assignment.dept_id` 命中本部门。

**I-2 移动端任务列表漏驳喉工（A-03 未落地）**

`myTasks` 只判 `a.operator_id = ?`（[WorksheetMapper:184-186](file:///tmp/m4/backend/evr-infra/src/main/java/hk/evr/infra/mapper/WorksheetMapper.java#L184-L186)），而 scope 片段已含 A-03 的驳喉工（[ScopeFragmentFactory:77-85](file:///tmp/m4/backend/evr-common/src/main/java/hk/evr/common/scope/ScopeFragmentFactory.java#L77-L85)）。实测驳喉工 `MYTASKS=0` 却能按 id 读单——列表与详情的可见口径不一致。修法：`OR EXISTS (SELECT 1 FROM assignment_hose_worker h WHERE h.assignment_id = a.id AND h.worker_operator_id = ?)`。

**I-3 上游单头自洽性只靠 DB CHECK 兜底，且未翻译为 422**

`InvoiceService.create` 只校验「Σ行 = SO.subtotal」（[L137-143](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/InvoiceService.java#L137-L143)），未校验 `SO.subtotal − SO.discount + SO.tax = SO.total`。SO 单头被改 0.01 时落到 `ck_invoice_balance`（[V9:385](file:///tmp/m4/backend/evr-app/src/main/resources/db/migration/V9__m4_worksheet_billing.sql#L385)），抛 `DataIntegrityViolationException` → 客户端 500。修法：① create 前置断言 SO 单头自洽（与 `FinanceSalesOrderService.create` 对报价的 `checkTotals` 对称）；② 全局异常映射把 `23514` 翻译为 `BIZ_422_VALIDATION` 并带约束名。

**I-4 部门负责人可自建自审施工單（职责分离）**

`OPS_HEAD` 同时持 `worksheet:create/submit` 与 `worksheet:approve`（V10:46-59），实测 `PROBE9_SELF_APPROVE=OK`。若业务要求"審核人 ≠ 填報人"，需在 `WorksheetService.review` / `WorksheetApprovalHandler` 增加 `submittedBy != ctx.userId()` 校验（ADMIN 例外）。**此项需产品经理确认口径**，我不按个人偏好强推。

**I-5 销售对全公司发票可读可签（scope 过宽）**

V10 把 `invoice:read / invoice:sign` 授成 `ALL`（[V10__seed_m4.sql:75-80](file:///tmp/m4/backend/evr-app/src/main/resources/db/migration/V10__seed_m4.sql#L75-L80)），而 §5.3 为 INVOICE 专门实现了 `DEPT_CUSTOMER`（[ScopeFragmentFactory:137-145](file:///tmp/m4/backend/evr-common/src/main/java/hk/evr/common/scope/ScopeFragmentFactory.java#L137-L145)）。当前只有一个 SALES 部门所以看不出问题，多营业组时会直接越权签别组客户的发票。建议改 `DEPT_CUSTOMER`。

### 建议（不阻断）

| 编号 | 内容 |
|---|---|
| S-1 | `ScopeFragmentFactory` 对 `FIELD_WORKER` 在**跳过权限码校验**的情况下直接生成 SELF_OPERATOR 片段（[L30-38](file:///tmp/m4/backend/evr-common/src/main/java/hk/evr/common/scope/ScopeFragmentFactory.java#L30-L38)）。当前靠 HTTP 层 `@RequirePermission` 兜底，但任何只加 `@DataScope` 的新入口、或内部服务间调用都会静默放行（实测 `PROBE6_FW_LIST_WITHOUT_GRANT=OK`）。建议先 `scopeOf()` 校验再收敛为 SELF_OPERATOR |
| S-2 | `bindToWorksheet` 里 `attachments.bind()` 返回 false 时静默 `continue`（[AttachmentService:146-148](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/AttachmentService.java#L146-L148)），并发下"被他人抢先绑定"不会报错，建议区分并回 409 |
| S-3 | `FIN_MEMBER` 持 `invoice:void`（可作废已开立发票）而审批只有 HEAD。作废属高风险动作，建议限 HEAD 或双人复核（与 I-4 一并由产品裁量） |
| S-4 | 施工單重开后，已生成的报价/销售订单/发票既不重算也不标记失效（`reopen` 只改自身状态）。建议重开时校验"是否已进入报价"，已进入则要求先作废下游单据并留痕 |
| S-5 | `schema-guard/required-objects.txt` 未登记 `ck_invoice_balance`、`ck_attachment_mime/size`、`ck_ws_material_qty`，这三个恰是金额/文件安全的兜底约束，建议补上 |
| S-6 | `WorksheetService.view()` 逐条查 materials/copies/photos（[L465-497](file:///tmp/m4/backend/evr-app/src/main/java/hk/evr/app/service/WorksheetService.java#L465-L497)），列表 pageSize=100 时约 300 次查询，建议批量取 |

---

## 核对方法说明

- 探针为临时用例（`M4ProbeTest`），在真 PG16 上以**真实员工号**装载 `ScopeContext`（含 `operator_id`、角色、`role_permission`）后调用服务层，10 组、共 40+ 条断言全部通过；**探针文件已删除、未提交**。
- 阶段一先跑全量 `mvn -pl evr-app -am test` 确认基线 113 项全绿，阶段二删探针后复跑仍 113 项全绿（确认未污染仓库）。
- 工作区仓库仍在 `trae/agent-8db53dd9b6bc8480` 分支，本次仅新增本报告；审查用的 `7ec3912` 在 `/tmp/m4` 独立 worktree 中，已移除。
