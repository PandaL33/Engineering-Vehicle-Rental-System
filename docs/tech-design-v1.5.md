# 工程车租赁系统（泵車租賃 / 混凝土泵送业务管理）技术方案与数据模型 v1.5

| 项目 | 内容 |
|---|---|
| 文档版本 | **v1.5（按 `signoff-v1.4.md` 签字核对意见：R-6、R-7、R-2、R-4 + 文档闭环 R-1/R-3/R-5）** |
| 上一版本 | v1.4（`tech-design-v1.4.md`，保留不覆盖）；v1.3 及更早亦保留 |

| 编制日期 | 2026-12-30 |
| 修订依据 | ① `design-review.md` v1.0（B-01~B-12 关闭）；② `decisions.md` v1.1（DC-01~DC-08）；③ `review-v1.1.md`（NB-01~NB-07 关闭）；④ **`review-v1.3.md` 第三轮：NC-01~NC-16 + NS-11~NS-16，结论"有条件通过"**——本版按 §4 的定点签字要求只改 8 组内容，见 0.7 |
| 输入 | 《需求规格说明书》v1.0（`requirements.md`，20 模块 / 85 功能 / 8 角色 / 18 状态 / 40 迁移 / 24 条验收标准 / 20 条假设）+《业务流程.docx》Step1–Step5 |
| 交付对象 | 产品经理、代码审查员、测试工程师、管理者 |
| 本轮范围 | 架构、模块、数据模型、接口、权限、审批引擎、移动端、集成边界、部署与分期。**不含**业务代码实现、UI 视觉稿、运维手册 |
| 约定 | 正文简体中文，业务术语保留繁体（泵車、地盤、機手、駁喉工、驗機、落石屎、對數）；需求条目编号沿用需求文档（F-xxx / AC-xx / T-xx / H-xx / V-xx / P-xx / A-xx）；评审条目沿用 `B-xx`（阻断）/`M-xx`（重要）/`D-xx`（待决策） |

---

## 0. 阅读指引与方案主线

### 0.1 本文如何对应需求的四项强制约束

| 约束 | 需求原文摘要 | 本方案落点 |
|---|---|---|
| C1 部门级权限 | 普通用户只能看/编辑自己部门内容，管理者可看所有流程 | 第 5 章：`权限码 × 数据范围` 双维度鉴权，**在仓储层强制注入过滤条件**，非前端隐藏 |
| C2 泵車可追踪、可选 | 泵車情况可追踪，派车时可选泵車 | 3.2 / 3.11 / 3.12：状态机 + 时段排他约束 + 可用池查询接口 |
| C3 手机看单 + 施工单上传 + 财务直接开票 | 手机端看订单，上传后财务可直接生成 Invoice | 第 7 章：PWA + 离线队列 + 服务端计价引擎（工时/材料一次性带入） |
| C4 逐部门负责人审核 | 每个部门需有负责人审核确认后才流转 | 第 6 章：可配置审批流 + 四部门**并行会签**（AP-3~AP-6） |

### 0.2 方案主线（一句话）

> **以「订单」为聚合根、以「状态机 + 审批实例」为流转骨架、以「数据范围过滤」为安全底座**的三层单体模块化架构：一个 **OpenJDK 11 + Spring Boot 2.7** 的模块化单体后端 + 一个 **Vue 3** 前端（可复用出移动端 `/m`）+ PostgreSQL 承担并发正确性与报表查询，外部系统（SAP / QuickBooks / WhatsApp）全部走**端口-适配器**，默认降级为「导入导出 + 人工确认」也能跑完整条主链路。

### 0.3 设计原则

1. **正确性优先于灵活性**：派工冲突、金额一致性、审批顺序这三类问题用数据库约束 + 状态机硬校验保证，不依赖 UI。
2. **可解释的自动化**：機手/泵車推荐只做「硬约束过滤 + 软性排序」，排序理由必须可在界面展示（需求 3.1 明确要求）。
3. **降级即常态**：SAP、QuickBooks 不可用时系统必须仍能接单→施工→开票→收款（A-13/A-14 假设）。
4. **审计不可绕**：金额、工时、加班、機手、泵車的变更一律双写「业务表 + 变更留痕表」，留痕表只增不改。
5. **不为假设写死**：需求第 8 章 20 条待确认项全部收敛为**配置项或枚举**，不散落在代码分支里（见第 11 章）。
6. **（v1.1 新增）单一真源先于冗余**：一处数据只允许一个权威表。时段权威 = `resource_booking`；金额权威 = 已审销售订单的快照行；可用性权威 = 占用区间而非瞬时状态；写作入口收敛为唯一 Service。
7. **（v1.1 新增）安全默认拒绝**：所有"动作型"接口、所有多态资源（附件）、所有原生 SQL，缺归属条件即报错，而不是"不加条件＝可见"。

### 0.4 v1.1 修订说明

#### 0.4.1 修订范围

本次只做设计修订，不写业务代码。修订覆盖：

- **12 条阻断问题（B-01~B-12）全部关闭**，逐条对照见 0.4.2 与第 15 章；
- **5 条与正确性直接相关的重要项同步处理**：M-04（缓冲叠加与默认时段）、M-07 与 M-10（一致性约束）、M-12（快照字段）、M-20（三处 DDL 与 ORM/迁移 drift，v1.2 由 Flyway 统一收敛）；
- 新增 **§3.15 数据模型变更补丁总表**（v1.0 → v1.1 的新增列/新约束/新索引/删除项），供复审逐条核对；
- 新增 **§15 修订记录** 与 **§16 阻断关闭对照表**。

#### 0.4.2 阻断关闭一览（详见 §16）

| 编号 | 一句话做法 | 修改后主要章节 |
|---|---|---|
| B-01 | `app_user.operator_id` 建立账号↔機手唯一绑定；`ScopeContext.operatorId` 参与 SELF 谓词；无绑定时 fail-closed | 3.2、3.4、5.3、5.5 |
| B-02 | 6 张核心单据表补齐 `dept_id/owner_dept_id`；scope 解析改为 `(permCode, resourceType)` 二元组；详情按子资源二次过滤 | 3.0、3.5、3.6、3.7、5.1、5.3 |
| B-03 | 所有动作型接口统一 `ActionGuard`：任务归属 + 单据状态 + 部门负责人三重校验；代审白名单 | 4.0、5.4、6.3 |
| B-04 | 新增迁移 `ASSIGN_RESUBMIT (S5→S5)`，对应需求 T17a；状态机可达性测试作为 CI 门禁 | 6.1、6.5 |
| B-05 | 会签判定改为「已批数 = 应有数」，`expected_task_count` 建实例时固化；`VOIDED` 不参与判定且有重建守卫 | 3.8、6.2 |
| B-06 | 排他约束冲突改为 `SAVEPOINT` + `ROLLBACK TO` 后回查；补 `40001/40P01` 重试 | 3.10 |
| B-07 | 连接串固定 `timezone=UTC`；所有 `date→timestamptz` 显式 `AT TIME ZONE 'Asia/Hong_Kong'`；唯一 `toOccupiedRange()` 出口；跨日时段口径 | 3.0、3.5、3.10、3.12 |
| B-08 | Invoice 行 = 销售订单行**深拷贝**，不重算；`reconcile` 只校验结构与合计；重算仅做预览提示 | 7.5、3.7 |
| B-09 | `invoice/payment` 增加 `allocated_amount/credited_amount` 汇总列 + CHECK；核销前 `FOR UPDATE` 锁行 | 3.7、6.3 |
| B-10 | QB 幂等键改为不可变业务号 `qb:invoice:<invoice_no>`；`integration_sync` 唯一键调整 + 允许同键重试 | 3.8、8.3 |
| B-11 | 附件补 `owner_dept_id/uploaded_by_operator_id`；presign 服务端解析 owner 并鉴权；一次性绑定；下载走 `assertInScope` | 3.8、4.9、7.2、8.6 |
| B-12 | `pump.status` 降级为展示派生态，不作校验依据；维修/占用统一由 `resource_booking` 判定；缺口口径统一 | 3.4、3.11、3.12 |

#### 0.4.3 与 `decisions.md` v1.1 的口径对齐

`decisions.md` v1.1 已将 DC-01~DC-08 全部**按推荐值确认**（含配置开关）。本方案与其保持一致，并在其基础上做了 3 处**技术口径修正**（属评审 B 系列要求，不改变业务结论，只修正落地方式）：

| 决策 | 业务结论（decisions.md） | 本方案落点 | 本方案的技术修正 |
|---|---|---|---|
| DC-01 A-02 | 1 张单据 × 3 联，第二张仅留开关 | `worksheet` + `worksheet_copy(WHITE/BLUE/YELLOW)`；`dict_item(type='WORKSHEET_FORM')` | 无 |
| DC-02 A-04 | 8h/台班、加班 1.5 倍（单档）、最低 1 台班、夜间/假日默认 0、规则只增不改 + 行级快照 | `pricing_rule` 默认值 + `EXCLUDE` 唯一生效 + 行级 `rule_snapshot`（3.3、3.7） | 无（与 M-12 一致） |
| DC-03 A-01 | 轻账号 `FIELD_WORKER`、挂 OPS、`scope=SELF`、OTP | `app_user.is_external` + `operator_id` 绑定 + SELF 谓词（3.2、5.3） | **`decisions.md` 写 `assignment.operator_id = ctx.userId`，v1.1 按 B-01 改为 `ctx.operatorId`（账号与機手分离）** |
| DC-04 A-06 | Operation 定人数、散喉部派人员、不足走 AP-5 驳回 | `order_requirement.hose_worker_qty` vs `assignment_hose_worker`，X-07 阻断 | 无 |
| DC-05 A-13/T-05 | 目标 QBO API；**P0 用 CSV + 银行流水导入**；收款权威 = QB | `integration_sync` + `CsvQuickBooksAdapter` + `payment.source/external_id`（8.3） | **幂等键由 `qb:<entity>:<localId>:<version>` 改为 `qb:<entity>:<业务号>`（B-10，防重复入账）** |
| DC-06 A-15 | 未出车不计费且**不开票**；已出车收出场费；**不支持 0 元 Invoice** | 取消分支 + `TOWING` 附加费行；`invoice.total > 0` 才生成 | 无（v1.0 曾写"支持 0 元 Invoice"，v1.1 已删除该表述） |
| DC-07 T-04 | 1 派工 = 1 泵車 + 1 機手；轮班用**同车不同时段多条派工** | `assignment` 单值 + `resource_booking` 排他 | **唯一键修正：`decisions.md` 指出 `UNIQUE(requirement_id, pump_id)` 会误拦同车两段接力，v1.1 已删除该唯一键，改由「时段不重叠」保证（见 3.5 注）** |
| DC-08 R-06 | 整单聚合推进 + 行级 4 态子状态；按订单开票 | `ORDER_FSM` 三个守卫 `ALL_REQUIREMENTS_ASSIGNED / ALL_DEPT_TASKS_CONFIRMED / ALL_REQUIREMENTS_DONE`（6.1） | 无 |
| D-04（评审）SAP vs 系统报价金额权威 | decisions.md 未单列；评审列为待决 | **系统内报价为唯一金额权威**，SAP 单号归档，差异需负责人审批（8.2） | 若改为 SAP 权威，需增 SAP 报价行导入与逐行比对 |

> **已同步**：`requirements.md` v1.2 已包含 `T17a`（S5→S5 派工重提）与 `AC-25`，与 §6.1 的 `ASSIGN_RESUBMIT` 一一对应；v1.3 此处"仍未包含 T17a"的表述已过时，本版删除（NC-13）。

### 0.5 v1.2 技术栈变更说明

业务方确定后端为 **OpenJDK 11 + Spring Boot**、前端为 **Vue**。本次只换实现技术，**业务模型、权限模型、状态机、接口语义、数据表全部不变**（v1.1 的 12 条阻断关闭结论全部保留）。对应关系如下：

| 关注点 | v1.1（TypeScript） | v1.2（Java / Vue） | 影响 |
|---|---|---|---|
| 后端框架 | NestJS 10 + Fastify | **Spring Boot 2.7.18**（JDK 11 上限，见 T-11） | 模块化改为 Maven 多模块 + 分包 |
| 鉴权链 | Guard 链（4 个 Guard） | Spring Security Filter + `HandlerInterceptor` + MyBatis 拦截器 | 语义一致，落点从"路由装饰器"变"注解 + 拦截器" |
| 数据范围 | Prisma 扩展注入 `where` | **MyBatis `DataScopeInterceptor` 改写 SQL** + `ScopedRepository` | 比 v1.1 更底层，绕过面更小（可改到 XML 语句级） |
| ORM/迁移 | Prisma schema + 手写迁移 | **MyBatis-Plus + Flyway**（单一 DDL 入口） | M-20 的 drift 风险结构性消除 |
| 定时/队列 | BullMQ | **`@Scheduled` + ShedLock + DB 扫描** | 同时修掉 M-21（Redis 丢失即不触发） |
| 前端 | Next.js 14 + React + AntD | **Vue 3.4 + Vite + Element Plus** | 页面结构与交互不变；`/m` 移动端仍为同应用路由组 + PWA |
| 类型共享 | 单语言共享 TS 类型 | **OpenAPI 单一真源** + 前端生成类型 | 这是本栈的主要代价，用 CI 校验生成物兜住 |
| PDF | headless Chromium | **Thymeleaf + openhtmltopdf** | 少一个运行时依赖，CSS 支持收窄（T-12） |
| 测试 | Vitest / Testcontainers / Supertest | **JUnit 5 / Testcontainers / MockMvc** + Vitest / Playwright | 断言口径不变 |
| 可执行产物 | Node 进程 | `app.jar`（API）+ `app.jar --spring.profiles.active=job`（定时） | compose 里 `api` 与 `job` 两个服务 |

> **本次未改动**：第 3 章全部表结构、第 4 章接口语义（仅示例代码换语言）、第 5/6 章权限与审批规则、第 8 章集成边界、第 10 章分期（M0–M6 交付内容不变，仅 M0 的"骨架"改为 Maven + Vue）。

### 0.6 v1.3 修订说明（第二轮复审）

本轮**不改业务规则、不改技术栈**（仍是 JDK 11 + Spring Boot 2.7 + MyBatis-Plus + Vue 3），只修"方案自身不自洽 / 会直接导致实现失败"的问题。7 条新阻断的共同特征是：**文档里两条约束互斥，或断言与实现口径不一致**。

| 编号 | 性质 | 一句话 | 关节点 |
|---|---|---|---|
| NB-01 | 越权反向失效 | `DEPT_DOWNSTREAM` 与 `dept` 取交 → 四个下游部门结果集恒空，且 AC-19 只测否定断言所以假通过 | 去掉 `dept` 交项，改**纯任务驱动**；`owner_dept_id` 语义收敛为"当前待办部门" |
| NB-02 | 事务自噬 | 写 `ESCALATED` 后立刻 `throw` → 状态与审批双双回滚，"卡住"变成"无痕" | 拆事务（`REQUIRES_NEW`）/ outbox；补 `EXPIRED` 出口与重派路径 |
| NB-03 | Schema 自相矛盾 | booking 列 `NOT NULL` 与"DRAFT 不落 booking"互斥 → 草稿根本插不进去 | 改**可空 + 状态 CHECK**，草稿 TTL |
| NB-04 | 唯一索引冲突 | 只 VOID `CONFIRMED`，`PENDING/REJECTED` 残留占唯一键 → 首次重提 500 | 驳回**全量 VOID** + 重建**幂等 upsert** |
| NB-05 | 键维度错 | 实例唯一键以 `order_id` 为维度，一单多施工單时 AP-7 互斥 | 改**对象维度**（`object_type/object_id/flow/node`） |
| NB-06 | 权限与触发器互斥 | 收回 `UPDATE` 后 invoker 触发器封口必然 `42501` | 改 `SECURITY DEFINER` / 存储过程，按 `code` 封口 |
| NB-07 | Schema 自相矛盾 | 未绑定态必须落库，但 `owner_dept_id NOT NULL` | 改**可空 + 绑定完整性 CHECK**，绑定后由 owner 反查写入 |

同时处理 12 条与正确性直接相关的 NI 项（SELF 拆分、代审双门、`work_date` 基准、开票守卫全覆盖、`allocated+credited<=total`、QB P0 口径、`pump` 双写拆分、移动端三步、`v_assignment` 补 `buffer_*`、`field_change_log` 分区主键与单写）。详见 **§17 NB 关闭对照表** 与 **§18 放行条件逐条对照**。

### 0.7 v1.4 修订说明（第三轮复审定点修订）

第三轮结论为**有条件通过**（M0/M1 可开工，M2/M3/M4 待闭环）。3 条新阻断的共同特征是「修完之后没人接着走」——升级后没有恢复路径、超时后仍算存活、scope 引用了不存在的列。本轮**只改 `review-v1.3.md` §4 点名的 8 组内容**，不动其它章节结构。

| 分组 | 编号 | 修改要点 | 位置 |
|---|---|---|---|
| 会签口径 | **NC-03** | `alive` SQL 改为 `IN ('APPROVED','PENDING','REJECTED')`，与正文一致；`EXPIRED` 不再算存活 | 3.8 |
| 升级恢复 | **NC-01** | 新增 `resumeFromEscalated()`（实例回 `PENDING` + `EXPIRED` 任务重派 + `repair_count`）；`decide()` 对 `ESCALATED` 给出专门错误码引导恢复；`reassign` 复用同一方法 | 6.2 |
| scope 列名 | **NC-02** | 施工單改经 `assignment.operator_id` / `assignment_hose_worker.worker_operator_id`；`DEPT_CUSTOMER` 只用 `customer.dept_id`（不新增列/迁移）；新增 `declaredRefs()` + `SchemaGuard` 列名元数据校验 | 5.3 |
| 建实例取参 | **NC-04** | 拆 `openCountersign()` / `openSequential()`，`flowCode/nodeCode/expectedTaskCount/depts` 全部取自 `cmd` 或 `nodes` 推导 | 6.2 |
| 任务唯一键 | **NC-06/07** | `department_task` 只保留 **一份** 全量唯一索引（删 3.5 的部分索引），`assignment_id` 用 `COALESCE` 哨兵 | 3.5、6.2 |
| 作废范围 | **NC-05** | 驳回只作废 `PENDING` 的 `approval_task`，保留 `APPROVED` 事实；`department_task` 仍全量作废 | 6.2 |
| 拦截器安全 | **NC-08/09** | 片段只产出「占位符 + 参数 Map」，`clone` 出新 `MappedStatement`；拦截器同时挂 `update`；`ScopedRepository` 断言影响行数=1；ArchUnit 禁 `updateById` | 5.3 |
| 文档清理 | NC-12/13/14、NS-11 | A-15 删"0 元票"、`CHECK (total > 0)`；三处 T17a 标"已同步"；§16.1 M-07/M-10 改现行做法；M-07 注改"buffer 为快照" | 3.7、11.1、13、16.1、19 |
| 顺带 | NS-12~16 | `seq_no` 服务端生成、CN 上限、`invoice_no` 全表唯一、绑定去掉 24h 窗（改 7 天清理）、维修单时间必填 | 3.4、3.5、3.7、3.8 |

> 与 §18 的差别：本轮**不再自评 ✅**。`review-v1.3.md` §4 要求"每行挂可由 CI 复现的证据"，因此 §12 增了 3 条断言（升级可恢复、EXPIRED 必升级、scope 列名可校验），§18 相应 4 行改为"✅ 关闭（v1.4 补齐 NC-xx）"并注明用例名。

---

## 1. 技术栈与总体架构

### 1.1 选型总览

| 层次 | 选型 | 版本基线 | 说明 |
|---|---|---|---|
| 运行时 | **OpenJDK 11（LTS）** | 11.0.x（Temurin/Zulu） | 业务方指定。**关键约束：Spring Boot 3.x 要求 JDK 17，故本方案锁定 Spring Boot 2.7.x**（2.7.18 为 2.7 线最后一个开源版本），并在 11.3 记为技术假设 T-11 |
| 后端框架 | **Spring Boot 2.7** + Spring MVC（内嵌 Tomcat） | 2.7.18 | 成熟稳定、运维熟悉；`javax.*` 命名空间（非 Jakarta），第三方库兼容面最广 |
| 安全 | Spring Security + jjwt 0.11 | — | 过滤器链承载"认证 → 权限码 → 数据范围"三段，等价于 v1.1 的 Guard 链 |
| 持久层 | **MyBatis-Plus 3.5** + 手写 XML/SQL | 3.5.x | 单据/报表以手写 SQL 为主，数据范围用 MyBatis 拦截器改 SQL 注入（比 JPA 更可控）；分页/乐观锁用插件 |
| 数据库迁移 | **Flyway 8.5**（社区版支持 PG16 需 8.5+） | 8.5.x | **全量 DDL 由 Flyway 管理，不引入 ORM 自动建表**——v1.1 的 Prisma drift（M-20）问题自然消失 |
| 前端 | **Vue 3.4** + Vite 5 + TypeScript + Element Plus 2 | Vue 3.4 / Vite 5 | 业务方指定；Element Plus 的 Table/Form/Descriptions 覆盖桌面端表单密集场景 |
| 前端状态/路由 | Pinia 2 + vue-router 4 | — | |
| 移动端 | 同一 Vue 应用的 `/m` 路由组 + PWA（vite-plugin-pwa + Web Push） | — | 不做原生 App（理由见 1.3） |
| 后端构建 | Maven 3.9 多模块（`evr-parent`） | — | 单一可执行 `app.jar` + `job.jar`（或同进程 `@Scheduled`） |
| 缓存/队列 | Redis 7（缓存 + 分布式锁 ShedLock）+ **Spring `@Scheduled` 扫描** | — | v1.1 的 BullMQ 延时任务改为"DB 为准 + 定时扫描"，同时解决 M-21（Redis 丢失导致 SLA 永不触发） |
| 文件存储 | S3 兼容（生产 MinIO）+ MinIO Java SDK | — | 预签名直传，照片不经过应用进程 |
| 鉴权 | JWT（access 15min + refresh）+ Spring Security | jjwt 0.11 | 移动端 refresh 延长至 14 天（A-01/DC-03） |
| PDF | **Thymeleaf 模板 + openhtmltopdf（OpenPDF）** | 1.0.x | 纯 JVM 链路（无 headless 浏览器），内嵌 Noto Sans HK 解决繁体中文；报价单/Invoice/对账单共用模板 |
| 接口契约 | springdoc-openapi 1.6 生成 OpenAPI 3，前端 `openapi-typescript` 生成类型 | — | Java 与 TS 不再共享类型，改由 OpenAPI 做唯一真源（见 1.3 代价） |
| 参数校验 | Jakarta Bean Validation（`javax.validation`）+ 自定义注解 | — | 与 `@RequirePermission` 同层，错误统一转 `BIZ_4xx` |
| 对象映射 | MapStruct 1.5 | — | DTO ↔ 实体转换编译期生成，避免反射开销 |
| 可观测 | Logback + MDC（requestId）+ Spring Boot Actuator `/healthz` `/readyz` `/metrics` | — | 慢 SQL 由 MyBatis 拦截器打印 |
| 测试 | JUnit 5 + Testcontainers（PG16）+ MockMvc/RestAssured；前端 Vitest + Playwright | — | 见第 12 章 |

### 1.2 架构分层

```
┌──────────────────────────────────────────────────────────────┐
│ 接入层  Nginx (TLS / gzip / 限流 / 静态资源)                    │
├───────────────────────────┬──────────────────────────────────┤
│ Vue 3 前端 (Vite 构建)     │  Spring Boot API (/api/v1)        │
│  - 桌面：订单/派工/财务     │  FilterChain: JwtAuth → Perm →    │
│  - /m 移动端（PWA 离线）    │               DataScope → Mask   │
├───────────────────────────┴──────────────────────────────────┤
│ 应用层（Spring 模块，按领域分包；跨模块只经应用服务/领域事件）      │
│ order │ dispatch │ resource │ worksheet │ billing │ workflow   │
│ customer │ site │ collab │ notify │ report │ audit │ integration│
├──────────────────────────────────────────────────────────────┤
│ 领域层：聚合（Order / Assignment / WorkSheet / Invoice）、        │
│         状态机定义（OrderFsm）、硬约束校验器、计价引擎（纯 POJO）  │
├──────────────────────────────────────────────────────────────┤
│ 基础设施层：MyBatis-Plus Mapper（数据范围拦截器）、Outbox、        │
│             Spring @Scheduled + ShedLock、MinIO、PDF、            │
│             SAP/QB/WhatsApp 适配器（@ConditionalOnProperty）      │
├──────────────────────────────────────────────────────────────┤
│ PostgreSQL 16（主库 + 可选只读副本） │ Redis │ MinIO              │
└──────────────────────────────────────────────────────────────┘
```

**关键横切点**

- **鉴权链**：`JwtAuthenticationFilter` → `PermissionFilter/Interceptor`（功能权限码）→ `DataScopeInterceptor`（MyBatis 层改写 SQL）→ `FieldMaskAdvice`（响应脱敏）。四者都在**进入 Service 之前**完成；`ScopeContext` 由 `ThreadLocal`（`ScopeContextHolder`）持有，**不接受任何请求参数覆盖**（见 5.3）。
- **一致性**：状态变更与领域事件同事务写 `outbox_event`；`OutboxPoller`（`@Scheduled` + ShedLock 单实例）负责派发，保证"状态改了但没通知"不会发生。
- **幂等**：`Idempotency-Key` 由 `IdempotencyInterceptor` 统一处理（Redis `SETNX` + DB 兜底），移动端离线重传、QuickBooks 同步、收款核销均依赖（F-1404、AC-24）。
- **事务**：`@Transactional` 只包领域写操作，**外部调用一律在事务外/异步**（见 8.5）。

### 1.3 关键取舍与理由

> 技术栈（Java 11 + Spring Boot / Vue）为业务方决定，本节不再论证"该不该用"，而是说明**在该栈内如何取舍**，以及这个栈带来的代价与补偿措施。

| 决策 | 选择 | 放弃的方案 | 理由 |
|---|---|---|---|
| Spring Boot 版本 | **2.7.x** | Spring Boot 3.x | **JDK 11 不支持 Boot 3（要求 17）**。2.7 仍维护且生态完整；代价是无法使用 Boot 3 的 GraalVM 原生镜像与 `jakarta.*` 新生态，已在 11.3 记为 T-11 |
| 前后端分离 vs 服务端渲染 | 分离（Vue SPA + REST API） | Thymeleaf 全栈渲染 | 移动端、打印、未来对接方共用一套 API；权限与数据范围必须在**单一服务端入口**强制（P-02） |
| 单体 vs 微服务 | **模块化单体**（Maven 多模块 + 分包隔离） | 微服务 | 日订单百级、用户 ≤200；跨模块事务（订单状态+派工+会签+审计）在一个 `@Transactional` 内闭环 |
| 持久层 | **MyBatis-Plus + 手写 SQL** | Spring Data JPA / Hibernate | 本系统核心是"排他约束 + 窗口函数 + 报表"，JPA 在这三处会退化为大量 native query；MyBatis 的**拦截器**能在 SQL 层统一注入数据范围（P-02 的落地点），比 JPA 的 `@Filter`/Specification 更难被绕过。CRUD 用 MyBatis-Plus 的 `BaseMapper` 保持效率 |
| 前端框架 | **Vue 3 + Element Plus** | React + AntD | 业务方指定；Element Plus 的 `el-table`/`el-form`/`el-descriptions` 与本系统"表单密集、表格密集"高度匹配；Vue 上手门槛低，便于后续由客户 IT 接手维护 |
| 移动端 | **同仓库 `/m` 路由组 + PWA** | 原生 App / 小程序 / 独立 H5 工程 | 现场工人以拍照+填表为主；免应用商店审核与强制升级；与桌面端共用表单与校验。代价：iOS 后台推送弱 → 站内信为必达通道（7.4） |
| 定时任务 | **Spring `@Scheduled` + ShedLock + DB 状态** | Quartz 集群 / 外部调度 | 任务都是"扫描表 → 处理"，用 DB 作唯一真源最稳；Redis 只做加速，避免 M-21 的"延时消息丢失即永不触发" |
| 消息/事件 | **事务性 Outbox + 轮询** | RabbitMQ/Kafka | 当前量级无需独立 MQ 的运维成本；Outbox 同时解决"事件与状态不同步"。若未来需要，`OutboxPoller` 可换实现而不改业务代码 |
| 接口契约 | **OpenAPI 为唯一真源**（springdoc 生成 + 前端生成类型） | 前后端共享代码（v1.1 的 TS 单语言方案） | Java/TS 双语言后**失去类型共享**，这是本栈最大代价；用"后端生成 OpenAPI、前端 CI 校验类型过期即失败"补偿，并在 3.0 约定 DTO 命名与枚举值由契约锁死 |
| 状态存储 | 订单表 `status` 枚举 + 迁移流水表 | 事件溯源 | 18 态/40 迁移下，事件溯源会显著抬高查询与报表成本；"当前状态 + 全量流水"同样可审计 |
| 审批引擎 | 自研轻量引擎（DB 配置 + Java 状态机） | Flowable/Camunda | 形态固定为"线性节点 + 一段并行会签"，外挂 BPM 引入运维与学习成本；4 张表足够覆盖 F-1501~F-1505 |
| 报表 | 同库 SQL 视图 + 物化视图（MyBatis 查询） | 独立数仓 | 数据量小；账龄/缺口/绩效均可在 PG 内解决，预留只读副本 |
| 编号生成 | DB 序列 + 日期前缀（行锁） | Redis 自增 | Invoice"不可跳号"必须与开票事务同源；Redis 无法保证回滚后不跳号 |
| PDF | **openhtmltopdf + Thymeleaf** | headless Chromium | 少一个运行时依赖（无需 Chromium 容器），内嵌字体后繁体排版可控；复杂 CSS 支持弱于浏览器，模板按子集编写 |

### 1.4 非功能目标（P0 验收口径）

| 指标 | 目标 | 说明 |
|---|---|---|
| 并发用户 | 100 在线 / 30 并发写 | 单机 8C16G 足够 |
| 接口响应 | P95 < 500ms（列表/详情），P95 < 1.5s（缺口/账龄报表） | 超过则走物化视图 |
| 照片上传 | 单张 ≤ 5MB（服务端压缩至 ≤ 1MB）、弱网可续传 | F-1403/F-1404 |
| 可用性 | 工作时间 99.5%（单机 + 每日备份 + 4h RTO） | 见 9.3 |
| 数据保留 | 单据与审计日志 ≥ 7 年，附件 ≥ 7 年 | 香港公司账务留存惯例，可按 A-20 调整 |
| 时区 | 存 UTC（`timestamptz`），展示固定 `Asia/Hong_Kong` | 避免跨日边界导致工时/账龄错位 |
| 金额精度 | `numeric(14,2)`；工时 `numeric(6,2)`，步长 0.5 | A-04 |

---

## 2. 模块划分与目录结构

### 2.1 领域模块与需求模块的映射

| 后端模块 | 职责 | 覆盖需求模块 | 对外依赖 |
|---|---|---|---|
| `org` | 部门、用户、岗位、角色、权限码、数据范围策略 | M16 | — |
| `customer` | 客户档案、联系人、查重、SAP 客户号、协议价 | M1、F-1104 | `integration` |
| `site` | 地盤档案、作业约束、黑名单、距离矩阵 | M8 | `resource` |
| `resource` | 泵車台账/状态/证件/维修工单；機手档案/证件/黑名单/等级 | M6、M7 | — |
| `order` | 订单聚合、需求行、状态机、改期/取消、重复单检测 | M2、M3 | `customer`、`site`、`workflow` |
| `dispatch` | 機手候选与校验、泵車候选与校验、派工落库、冲突校验、缺口预警 | M4、M5、M17(F-1701) | `resource`、`site`、`notify` |
| `collab` | 部门任务生成、部门确认/驳回、拖车/泵管/駁喉工安排 | M9 | `workflow` |
| `worksheet` | 施工單（三联）、工时/加班计算、照片、审核、版本更正 | M10 | `order`、`audit` |
| `billing` | 报价单、销售订单、Invoice、签名、贷项通知单、收款核销、账龄 | M11、M12、M13 | `worksheet`、`integration`、`pricing` |
| `pricing` | 型号/材料/计价规则、客户协议价、金额试算引擎 | M18 | — |
| `workflow` | 审批流定义、审批实例/任务、并行会签、驳回白名单、SLA | M15 | `notify` |
| `notify` | 站内信、Web Push、邮件、短信/WhatsApp 适配、待办中心 | M17 | `integration` |
| `report` | 运营看板、部门绩效、客户收支、账龄、缺口看板 | M19 | 只读查询 |
| `audit` | 操作日志、字段变更对比、导出留痕 | M20 | 全局拦截 |
| `integration` | SAP / QuickBooks / WhatsApp 端口与适配器、同步任务、降级导入导出 | 集成 | 外部 |
| `files` | 附件、预签名上传、EXIF 剥离、版本 | 全局 | S3 |

### 2.2 目录结构（Maven 多模块 + Vue 单仓）

```
engineering-vehicle-rental/
├─ backend/
│  ├─ pom.xml                          # evr-parent（dependencyManagement 锁版本）
│  ├─ evr-common/                      # 横切：错误码、Result、ScopeContext、幂等、脱敏注解
│  │  └─ src/main/java/hk/evr/common/
│  │     ├─ auth/        JwtAuthenticationFilter, CurrentUser, ScopeContextHolder
│  │     ├─ rbac/        @RequirePermission, PermissionInterceptor, PermCode
│  │     ├─ scope/       @DataScope, ScopeContext, DataScopeInterceptor（MyBatis）
│  │     ├─ mask/        @MaskField, FieldMaskAdvice
│  │     ├─ idempotency/ IdempotencyInterceptor（Redis + DB）
│  │     ├─ errors/      BizError, ErrorCode(BIZ_4xx), GlobalExceptionHandler
│  │     ├─ outbox/      OutboxEvent, OutboxPoller(@Scheduled + ShedLock)
│  │     └─ fsm/         TransitionDef, TransitionRegistry, FsmExecutor
│  ├─ evr-domain/                      # 领域模型 + 状态机定义 + 计价引擎（无 Spring 依赖）
│  │  └─ src/main/java/hk/evr/domain/
│  │     ├─ order/       RentalOrder, OrderRequirement, OrderFsm, StatusAggregator
│  │     ├─ dispatch/    Assignment, BookingService, ConflictChecker, CandidateScorer
│  │     ├─ worksheet/   WorkSheet, WorkHourCalculator
│  │     ├─ billing/     Quotation, SalesOrder, Invoice, InvoiceCopier, Reconcile
│  │     ├─ pricing/     PricingEngine（纯函数，可单测）, PricingRule
│  │     └─ workflow/    ApprovalInstance, ApprovalTask, CountersignPolicy
│  ├─ evr-infra/                       # 仓储与外部适配
│  │  └─ src/main/java/hk/evr/infra/
│  │     ├─ mapper/      *Mapper.java（MyBatis-Plus BaseMapper）
│  │     ├─ repository/  ScopedRepository（统一注入 scopeWhere）
│  │     ├─ storage/     MinioStorageService（预签名/EXIF）
│  │     ├─ pdf/         PdfRenderer（Thymeleaf + openhtmltopdf）
│  │     └─ integration/ ports/, adapters/{sap,quickbooks,whatsapp}/, csv/
│  ├─ evr-app/                         # 启动 + 编排 + 接口
│  │  └─ src/main/java/hk/evr/app/
│  │     ├─ config/      SecurityConfig, MyBatisConfig, ShedLockConfig, OpenApiConfig
│  │     ├─ api/         {order,dispatch,resource,worksheet,billing,workflow,...}/XxxController
│  │     ├─ service/     应用服务（事务边界）
│  │     └─ job/         SlaScanJob, ShortageDailyJob, QbSyncJob, OutboxPollerJob
│  └─ src/main/resources/
│     ├─ mapper/         *.xml（复杂查询、候选/缺口/账龄 SQL）
│     ├─ db/migration/   V1__init.sql …（Flyway；含排他约束、触发器、视图）
│     └─ templates/      invoice.html / quotation.html / statement.html（Thymeleaf）
├─ frontend/
│  ├─ src/
│  │  ├─ router/         index.ts（桌面 + /m 路由组）
│  │  ├─ stores/         auth.ts, scope.ts（Pinia）
│  │  ├─ api/            client.ts（axios + 拦截器）, generated/（openapi-typescript 产出）
│  │  ├─ views/desktop/  order/ dispatch/ billing/ report/
│  │  ├─ views/mobile/   tasks/ worksheet-new/ approvals/
│  │  ├─ components/     PermissionButton, StatusTag, MaterialPicker
│  │  └─ utils/          offline-queue.ts（IndexedDB 幂等队列）
│  └─ vite.config.ts     （vite-plugin-pwa / proxy / 分包）
├─ deploy/
│  ├─ docker-compose.yml, nginx/conf.d/, backup/, .env.example
└─ docs/  requirements.md, tech-design*.md, design-review.md, decisions.md, test-cases.md, adr/
```

### 2.3 模块依赖规则（代码审查检查项）

1. **单向依赖**：`evr-app → evr-domain → evr-common`，`evr-infra` 只被 `evr-app` 依赖；`evr-domain` **不得依赖 Spring/MyBatis**（纯 POJO，保证计价与状态机可无容器单测）。跨领域读数据只经对方 `XxxQueryService`（只读接口），禁止直接 join 对方私有表。
2. **Controller 不注入 Mapper**：一律 `Controller → AppService(@Transactional) → ScopedRepository → Mapper`。`DataScopeInterceptor` 在 MyBatis 层改写 SQL，任何绕过 `ScopedRepository` 的直接 Mapper 调用都由 CI 静态检查（ArchUnit 规则）拦截。
3. **状态变更只走状态机**：任何 `UPDATE rental_order SET status` 必须经 `OrderFsm.transition()`；ArchUnit 断言"`RentalOrderMapper.updateStatus` 仅允许被 `FsmExecutor` 调用"。
4. **跨模块副作用走 Outbox 事件**（如「订单取消 → 释放占用 + 关闭部门任务 + 通知」），不在同一调用链里直接调其他模块 Service。
5. **金额计算只来自 `evr-domain/pricing`**，`billing` 包不得自写乘法（保证 AC-14「逐行一致」）。
6. **原生 SQL 必须带 scope 片段**：`resources/mapper/*.xml` 中含 `<!-- scope -->` 占位，未引入 `scopeFragment` 的语句由启动自检拒绝加载（M-03）。
7. **触发器是派生数据的唯一写入方**（放行条件 #13）：`field_change_log`、`pump_status_log(DERIVED)`、`resource_booking` 的一致性校验、`pricing_rule` 封口，全部只由 DB 侧写入；应用侧只写"人工位"（`pump.admin_status`、`department_task.status`）与会话变量（`SET LOCAL app.change_reason/app.request_id`）。任何"应用也写一遍"的实现视为违规——它必然产生双行/双值不一致（NI-11）。
8. **安全边界用 PG 权限表达，不靠约定**：应用账号对 `pricing_rule` 只有 `SELECT`（写入走 `SECURITY DEFINER` 存储过程）、对审计三表只有 `INSERT`；`SECURITY DEFINER` 函数必须 `SET search_path = pg_catalog, public`（NB-06）。

## 3. 数据库设计

### 3.0 通用约定

| 约定 | 规则 |
|---|---|
| 主键 | `id uuid`，应用层生成 UUIDv7（时间有序，索引友好）；`gen_random_uuid()` 仅作兜底 |
| 业务编号 | 单独列（`order_no` / `invoice_no` …）+ `UNIQUE`，编号不可改，作废保留 |
| 时间 | 一律 `timestamptz`，存 UTC；`work_date` 用 `date`（香港当地日期，用于派工/缺口聚合）。**连接串固定 `options=-c timezone=UTC`**（B-07） |
| 本地时间换算 | `date + time` → `timestamptz` 只能经 `toOccupiedRange()` / `toHktInstant()` 两个函数，且必须显式 `AT TIME ZONE 'Asia/Hong_Kong'`；代码评审禁止出现裸 `::timestamptz`（B-07） |
| 部门归属 | **所有业务表**必须带 `dept_id`（创建部门）与 `owner_dept_id`（当前责任部门），供 P-02 过滤。**B-02 强制清单**：`worksheet`、`quotation`、`finance_sales_order`、`invoice`、`payment`、`payment_allocation`、`department_task`、`attachment` 一律补齐，缺列视为建表不合规（CI 有列存在性断言） |
| 并发控制 | 所有可编辑聚合带 `version int`，更新带 `WHERE id=? AND version=?`，失败返回 `409 OPTIMISTIC_LOCK` |
| 逻辑删除 | 仅主数据（客户/地盤/機手/泵車/型号）允许 `deleted_at`；单据一律不删，用状态 `VOID` |
| 审计列 | `created_at / created_by / updated_at / updated_by` 全表必备 |
| 枚举 | 用 PG `enum` 类型或 `text + CHECK`（可加值用后者，避免 `ALTER TYPE` 锁表）；Java 侧由 `evr-common/constant` 的枚举 + OpenAPI 枚举值双向锁死（前端由生成类型获得同一份取值） |
| 快照 | 报价/销售订单/Invoice **行级**保存 `unit_price_snapshot`、`rule_snapshot jsonb`、`qty`、`amount`；单头另存 `price_rule_snapshot_id`（B-08/M-12，见 3.7） |
| 加密 | 機手证件号、银行账号等敏感列改为**应用层信封加密**（KMS 数据密钥 + 字段 AAD），库内只存密文与 `key_id`；另存 `id_card_hash` 供精确查重（评审 M-16，v1.1 采纳） |

### 3.1 核心实体关系（概览）

```mermaid
erDiagram
    department ||--o{ app_user : "归属"
    app_user }o--o{ role : "user_role"
    role ||--o{ role_permission : "权限码+范围"

    customer ||--o{ customer_contact : ""
    customer ||--o{ customer_price_agreement : ""
    customer ||--o{ site : "归属地盤"
    site ||--o{ site_operator_blacklist : ""

    pump_model ||--o{ pump : "型号"
    pump ||--o{ pump_document : "驗機/保险"
    pump ||--o{ maintenance_order : ""
    operator ||--o{ operator_license : ""
    operator ||--o{ operator_skill : ""

    customer ||--o{ rental_order : ""
    site ||--o{ rental_order : ""
    rental_order ||--o{ order_requirement : "多日/多车型需求行"
    rental_order ||--o{ order_state_transition : "迁移流水"
    order_requirement ||--o{ assignment : "派工派车"
    operator ||--o{ assignment : ""
    pump ||--o{ assignment : ""
    assignment ||--o{ assignment_hose_worker : "駁喉工"
    rental_order ||--o{ department_task : "四部门任务"
    rental_order ||--o{ worksheet : "施工單"
    worksheet ||--o{ worksheet_material : ""
    worksheet ||--o{ worksheet_copy : "白/蓝/黄"
    rental_order ||--o{ quotation : ""
    quotation ||--o{ quotation_line : ""
    quotation ||--o{ finance_sales_order : ""
    finance_sales_order ||--o{ invoice : ""
    invoice ||--o{ invoice_line : ""
    invoice ||--o{ invoice_signature : ""
    invoice ||--o{ payment_allocation : ""
    payment ||--o{ payment_allocation : ""
    invoice ||--o{ credit_note : ""

    rental_order ||--o{ approval_instance : "按节点"
    approval_instance ||--o{ approval_task : "会签/串签"
    rental_order ||--o{ attachment : ""
    rental_order ||--o{ field_change_log : ""
```

**表清单（56 张表 + 3 个视图，v1.1）**

| 分组 | 表 | 数量 |
|---|---|---|
| 组织与权限 | `department` `app_user` `role` `role_permission` `user_role` `approval_delegate` | 6 |
| 主数据 | `customer` `customer_contact` `customer_price_agreement` `site` `site_operator_blacklist` `pump_model` `material` `dict_item` `pricing_rule` **`site_transfer_matrix`（v1.1 新增）** | **10** |
| 资源 | `pump` `pump_status_log` `pump_document` `maintenance_order` `operator` `operator_license` `operator_skill` `operator_absence` | 8 |
| 占用（3.10） | `resource_booking` | 1 |
| 订单与派工 | `rental_order` `order_requirement` `order_state_transition` `assignment` `assignment_hose_worker` `department_task` | 6 |
| 施工單 | `worksheet` `worksheet_material` `worksheet_copy` | 3 |
| 计费 | `quotation` `quotation_line` `finance_sales_order` `finance_sales_order_line` `invoice` `invoice_line` `invoice_signature` `credit_note` `payment` `payment_allocation` | 10 |
| 审批与平台 | `approval_flow` `approval_instance` `approval_task` `attachment` `audit_log` `field_change_log` `notification` `outbox_event` `integration_sync` `number_sequence` `export_log` `shortage_alert` | 12 |
| 视图 | `ar_aging`（物化视图）、`v_assignment`（M-07）、`v_pump_live_status`（B-12） | 3 |

### 3.2 组织与权限（6 张）

**`department` 部门**

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| code | text | UNIQUE | `SALES`/`OPS`/`TOW`/`BLD`/`HOSE`/`WH`/`FIN`/`MGMT` |
| name | text | | 繁體名，如「營運部」 |
| parent_id | uuid | FK department | 支持二级（财务下挂财务/会计） |
| sort | int | | |
| is_active | bool | | |

**`app_user` 用户**

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| employee_no | text | UNIQUE | |
| name / phone / email | text | phone UNIQUE | 手机号即移动端登录名 |
| password_hash | text | | argon2id；外判工可改 OTP 登录 |
| dept_id | uuid | FK，IDX(dept_id) | **唯一部门**（P-01） |
| position | text | | `FIN_ORDER`（财务开单）/`FIN_ACCOUNT`（会计开票）/`OPS_*` 等，A-11 |
| level | text | IDX(dept_id, level) | `MEMBER` / `DEPT_HEAD` / `ADMIN` |
| **operator_id** | **uuid** | **FK operator，部分唯一索引** | **B-01：登录账号 ↔ 機手档案的唯一绑定。`CREATE UNIQUE INDEX uq_app_user_operator ON app_user(operator_id) WHERE operator_id IS NOT NULL`** |
| is_external | bool | | 外判機手/工人（A-01） |
| status | text | | `ACTIVE`/`DISABLED`/`LOCKED` |
| last_login_at | timestamptz | | |

> **B-01 绑定规则（三条硬约束）**
> 1. 移动端业务接口在 `ScopeContext` 构建阶段检查：`scope=SELF_OPERATOR` 且 `operator_id IS NULL` → 立即 `403 SEC_NO_OPERATOR_BINDING`，**不允许降级为 DEPT**（fail-closed）。
> 2. `operator.status='DISABLED'` 变更时，同事务把其 `app_user.status` 置 `DISABLED`（M-17 联动），反之不自动启用。
> 3. 手机号换人不复用同一 `app_user`：解绑 `operator_id`（写审计）后新建账号，历史 `submitted_by` 保留原 `app_user_id` 与 `operator_id` 快照。

> `level=DEPT_HEAD` 是 C4 的判定依据：审批任务只解析到该部门 `DEPT_HEAD`，`MEMBER` 不可自审（需求 4.2 说明）。

**`role` / `role_permission` / `user_role`**

| 表 | 关键字段 | 说明 |
|---|---|---|
| `role` | id, code, name, dept_code(null=通用), is_system | 预置 8 部门 × 3 层级 + 移动端轻角色 |
| `role_permission` | role_id FK, perm_code text, scope text, field_policy jsonb, UNIQUE(role_id, perm_code) | `perm_code` 形如 `order:read`；`scope` ∈ `SELF_OPERATOR/SELF_CREATED/DEPT/DEPT_DOWNSTREAM/DEPT_CUSTOMER/ALL`（v1.3 拆分，见 5.1）；`field_policy` 例 `{"customer.agreement_price":"hide","order.cost":"mask"}` |
| `user_role` | user_id, role_id, UNIQUE(user_id, role_id) | 一人可多角色（如 Operation 负责人兼任急单审批） |

**`approval_delegate` 审批代理**：id, principal_id FK app_user, delegate_id FK app_user, start_at, end_at, reason, created_by。用于 F-1501「含代理人与兜底人」。

### 3.3 主数据（10 张）

**`customer` 客户**（对应 7.1）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| customer_no | text | UNIQUE | `CUS-000123` |
| name | text | IDX `gin_trgm_ops`（模糊查重 F-102） | 对账抬头 |
| name_en | text | | |
| sap_code | text | IDX，UNIQUE where not null | 老客户必填（A-14） |
| contact_person / phone | text | phone IDX | 主联系人 |
| billing_address | text | | 发票地址 |
| payment_term_days | int | default 30 | A-10 |
| currency | text | default `HKD` | |
| credit_status | text | | `NORMAL`/`OVER_LIMIT`/`FROZEN`，下单时提示 |
| status | text | IDX | `ACTIVE`/`INACTIVE` |
| dept_id / created_by | uuid | | 数据隔离 |
| deleted_at | timestamptz | | 合并后软删（F-105） |

**`customer_contact`**：id, customer_id FK, name, role_type(`BOSS`/`PURCHASER`/`SUPERVISOR`), phone, is_default, remark。IDX(customer_id)。

**`customer_price_agreement` 客户协议价**（F-1104）：id, customer_id FK, item_type(`PUMP_HOUR`/`OVERTIME`/`MATERIAL`/`TOWING`/`HOSE`/`NIGHT`), pump_model_id FK null, material_id FK null, unit_price numeric(14,2), currency, effective_from, effective_to, UNIQUE(customer_id, item_type, pump_model_id, material_id, effective_from)。报价时命中则套用，未命中或偏差 > 阈值 → `price_deviation_flag=true`。

**`site` 地盤**（对应 7.x / F-801/F-802）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| site_no / name | text | name IDX | |
| customer_id | uuid | FK，IDX | 归属客户 |
| address | text | | |
| geo_lat / geo_lng | numeric(9,6) | | 距离评分 S-02 |
| supervisor_name / supervisor_phone | text | | 默认管工（订单可覆盖） |
| access_from / access_to | time | | 进场时间窗 |
| requires_inspection | bool | | 是否要求驗機（V-06） |
| specified_pump_model_id | uuid | FK pump_model | 指定型号（V-03） |
| max_footprint_l / max_footprint_w | numeric(6,2) | | 可容纳占地（V-04） |
| max_chassis_height | numeric(6,2) | | 底盘高度上限（V-05） |
| default_hose_workers | int | default 0 | 默认駁喉人数 |
| zone | text | | 区域，用于调车建议 |
| deleted_at | timestamptz | | |

**`site_operator_blacklist`**（H-02 / F-702 / F-803）：id, site_id FK, operator_id FK, reason, added_by, added_at, released_at, release_approved_by, UNIQUE(site_id, operator_id) WHERE released_at IS NULL。预留 `resource_type`（`OPERATOR`/`PUMP`/`VENDOR`）以支持 A-08 的扩展。

**`pump_model` 泵車型号**（F-1801 / A-07）：id, code, name, size_class(`BIG`/`SMALL`), boom_length, footprint_l/w/h, chassis_height, tare_weight, is_active, remark。`size_class` 直接决定 H-01 校验。

**`material` 材料与单价**（F-1802）：id, code, name, unit, default_price, effective_from, effective_to, is_active。

**`dict_item` 字典**（F-1804）：type(`CANCEL_REASON`/`REJECT_REASON`/`LICENSE_TYPE`/`PAY_METHOD`/`SOURCE`), code, label_zh_hant, sort, is_active, UNIQUE(type, code)。

**`pricing_rule` 计价规则**（F-1803 / A-04，**DC-02 已确认默认值**）：id, code, **standard_hours numeric(4,1) default 8**, **overtime_multiplier numeric(4,2) default 1.5（单档，不分段）**, **min_charge_hours numeric(4,1) default 8（最低 1 台班）**, night_surcharge_pct default 0, holiday_surcharge_pct default 0, towing_fee default 800（测试基线）, hose_fee_per_person, effective_from, effective_to。**同一时刻仅一条生效**，用 `EXCLUDE USING gist (tstzrange(effective_from, effective_to) WITH &&) WHERE (code='DEFAULT')` 保证。
> **M-12：本表只增不改**。规则调整＝插入新行并自动封口上一行；应用账号无 `UPDATE/DELETE` 权限；因此报价行可以安全地引用 `price_rule_snapshot_id` 作为"当时生效的规则版本"。
>
> **NB-06 修正（权限与触发器不再互斥）**：v1.2 的"收回 UPDATE 权限 + invoker 触发器封口"在 PG 下互斥——触发器以调用者权限执行，必然 `42501 insufficient_privilege`，且真出现重叠时报 `23P01` 会误导为"规则冲突"。v1.3 改为：
> 1. **写入唯一入口是存储过程** `CALL sp_pricing_rule_add(code, ...)`（`SECURITY DEFINER`，owner 为受控角色 `evr_rule_owner`，函数体首行 `SET search_path = pg_catalog, public`）；应用账号对该表**只有 `SELECT`**，连 `INSERT` 都不直接授予。封口与插入在同一过程内完成。
> 2. 兜底触发器 `trg_pricing_rule_close_prev` 同样声明 `SECURITY DEFINER`，且**封口条件必须带 `code = NEW.code`**（v1.2 只处理 `code='DEFAULT'`，会让 `NIGHT`/`HOLIDAY` 规则永远不被封口 → 重叠 → `23P01`）。
> 3. 排他约束改为按 code 分片：`EXCLUDE USING gist (code WITH =, tstzrange(effective_from, effective_to) WITH &&)`，不再只对 `DEFAULT` 生效。
> 4. 迁移自检补一条：**以应用账号**调用 `sp_pricing_rule_add` 插入第二条规则必须成功，且旧行 `effective_to` 已被封口（3.14 第 2 条）。
>
> ```sql
> CREATE OR REPLACE FUNCTION trg_pricing_rule_close_prev() RETURNS trigger
>   LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, public AS $$
> BEGIN
>   UPDATE public.pricing_rule SET effective_to = NEW.effective_from
>    WHERE code = NEW.code                      -- NB-06 第 2 点：按 code 封口
>      AND effective_to IS NULL
>      AND id <> NEW.id;
>   RETURN NEW;
> END $$;
> REVOKE ALL ON FUNCTION trg_pricing_rule_close_prev() FROM PUBLIC;
> ```

**`site_transfer_matrix` 转场矩阵**（M-04 新增）：id, from_site_id FK, to_site_id FK, travel_minutes int NOT NULL, source(`MANUAL`/`OSRM`), updated_at, UNIQUE(from_site_id, to_site_id)。派工缓冲优先取此矩阵，未命中才用全局默认（`dict_item(type='DEFAULT_BUFFER')`，默认 30 分钟）。

### 3.4 资源（8 张）

**`pump` 泵車**（对应 7.5 / F-601）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| pump_no | text | UNIQUE | 车号，扫码定位（F-1406） |
| model_id | uuid | FK pump_model，IDX | |
| plate_no | text | | 车牌 |
| owner_type | text | | `SELF`/`RENTED`（F-506） |
| supplier_name / rent_cost | text/numeric | | 外租信息，仅财务可见（4.5） |
| **admin_status** | **text** | **NOT NULL，IDX** | **NI-07：唯一可写的人工状态位 `ACTIVE`/`DISABLED`/`MAINTENANCE_LOCK`；`ACTIVE` 不含"空闲/作业"语义** |
| ~~status~~ | — | **v1.3 已删除** | **NI-07：删除可写的展示状态列，运营态改由视图 `v_pump_live_status.live_status` 派生，彻底消除双真源** |
| current_site_id | uuid | FK site | 当前位置，用于调车 |
| odometer | numeric(10,1) | | |
| inspection_expiry | date | IDX | 驗機有效期（V-06/F-604） |
| insurance_expiry | date | | |
| dept_id | uuid | | |
| version | int | | |

> **B-12 / NI-07 单一真源修正（v1.3 定稿：三概念分离，各自唯一来源）**
>
> | 概念 | 唯一来源 | 可写性 | 用途 |
> |---|---|---|---|
> | 人工停用 / 锁定 | `pump.admin_status` | 可写（停用接口、维修工单） | 派工硬约束 `ok_v01` **只判 `<>'DISABLED'`** |
> | 时段占用 | `resource_booking` | 只经 `BookingService` 写 | 冲突与可用性判定的**唯一依据** |
> | 运营展示态 | `v_pump_live_status.live_status` | **派生，不可写** | 看板/列表展示，**任何校验不得读取** |
>
> - v1.2 既保留可写 `pump.status` 又称其为派生值，导致"维修流程写它、投影任务又覆盖它"的双写（NI-07）。v1.3 **物理删除该列**：维修建立 → `admin_status='MAINTENANCE_LOCK'` + `MAINTENANCE` booking；完工 → 释放 booking + 回 `ACTIVE`。
> - **一致性守卫（NI-08 修正）**：不再要求"`DISABLED` ⟺ 无任何未释放 booking"——停用后仍挂未来派工是**业务预期的中间态**（先停用、再逐个改派），旧规则必然误报。改为三档：
>   - `DISABLED` 且存在**当日或更早**的未释放 booking → `HIGH` 告警（真实冲突）；
>   - `DISABLED` 且仅有**未来**未释放 booking → 生成"待改派清单"（`WARN`），不告警；
>   - `MAINTENANCE_LOCK` 但无未释放 `MAINTENANCE` booking → `MEDIUM` 告警（锁了没排修）。
> - `pump_status_log` 增加 `event_type`：`ADMIN`（人工位变更，记 `changed_by`）/ `DERIVED`（派生态跃迁，投影任务写，`changed_by` 为空）/ `GUARD`（守卫发现的不一致），三类事件不再混同。

**`pump_status_log`**：id, pump_id FK, from_status, to_status, reason, ref_type(`MAINTENANCE`/`ASSIGNMENT`/`MANUAL`), ref_id, changed_by, changed_at。IDX(pump_id, changed_at desc)。状态变更必须写此表（F-602「状态变更留痕」）。

**`pump_document`**：id, pump_id FK, doc_type(`INSPECTION`/`INSURANCE`/`REG`), doc_no, valid_from, valid_to, file_id FK attachment, verified_by, verified_at。IDX(pump_id, doc_type, valid_to)。

**`maintenance_order` 维修工单**（F-603 / X-08）：id, mo_no, pump_id FK, type(`REPAIR`/`MAINTENANCE`), fault_desc, planned_start, planned_end, actual_start, actual_end, status(`OPEN`/`IN_PROGRESS`/`DONE`/`CANCELLED`), vendor, cost, created_by。
> **NS-16 修正**：`planned_start/planned_end` 无值就建不出 `MAINTENANCE` booking → B-12 的"维修期不可派"漏判。v1.4 强制：`CHECK (status <> 'OPEN' OR (planned_start IS NOT NULL AND planned_end IS NOT NULL))`，且 `planned_end > planned_start`；接口在建单时即校验，不允许"先建单后补时间"。
> 建立工单 → 同一事务写 `pump.admin_status='MAINTENANCE_LOCK'` + 写 `resource_booking`（区间 `planned_start~planned_end`，`source_type='MAINTENANCE'`）+ `pump_status_log(event_type='ADMIN')`；完工 → 释放 booking + `admin_status` 回 `ACTIVE`。**不再写任何展示态列**（NI-07）。

**`operator` 機手**（对应 7.6 / F-701）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| operator_no / name | text | operator_no UNIQUE, name IDX | |
| level | text | IDX | `BIG`（大機手）/`SMALL`（小機手）— H-01 |
| phone | text | | |
| id_card_no_enc | bytea | | 加密列（4.5 敏感字段） |
| home_address | text | | |
| home_geo_lat / lng | numeric(9,6) | | S-02 距离 |
| employment | text | | `SELF`/`OUTSOURCE`（S-05） |
| vendor_name | text | | |
| status | text | IDX | `AVAILABLE`/`LEAVE`/`DISABLED` — H-05 |
| dept_id | uuid | | 归属 Operation（A-01） |

**`operator_license`**：id, operator_id FK, license_type FK dict, license_no, valid_from, valid_to, file_id, verified。IDX(operator_id, valid_to)。H-03 校验用「存在全部要求的证件类型且 `valid_to >= work_date`」。

**`operator_skill`**：id, operator_id FK, pump_model_id FK, job_count int, score numeric(3,2), UNIQUE(operator_id, pump_model_id)。S-01 熟练度的数据来源。

**`operator_absence`**：id, operator_id FK, start_date, end_date, type(`LEAVE`/`SICK`), reason。写入时同步创建 `resource_booking`（`OPERATOR`，`ABSENCE`），使 H-05 与 H-04 共用同一套冲突检测。

### 3.5 订单与派工（6 张）

**`rental_order` 订单**（对应 7.2，聚合根）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| order_no | text | UNIQUE | `SO-20261230-001`（A-17） |
| customer_id | uuid | FK，IDX | |
| site_id | uuid | FK，IDX | |
| supervisor_name / supervisor_phone | text | | 管工（文档必填） |
| source | text | | `WHATSAPP`/`PHONE`/`REFERRAL`/`INTERNAL`（F-206） |
| status | text | IDX(status, created_at desc)、IDX(owner_dept_id, status) | 18 状态见 5.1 |
| is_urgent | bool | IDX where true | 急单（F-208） |
| remark | text | | |
| raw_message | text | | 群消息原文（F-201/F-207） |
| cancel_reason / cancel_by / cancelled_at | text/text/timestamptz | | 条件必填（T07/T19） |
| hold_prev_status | text | | 挂起前状态（T37 恢复用） |
| reroute_count | int | default 0 | 回退次数，≥3 标红升级（5.5） |
| dept_id | uuid | IDX | 创建部门（数据隔离） |
| owner_dept_id | uuid | IDX，**可空** | **NB-01 重定义**：语义收敛为「**当前待办部门**」（单值可表达）；四部门会签期间置 **NULL**（表示"责任分散在 `department_task` 多值上"），会签结束由状态机写回下一责任部门。`DEPT_DOWNSTREAM` 不再读此列 |
| version | int | | 乐观锁 |

**`order_requirement` 需求行**（7.3 / F-204）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| order_id | uuid | FK ON DELETE RESTRICT，IDX | |
| line_no | int | UNIQUE(order_id, line_no) | |
| work_date | date | IDX(work_date, pump_model_id) | 缺口/可用池聚合键；**必须等于 `window_start_at` 的香港日期**（CHECK，B-07） |
| time_from / time_to | time | CHECK 非空 | 预计时段，**语义＝`work_date` 当日的香港本地时间**；`time_to <= time_from` 表示跨零点到次日（B-07） |
| window_start_at / window_end_at | timestamptz | NOT NULL，IDX | **权威时段**，由 `toOccupiedRange()` 唯一出口从 `work_date + time_from/time_to` 计算，禁止各处自行拼接（B-07） |
| pump_model_id | uuid | FK | |
| size_class | text | | 由型号带出（冗余，供 H-01 快速判断） |
| pump_qty | int | CHECK > 0 | 需求台数 |
| hose_worker_qty | int | CHECK >= 0 | 駁喉工數量（可为 0） |
| need_inspection | bool | | 由地盤带出（F-205） |
| status | text | IDX | `PENDING`/`ASSIGNED`/`DONE`/`CANCELLED` |
| remark | text | | |

> **M-04 默认时段修正**：v1.0 的「未填时段默认 08:00–18:00」在叠加缓冲后使单车日容量退化为 1 单。v1.1 改为：
> ① `time_from/time_to` **必填**，前端默认值优先取地盤 `access_from/access_to`，无地盤配置时才取系统默认 `08:00–18:00`（默认值写入 `dict_item(type='DEFAULT_WINDOW')`，不再硬编码）；
> ② 缓冲**单向取大**（见 3.10），默认 30 分钟（可配），并按「地盤对」维护转场矩阵 `site_transfer_matrix(from_site, to_site, minutes)`，命中则用矩阵值；
> ③ 冲突分两级（**v1.5 定稿口径，与实现一致**）：**实重叠 = 硬阻断**（`BIZ_409_SLOT_CONFLICT`，不可覆盖、无放行通道）；**缓冲间距不足 = 默认 409**（`field=buffer`），仅 Operation 负责人填写非空原因后方可放行，并留痕 `override_flags` 含 `WARN_SLOT_TIGHT` 且 `override_reason` 落库。

**`order_state_transition` 状态迁移流水**（append-only）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| order_id | uuid | FK，IDX(order_id, created_at) | |
| from_status / to_status | text | | |
| action_code | text | | 对应 T01–T40 |
| actor_id / actor_dept | uuid | | |
| reason | text | | 驳回/取消/代审时必填 |
| payload | jsonb | | 差异快照（改期前后日期等） |
| request_id | text | | 关联审计日志 |

**`assignment` 派工（一台泵車 + 一名機手）**（7.4）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| order_id | uuid | FK，IDX | |
| requirement_id | uuid | FK，IDX | |
| operator_id | uuid | FK，IDX(operator_id, work_date) | |
| pump_id | uuid | FK，IDX(pump_id, work_date) | |
| **pump_booking_id** | **uuid** | **FK resource_booking，UNIQUE，可空** | **M-07：时段唯一真源指向；`DRAFT` 允许为空（试排不占车），见下方 CHECK** |
| **operator_booking_id** | **uuid** | **FK resource_booking，UNIQUE，可空** | **M-07：同上，機手占用区间** |
| buffer_before_min / buffer_after_min | int | NOT NULL，冗余快照 | **NI-09：落派工时的缓冲快照，供 `v_assignment` 出参与"为何判冲突"解释；非真源（真源仍是 booking.occupied）** |
| work_date | date | IDX；CHECK 触发器 | 冗余值。**NI-03 修正**：校验基准改为 `window_start_at`（不含缓冲）的香港日期，并**直接与 `order_requirement.work_date` 比对**（不再二次换算）；v1.2 用 `occupied` 下界会把 00:10 开工 + 60 分钟缓冲的夜班单判成"前一日"而误拒 |
| status | text | IDX(status) | `DRAFT`/`PENDING_REVIEW`/`APPROVED`/`DISPATCHED`/`DEPT_CONFIRMED`/`ACTIVE`/`DONE`/`RELEASED`/`CANCELLED` |
| override_flags | jsonb | | 被绕过的硬约束，如 `["H-02"]` |
| override_reason | text | 条件必填 | 绕过即必填，且写审计（AC-05） |
| assigned_by | uuid | | |
| version | int | | |
| **seq_no** | **int** | **NOT NULL，UNIQUE(requirement_id, pump_id, seq_no)**（**无 DEFAULT**） | **NI-13 + NS-12：显式表达"第几段"。接力＝`seq_no=2`；重复录入撞唯一键 → 落地 X-09。`seq_no` 由 `DispatchService` 在事务内取 `max(seq_no)+1` 生成，**客户端不得传该字段**（v1.3 的 `DEFAULT 1` 会让前端不传时接力段直接撞唯一键）** |
| is_relay | bool | DEFAULT false | 仅供 UI 提示"接力段"，与 `seq_no>1` 需一致（CHECK） |
| | | ~~UNIQUE(requirement_id, pump_id)~~ **已删除** | **DC-07 修正**：原唯一键会误拦"同车两段接力"（A 機手 08:00–20:00、B 機手 20:00–次日 08:00）。v1.3 由 `seq_no` 表达段次、由 `resource_booking` 排他约束保证时段不重叠，两者合起来同时满足 X-09 与 X-09 例外 |

> **NB-03 修正：booking 列"可空 + 状态 CHECK"（v1.2 的 `NOT NULL` 与"DRAFT 不落 booking"自相矛盾）**
>
> ```sql
> ALTER TABLE assignment
>   ADD CONSTRAINT ck_assignment_booking_required
>   CHECK (status = 'DRAFT'
>          OR (pump_booking_id IS NOT NULL AND operator_booking_id IS NOT NULL));
> ```
>
> - `status='DRAFT'`：两列可为空 —— 草稿是"试排"，**不写 booking、不占车**，因此可以被任意多人同时试排同一车（避免 v1.0 的"草稿互相锁死"）。
> - `status` 一旦进入 `PENDING_REVIEW` 及之后：两列必须非空，由上述 CHECK + `trg_assignment_booking_guard` 双重保证。
> - **草稿生命周期**：`DRAFT` 超过 `dict_item(DRAFT_TTL_HOURS)`（默认 24 小时）未提交 → 每日任务给 `assigned_by` 推提醒；超过 72 小时 → 自动置 `CANCELLED`（写 `cancel_reason='DRAFT_EXPIRED'`），避免草稿永久占着"订单-需求行-車"的语义位。
> - **迁移一致性**：`NOT NULL` 必须在数据回填（历史 DRAFT 行）之后才能加，因此 v1.3 的迁移顺序是"加列可空 → 回填 → 加 CHECK"，不再出现 §3.15 与 DDL 互相矛盾的情况。

> **M-07 单一真源修正（v1.1 关键变更，v1.3 保留）**
> - `assignment` **不再保存** `work_start_at / work_end_at`（v1.0 的双写来源）；`buffer_before_min / buffer_after_min` **保留为"派工时点快照"**（NS-11：它不是真源，只用于 `v_assignment` 出参与"为何判冲突"的解释，规则若调整不回改历史行）。时段一律从 `resource_booking.occupied` 读取；对外查询统一走视图 `v_assignment`（`JOIN pump_booking` 暴露 `work_start_at/work_end_at/occupied`）。**NI-09：`v_assignment` 必须补回 `buffer_before_min/buffer_after_min`（取 `assignment` 快照列）与 `pump_admin_status` 等展示字段，字段清单只增不减**，前端类型、PDF 模板、移动端均按此清单对齐（3.15 #6 已登记）。
> - 触发器兜底（`trg_assignment_booking_guard`，BEFORE INSERT/UPDATE）：校验两条 booking 均 `status<>'RELEASED'`、`resource_type` 正确、`source_id = assignment.id`、`occupied` 非空；不满足即 `RAISE EXCEPTION`。这样"改时段漏更 booking"在数据库层不可能发生。
> - `DRAFT` 状态仍不落 booking（试排），但**不落 booking 的 assignment 不允许离开 DRAFT**；该约束由 `ck_assignment_booking_required`（CHECK）与 `trg_assignment_booking_guard`（触发器）共同保证，**不再依赖 `NOT NULL` 列**（NB-03）。
> - **D-01 依赖**：`decisions.md` DC-07 已确认「1 派工 = 1 泵車 + 1 機手」且轮班用「同车不同时段多条派工」表达，因此本表**不设**"同一订单同一车只能一条"的唯一键，避免误拦接力；若将来改为"一车双机手同时段"，按 3.5 注新增 `assignment_member`，本表其余结构不变。

**`assignment_hose_worker`**：id, assignment_id FK, worker_operator_id FK, work_hours numeric(6,2), confirmed_by, confirmed_at, UNIQUE(assignment_id, worker_operator_id)。散喉部按人数派工（F-905 / E-7）。

**`department_task` 部门任务**（F-901~F-905）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| order_id | uuid | FK，IDX | |
| assignment_id | uuid | FK null | 部分任务挂到具体派工 |
| dept_code | text | IDX(dept_code, status) | `TOW`/`BLD`/`HOSE`/`WH` |
| task_type | text | | `TOWING`/`PIPE_INSTALL`/`PIPE_REMOVE`/`HOSE`/`WAREHOUSE_PREP` |
| status | text | | `PENDING`/`CONFIRMED`/`REJECTED`/`CANCELLED`/**`VOIDED`**（v1.1：会签驳回后已确认记录作废用，见 6.2/M-09） |
| planned_at | timestamptz | | 拖车时间等 |
| payload | jsonb | | 拖车：车头/司机/到场时间；大楼：泵管数量/人员；散喉：实派人数 |
| approval_task_id | uuid | FK approval_task | 与审批任务一一对应 |
| confirmed_by / confirmed_at | uuid/timestamptz | | |
| reject_reason | text | | 驳回必填（T17） |
| **dept_id** | **uuid** | **FK department，NOT NULL，IDX** | **B-02：任务创建部门** |
| **owner_dept_id** | **uuid** | **FK department，NOT NULL，IDX** | **B-02：执行部门（＝`dept_code` 对应部门），数据范围过滤用** |
| | | **唯一索引只此一份**：`uq_dept_task_natural (order_id, dept_code, task_type, COALESCE(assignment_id, 哨兵))`，**全量、无 status 过滤**（定义见 6.2） | 防重复生成 + 允许 `VOIDED` 行复活（NB-04）。**NC-06：v1.3 在此处还写过一个带 `WHERE status NOT IN (...)` 的部分索引，与 6.2 的全量索引互相矛盾（Flyway 会建两个）——v1.4 删除本行的部分索引，只保留 6.2 一份**；**NC-07：`assignment_id` 可空，PG 中 NULL 互不相等 → 订单级任务（拖车/仓库准备）可重复生成，故用 `COALESCE` 哨兵** |

### 3.6 施工單（3 张）

**`worksheet` 施工單**（对应 7.7 / F-1001~F-1005）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| sheet_no | text | UNIQUE | `WS-YYYYMMDD-###` |
| order_id | uuid | FK，IDX | |
| assignment_id | uuid | FK，IDX | 一单一机 |
| pump_model_actual | text | | 现场实际泵機型號（必填） |
| check_in_at / check_out_at | timestamptz | | 进场/完工 |
| work_hours | numeric(6,2) | CHECK >= 0 | 系统算，可人工改 |
| overtime_hours | numeric(6,2) | CHECK >= 0 | 同上 |
| is_adjusted | bool | | 人工修正过（AC-12 留痕） |
| adjust_reason | text | 条件必填 | |
| source | text | | `MOBILE`/`PAPER`（E-10 补录） |
| review_status | text | IDX(review_status, submitted_at) | `DRAFT`/`PENDING`/`APPROVED`/`REJECTED` |
| review_by / review_at / reject_reason | | | |
| submitted_by / submitted_at | uuid/timestamptz | | AC-20「1 分钟内可见」 |
| **dept_id / owner_dept_id** | **uuid** | **FK，NOT NULL，IDX(owner_dept_id, review_status)** | **B-02：创建部门 / 当前责任部门（待审时＝OPS）** |
| **client_request_id** | **uuid** | **UNIQUE** | 离线重传幂等键（7.3） |
| version | int | | 已审后仅管理者可重开（5.5 通用约束） |

**`worksheet_material`**：id, worksheet_id FK, material_id FK, qty numeric(10,2), unit, unit_price_snapshot numeric(14,2), amount numeric(14,2), IDX(worksheet_id)。

**`worksheet_copy` 三联单**（A-02 的可配置落地）：id, worksheet_id FK, copy_color(`WHITE`/`BLUE`/`YELLOW`), file_id FK attachment, handed_to, handed_at, UNIQUE(worksheet_id, copy_color)。「1 张 3 联 vs 2 张单据」的争议通过 `dict_item(type='WORKSHEET_FORM')` 开关控制是否允许第二张单据类型，数据模型不锁死。

### 3.7 计费（10 张）

**`quotation` 销售报价单**（F-1101/F-1102）：id, quote_no UNIQUE, order_id FK, sap_quote_no text（A-14 仅记录单号）, **sap_quote_amount numeric(14,2) null、sap_amount_diff numeric(14,2) generated**（D-04：与系统 total 的差异，非 0 需销售部负责人审批留痕）, currency, subtotal, discount_amount, total, status(`DRAFT`/`PENDING`/`APPROVED`/`REJECTED`/`VOID`), prepared_by, approved_by, approved_at, **price_rule_snapshot_id uuid**（指向 `pricing_rule.id` 的冻结版本）, **dept_id / owner_dept_id**（B-02，NOT NULL）, version。IDX(order_id), IDX(owner_dept_id, status)。

**`quotation_line`**：id, quotation_id FK, line_no, item_type(`PUMP_HOUR`/`OVERTIME`/`MATERIAL`/`TOWING`/`HOSE`/`NIGHT_SURCHARGE`/`OTHER`), description, qty, unit, **unit_price_snapshot numeric(14,2)**（M-12：不再用可变的 `unit_price`）, **rule_snapshot jsonb NOT NULL**（行级冻结：`{standard_hours, overtime_multiplier, min_charge_hours, night_pct, holiday_pct, agreement_id}`）, **discount_amount numeric(14,2) default 0**, amount, source_type(`WORKSHEET`/`MATERIAL`/`MANUAL`), source_id uuid, price_deviation_flag bool。IDX(quotation_id)。

**`finance_sales_order` 销售订单**（F-1103）：id, so_no UNIQUE, order_id FK, quotation_id FK, currency, subtotal, **discount_amount numeric(14,2) default 0**（M-12：折扣跨层传递，不得在销售订单层丢失）, total, status(`DRAFT`/`PENDING`/`APPROVED`/`REJECTED`/`VOID`), prepared_by, approved_by, approved_at, **price_rule_snapshot_id uuid**, **dept_id / owner_dept_id**（B-02，NOT NULL）, version。IDX(owner_dept_id, status)。

**`finance_sales_order_line`**：结构同 `quotation_line`（含 `unit_price_snapshot`、`rule_snapshot`、`discount_amount`）+ `quotation_line_id` 回溯。

> **B-08 / M-12 金额一致性修正（v1.1 关键变更）**
> - 三层（报价 → 销售订单 → Invoice）**行级快照必须齐全且不可变**：`unit_price_snapshot + rule_snapshot(jsonb) + qty + discount_amount + amount`。`rule_snapshot` 在生成报价行时一次性冻结，后续任何规则调整都不影响历史行。
> - **Invoice 行 = 销售订单行深拷贝**，`unit_price` 与 `amount` 原样复制，**不按当前规则重算**（详见 7.5）。
> - `reconcile()` 只做**结构性校验**：① 行项目集合一致（`source_so_line_id` 全覆盖、无遗漏/重复）；② 逐行 `qty × unit_price_snapshot − discount_amount = amount`（自洽）；③ 合计 `Σ amount + tax − 单头折扣 = total`；④ 单头折扣 = 行折扣之和。**不再比较"按当前规则重算的结果"**。
> - 「按当前规则重算」仅用于开票前**预览提示**（`GET /invoices/preview`，返回 `price_deviation_flag` 与建议差异金额），**永不阻断开票**。
> - **NI-04 修正（覆盖全部施工單）**：开票守卫从"存在一张已审施工單"改为**"该订单下所有非取消派工都存在 `review_status='APPROVED'` 的施工單"**，缺单时返回缺单清单（`orderNo + assignmentSeq + 機手`）而非笼统 412；同时 `assertStructure` 增加一条：**销售订单行的 `source_id` 必须覆盖全部已审施工單**，否则视为"有工时未进入报价"直接拒绝（AC-13 的"全部工时计入"）。
> - `pricing_rule` 改为**只增不改**：变更即插入新版本（`effective_from` 起、旧行 `effective_to` 自动封口，由触发器 `trg_pricing_rule_close_prev` 在插入时封口），并收回应用账号的 `UPDATE` 权限。
> - AC-14 的验收措辞需产品经理同步修订为「与**已审销售订单**一致（差异为 0）」，本条已列入 §13 待确认。

**`invoice`**（对应 7.8 / F-1201/F-1202）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| invoice_no | text | **UNIQUE（全表，不排除 VOID）** | 连续不跳号，审核通过时才取号（T31）。**NS-14：v1.3 用部分索引 `status<>'VOID'` 会让作废号被复用，与"不重复"口径不符；v1.4 改全表唯一，作废单保留原号（`status='VOID'` 仅改状态）** |
| invoice_seq | int | UNIQUE(invoice_seq) | 序号，用于连续性校验 |
| finance_so_id | uuid | FK，IDX | |
| order_id | uuid | FK，IDX | 冗余，便于订单 360 |
| customer_id | uuid | FK，IDX(customer_id, due_date) | 账龄查询主索引 |
| billing_name / billing_address | text | | 抬头快照（客户改名不影响历史） |
| currency | text | | |
| subtotal / tax_amount / total | numeric(14,2) | **CHECK (total > 0)** | **NC-12 / DC-06：不支持 0 元 Invoice（未出车不开票；已出车由 `TOWING` 附加费行保证 > 0）。v1.3 写 `>= 0` 与 DC-06 矛盾，且 A-15 仍留"支持 0 元"表述** |
| due_date | date | IDX | 账期推算（A-10） |
| status | text | IDX(status, due_date) | `DRAFT`/`PENDING_SIGN`/`PENDING_REVIEW`/`ISSUED`/`SENT`/`PARTIAL_PAID`/`PAID`/`VOID` |
| **allocated_amount** | **numeric(14,2)** | **NOT NULL DEFAULT 0，CHECK `allocated_amount BETWEEN 0 AND total`** | **B-09：已核销汇总列，核销时行锁累加，由 CHECK 兜底防超额** |
| **credited_amount** | **numeric(14,2)** | **NOT NULL DEFAULT 0，CHECK `credited_amount BETWEEN 0 AND total`** | 已开贷项通知单汇总（净额＝`total − credited_amount`） |
| — | — | **表级 CHECK `allocated_amount + credited_amount <= total`** | **NI-05：两条独立列 CHECK 只能各自有界，`100+100` 仍可让净额为负；加表级不变式才算"最后一道防线"** |
| issued_at / sent_at / sent_channel / sent_to | | | 发送留痕（F-1204） |
| **dept_id / owner_dept_id** | **uuid** | **FK，NOT NULL，IDX(owner_dept_id, status)** | **B-02：创建部门（FIN）/ 当前责任部门（会计待审＝FIN）** |
| version | int | | |

**`invoice_line`**：id, invoice_id FK, line_no, item_type, description, qty, unit, **unit_price_snapshot numeric(14,2) NOT NULL**（从销售订单行原样拷贝，B-08）, **rule_snapshot jsonb NOT NULL**（拷贝）, **discount_amount numeric(14,2) default 0**, amount, **source_so_line_id uuid NOT NULL**（回溯，UNIQUE(invoice_id, source_so_line_id) 保证不重复/不遗漏）。IDX(invoice_id)。
**`invoice_signature`**：id, invoice_id FK, invoice_version int, signer_id, file_id, sign_hash text（文件 SHA-256，绑定版本，AC-15 校验用）, signed_at, UNIQUE(invoice_id, invoice_version)。**审核前置校验：存在 `invoice_version = 当前 version` 的签名记录**。
**`credit_note`**（F-1205）：id, cn_no UNIQUE, invoice_id FK, **amount numeric(14,2) CHECK (amount > 0)**, reason, status(`DRAFT`/`APPROVED`/`VOID`), approved_by, approved_at。
> **NS-13**：v1.3 的 `amount` 无独立上限，只靠 `invoice` 的合并 CHECK 兜底（净额可能被单张 CN 打穿）。v1.4 加 `CHECK (amount > 0)` + 应用层断言 `amount <= invoice.total - allocated_amount - credited_amount`（同事务 `FOR UPDATE` 锁发票行，与核销同一加锁顺序）。

**`payment`**（7.9 / F-1301）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id / payment_no | uuid / text | PK / UNIQUE | |
| customer_id | uuid | FK，IDX | |
| amount / currency | numeric(14,2) / text | CHECK (amount > 0) | |
| **allocated_amount** | **numeric(14,2)** | **NOT NULL DEFAULT 0，CHECK `allocated_amount BETWEEN 0 AND amount`** | **B-09：本笔收款已核销额，核销时同事务锁行累加** |
| method / reference / received_at | | | |
| status | text | IDX | `REGISTERED`/`ALLOCATED`/`REVERSED` |
| **source** | **text** | | **`QB`/`LOCAL`/`BANK_CSV`**（D-05：QB 为收款权威，本地登记须标 `LOCAL`） |
| **external_id** | **text** | **UNIQUE (source, external_id) WHERE external_id IS NOT NULL** | QB `Payment.Id`，拉取去重 |
| qb_sync_status / qb_id | text | | `PENDING`/`SYNCED`/`FAILED`/`SKIPPED` |
| idempotency_key | text | UNIQUE | 见 8.3（B-10：改为不可变业务号） |
| dept_id / owner_dept_id | uuid | FK，NOT NULL | B-02 |

**`payment_allocation`**：id, payment_id FK, invoice_id FK, amount, **dept_id**（B-02）, allocated_by, allocated_at, reversed_at, UNIQUE(payment_id, invoice_id)。**禁止物理删除**；冲销用 `reversed_at` + 同事务回落两张单的汇总列。

> **B-09 核销并发正确性（实现约束，详见 6.3）**
> 1. 核销事务固定顺序：`SELECT ... FROM payment WHERE id=$1 FOR UPDATE` → `SELECT ... FROM invoice WHERE id=$2 FOR UPDATE`（**按 id 升序加锁**，避免死锁）→ 校验 `payment.amount − allocated_amount ≥ $amt` 与 `invoice.total − allocated_amount − credited_amount ≥ $amt` → 插入 allocation → 两条 `UPDATE ... SET allocated_amount = allocated_amount + $amt` → 按累计值刷新 `invoice.status`。
> 2. 汇总列是**唯一可信余额来源**，账龄与对账一律读汇总列，不再 `SUM(allocation)` 实时聚合（避免两处口径）。
> 3. `CHECK` 约束是最后一道防线：应用判断被绕过时由 PG 抛 `23514`，转译 `BIZ_409_OVER_ALLOCATED`。
> 4. 测试（Testcontainers）：两个并发核销同一 Invoice，必须一成一败；部分收款后再冲销，余额回到原值。

**`ar_aging`（视图/物化视图）**：按 `customer_id` 聚合 `Σ(total − allocated_amount − credited_amount)`，分 `0-30/31-60/61-90/90+` 桶（AC-17）；刷新策略见 S-09 修正（单飞队列 + 30s 去抖，不用 `CONCURRENTLY` 并发触发）。

### 3.8 审批与平台（12 张）

**`approval_flow` 流程定义**（F-1501）：id, code(`ORDER_DISPATCH`/`ORDER_SIGNOFF`/`WORKSHEET`/`QUOTATION`/`SALES_ORDER`/`INVOICE`/`PAYMENT`), object_type, version int, is_active, nodes jsonb, UNIQUE(code, version)。
`nodes` 示例（AP-3~AP-6 并行会签）：

```json
[
  { "node": "AP-2", "dept": "OPS", "mode": "SEQUENTIAL", "role": "DEPT_HEAD", "sla_hours": 4, "onReject": "S4" },
  { "node": "AP-3~6", "dept": ["TOW","BLD","HOSE","WH"], "mode": "COUNTERSIGN",
    "quorum": "ALL", "rejectPolicy": "ANY_REJECT_CLOSE_INSTANCE", "sla_hours": 2, "onReject": "S5" }
]
```

**`approval_instance`**：id, flow_code, flow_version, object_type, object_id, order_id, node_code, mode(`SEQUENTIAL`/`COUNTERSIGN`), quorum(`ALL`/`ANY`), status(`PENDING`/`APPROVED`/`REJECTED`/`CANCELLED`/`ESCALATED`), round_no int（第几轮，回退后 +1）, **expected_task_count int NOT NULL**（**B-05：建实例时固化的"应有审批数"，会签判定只比这个数**）, created_at, closed_at。IDX(object_type, object_id, status)、IDX(order_id)。

```sql
-- B-05 / NC-03：alive 必须与正文同口径——EXPIRED 既不算通过，也不算存活
-- v1.3 写 status <> 'VOIDED' 会把 EXPIRED 算进 alive → alive 恒等于 expected
--   → alive < expected 永不成立 → 既不升级也不关闭，实例静默卡死
SELECT count(*) FILTER (WHERE status = 'APPROVED')                              AS approved,
       count(*) FILTER (WHERE status IN ('APPROVED','PENDING','REJECTED'))      AS alive,
       count(*) FILTER (WHERE status = 'EXPIRED')                               AS expired,
       count(*)                                                                 AS total
FROM approval_task WHERE instance_id = $1;

-- 关闭/升级判定（唯一口径）：
--   approved = expected_task_count                  → APPROVED
--   alive    < expected_task_count（含出现 EXPIRED）→ needsEscalation
--   EXPIRED 任务不会自动变回 PENDING；只能走 resumeFromEscalated() 重派
```

```sql
-- M-10 + NB-05：唯一性挂在「审批对象」维度，不是订单维度
-- 原因：DC-07/DC-08 下 1 订单 = N 派工 = N 施工單，每张施工單都要走 AP-7；
--       以 order_id 为键会让第二张施工單建实例时撞唯一键（M4 直接不可用）
CREATE UNIQUE INDEX uq_instance_open
  ON approval_instance (
        object_type,
        COALESCE(object_id, '00000000-0000-0000-0000-000000000000'::uuid),  -- 哨兵：NULL 在唯一索引中互不相等
        flow_code, node_code)
  WHERE status = 'PENDING';

-- order_id 仅作查询冗余列（IDX(order_id, status)），不参与唯一性
```

> **B-05 三重保证（v1.3 修正实现，见 6.2 的 NB-02）**：① 判定用 `approved = expected_task_count`，`VOIDED` 既不计通过也不凑数；② 若 `alive < expected_task_count`（有任务被作废且未重建），实例**不允许置 APPROVED**，转 `ESCALATED` 并告警管理者——但**该写入必须在独立事务中完成**，否则会随审批异常一起回滚（NB-02）；③ `expected_task_count` 固化在实例上，历史轮次不随后续部门增减而变化。
>
> **NI-12 修正（粒度统一）**：`expected_task_count` 数的是 **`approval_task` 的条数**（一会签节点一条 task / 一个部门），`department_task` **只作执行记录、不参与会签判定**。原 v1.2 用 `ALL_DEPT_TASKS_CONFIRMED` 校验 `department_task`，而大楼部可能有 `PIPE_INSTALL + PIPE_REMOVE` 两条 → 出现"会签 4/4 已满但守卫不过"，订单静默卡在 S6。v1.3 的 `ALL_DEPT_TASKS_CONFIRMED` 改为校验"四部门各自的 `approval_task` 均 APPROVED"，并在详情页返回 `x/y` 进度与"卡住的部门名"。
>
> **`EXPIRED` 出口**：`approval_task.status` 增加 `EXPIRED`（SLA 超时且审批人未处理）。`alive` 的口径固定为 `count(*) FILTER (WHERE status IN ('APPROVED','PENDING','REJECTED'))`——**`EXPIRED` 既不算通过也不算存活**，因此出现 `EXPIRED` 时必然落入 `alive < expected` 分支。
>
> **R-1 修正（出口指向真实动作）**：该分支的唯一出口是 **`POST /approvals/instances/:id/resume`**（实现＝`CountersignService.resumeFromEscalated()`，见 6.2）——它做三件事：**把实例从 `ESCALATED` 拉回 `PENDING`** + 把 `EXPIRED`/失联任务重派给现职负责人（保留 `original_assignee_id`）+ `repair_count+1`。`/reassign` 仅作**同义别名**保留（旧文档/旧前端沿用），行为完全相同，不再有第二套实现。v1.4 此处只写"重置任务为 PENDING 并换人"，漏了"实例回 PENDING"，会导致恢复后 `decide()` 仍 409。
> **M-10 幂等**：建实例接口以 `(order_id, flow_code, node_code, action, version)` 为幂等键，命中 `uq_instance_open` 时返回既有实例而非报错。

**`approval_task`**（7.10 / F-1505）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| instance_id | uuid | FK，IDX(instance_id) | |
| node_code | text | | `AP-1`…`AP-11` |
| dept_code | text | IDX(dept_code, status) | |
| assignee_id | uuid | FK，IDX(assignee_id, status) | 解析到的部门负责人 |
| original_assignee_id | uuid | | 代理时记录原审批人 |
| status | text | | `PENDING`/`APPROVED`/`REJECTED`/`VOIDED`/`EXPIRED` |
| decision_note | text | | 驳回原因必填 |
| decided_at / decided_ip / decided_device | | | F-1505「时间、IP/设备，不可删除」 |
| is_proxy | bool + proxy_reason | | 管理者代审必填原因（4.2） |
| sla_due_at / escalated_at | timestamptz | IDX(status, sla_due_at) | 超时提醒与升级（F-1504） |
| | | UNIQUE(instance_id, dept_code) WHERE status<>'VOIDED' | 一会签节点每部门一条 |

**`attachment`**（B-11 修订）

| 字段 | 类型 | 约束/索引 | 说明 |
|---|---|---|---|
| id | uuid | PK | |
| owner_type | text | IDX(owner_type, owner_id) | `ORDER`/`WORKSHEET`/`INVOICE`/`PUMP`/`CUSTOMER`；**可为空＝未绑定（仅上传者本人可绑定一次）** |
| owner_id | uuid | | 绑定后不可改（触发器拒绝 `owner_type/owner_id` 变更） |
| **owner_dept_id** | **uuid** | **FK，可空，IDX** | **NB-07：未绑定态必须可落库，故改可空；绑定事务内由 owner 反查写入（`ORDER→order.dept_id`、`WORKSHEET→worksheet.dept_id`、`INVOICE→invoice.owner_dept_id`），**不允许由客户端或上传者部门填入** |
| **uploaded_by_operator_id** | **uuid** | **FK operator，null** | **B-11：由機手上传的照片可反查機手（机手 SELF 范围）** |
| file_key | text | UNIQUE | **服务端生成** `worksheets/{orderId}/{uuid}`，客户端不得指定 |
| mime / size_bytes / sha256 | | | `complete` 时校验 magic bytes 与 sha256 |
| exif_stripped | bool | | 入库前已剥离 |
| uploaded_by / created_at / bound_at | | | 绑定时间留痕 |

> **B-11 四条硬规则**
> 1. `POST /files/presign` 的 `ownerType/ownerId` 由**服务端解析**（缺省则 owner 为空），并在签名前 `assertCanWrite(ownerType, ownerId, ctx)`；`file_key` 由服务端生成，客户端无法覆盖他人对象。
> 2. **一次性绑定**：`POST /worksheets/:id/photos` 仅接受 `attachment.uploaded_by = ctx.userId AND attachment.owner_type IS NULL` 的附件（**NS-15：去掉 `created_at > now()-24h` 的时间窗** —— 离线补传常超过 24h，会被误拒；改为"只要未绑定即可绑"，另由每日任务清理 `owner_type IS NULL AND created_at < now()-7d` 的孤儿附件）；绑定即写 `owner_type/owner_id/owner_dept_id/bound_at`，触发器 `trg_attachment_no_rebind` 拒绝再次绑定或改挂。
> 3. **下载唯一入口** `GET /files/:id/download`：解析 owner → 复用 `assertInScope(owner, ctx)` → 生成 5 分钟签名 URL；不对外暴露 S3 直链。
> 4. `complete` 时校验 mime 白名单（`image/jpeg|png|webp`、`application/pdf`）、magic bytes、`Content-Disposition: attachment`；拒绝 `image/svg+xml`、`text/html`。
>
> **NB-07 修正（绑定完整性由 CHECK 保证）**：`owner_dept_id NOT NULL` 与"上传时不知道 owner"互斥；v1.3 改为可空 + 状态完整性强约束，绑定前后两种形态都合法、中间形态不可能存在：
>
> ```sql
> ALTER TABLE attachment ALTER COLUMN owner_dept_id DROP NOT NULL;
> ALTER TABLE attachment ADD CONSTRAINT ck_attachment_binding
>   CHECK ((owner_type IS NULL AND owner_id IS NULL
>           AND owner_dept_id IS NULL AND bound_at IS NULL)          -- 未绑定态
>       OR (owner_type IS NOT NULL AND owner_id IS NOT NULL
>           AND owner_dept_id IS NOT NULL AND bound_at IS NOT NULL)); -- 已绑定态
> ```
>
> **列表/下载谓词（与 5.3 一致）**：`owner_dept_id = ctx.deptId OR (owner_type IS NULL AND uploaded_by = ctx.userId)`——未绑定附件只对上传者本人可见，已绑定附件按归属部门可见；機手另按 `uploaded_by_operator_id = ctx.operatorId` 可见自己的照片。
**`audit_log`**（按月分区，append-only）：id, actor_id, actor_dept, action, object_type, object_id, result(`OK`/`DENIED`), request_id, ip, device, ua, extra jsonb, created_at。IDX(actor_id, created_at)、IDX(object_type, object_id)。

```sql
-- M-20 修正：分区表的唯一约束必须包含分区键，v1.0 的 PRIMARY KEY(id) 会直接报错
CREATE TABLE audit_log (
  id uuid NOT NULL DEFAULT gen_random_uuid(),
  created_at timestamptz NOT NULL DEFAULT now(),
  ...
  PRIMARY KEY (id, created_at)
) PARTITION BY RANGE (created_at);
```

**`field_change_log`**（F-2002）：id, object_type, object_id, field, old_value, new_value, reason, changed_by, request_id, **source(`TRIGGER`/`APP`)**, **event_seq bigint**, created_at。监听范围＝金额/工时/加班/材料/機手/泵車/日期/状态（清单见 `evr-common/audit/AuditedFields`）。

> **NI-10 修正（分区主键）**：本表按季度 `PARTITION BY RANGE (created_at)`，因此主键必须包含分区键：**`PRIMARY KEY (id, created_at)`**（v1.2 只修了 `audit_log`，此处会直接建表失败）。3.14 的自检改为**对全部分区表**断言"主键包含分区键"，不再逐表列举。
>
> **NI-11 修正（单写原则：触发器为唯一写入方）**：v1.2 由"MyBatis 拦截器 + 触发器"双写，同一次变更会产生两行、且 `old_value` 口径可能不同（应用侧读到值 vs `OLD/NEW`），AC-23 的"变更前后值"因此有歧义。v1.3 定稿：
> 1. **触发器是唯一写入方**（`trg_field_change_log_*`，共 N 支，按被审计表挂载）；
> 2. 应用侧只负责把"变更原因/请求号"注入会话变量：`SET LOCAL app.change_reason = ?, app.request_id = ?`（由 `AuditContextInterceptor` 在事务开始时设置），触发器读取这两个变量写入 `reason/request_id`；
> 3. 应用侧**不再写** `field_change_log`，拦截器只做两件事：设置会话变量 + 校验"被审计字段清单 vs 触发器挂载清单"一致（启动自检，M-14）；
> 4. 保留 `source` 列仅用于历史数据归并（老数据标 `APP`），新数据恒为 `TRIGGER`；不加去重唯一键——单写之后重复行不可能产生，唯一键反而会掩盖触发器重复挂载的 bug（该 bug 由启动自检发现）。
**`notification`**：id, recipient_id, channel(`INAPP`/`PUSH`/`EMAIL`/`SMS`/`WHATSAPP`), template_code, payload jsonb, status(`QUEUED`/`SENT`/`FAILED`/`READ`), related_type/related_id, sent_at, read_at, error。IDX(recipient_id, status)。
**`outbox_event`**：id, aggregate_type, aggregate_id, event_type, payload jsonb, status(`NEW`/`PUBLISHED`/`FAILED`), retry_count, created_at, published_at。IDX(status, created_at)。
**`integration_sync`**（B-10 修订）：id, system(`SAP`/`QB`/`WA`), direction, entity_type, entity_id, **business_key text NOT NULL**（不可变业务号：`invoice_no`/`payment_no`）, external_id, **idempotency_key text NOT NULL**, status(`PENDING`/`SUCCESS`/`FAILED`/`MANUAL`), request jsonb, response jsonb, error, **attempts int default 0**, **next_retry_at timestamptz**, last_at。

```sql
-- B-10：唯一键改为「同系统 + 同实体类型 + 同实体 + 同幂等键」，且不阻止失败后重试
CREATE UNIQUE INDEX uq_integration_key
  ON integration_sync (system, entity_type, entity_id, idempotency_key);

-- 幂等命中只在"已成功"时成立：失败记录允许原地累加 attempts 重试，不新建记录
-- 命中逻辑：status='SUCCESS' → 直接返回首次结果；status IN ('PENDING','FAILED') → 继续尝试
```

> **B-10 三条修正**
> 1. 幂等键与 `version` 解耦：`qb:invoice:<invoice_no>` / `qb:payment:<payment_no>`（业务号终身不变）；Invoice 内容变更后同步走**同一键 + QB update**，不再 create 第二张。
> 2. 唯一键含 `entity_id + idempotency_key`，`FAILED` 记录**复用同一行**重试（`attempts+1`、`next_retry_at` 退避），不因唯一约束而"永久锁死"。
> 3. 命中 `SUCCESS` 才返回首次结果；命中 `PENDING/FAILED` 返回 `202 {status:'RETRYING', attempts}`，并允许 `POST /payments/:id/qb-sync` 强制重触发。

**`number_sequence`**：scope text, period text, next_val int, prefix text, PRIMARY KEY(scope, period)。
**`export_log`**（F-2003）：id, user_id, module, filters jsonb, row_count, watermark_text, file_id, created_at。
**`shortage_alert`**（F-1701）：id, work_date, pump_model_id, demand_qty, avail_qty, gap, level(`HIGH`/`NORMAL`), status(`OPEN`/`ACKED`/`CLOSED`), affected_orders jsonb, created_at。

```sql
-- M-20 修正：表达式不能出现在 UNIQUE 表约束里，必须写成表达式索引
CREATE UNIQUE INDEX uq_shortage_daily
  ON shortage_alert (work_date, pump_model_id, ((created_at AT TIME ZONE 'Asia/Hong_Kong')::date));
```

### 3.9 索引与分区汇总

| 场景 | 索引 |
|---|---|
| 订单列表按状态/日期 | `idx_order_status_created(status, created_at desc)`、`idx_order_dept(owner_dept_id, status)` |
| 我的待办 | `idx_task_assignee(assignee_id, status, sla_due_at)` |
| 按日派工看板 | `idx_assignment_date(work_date, status)` |
| 機手/泵車占用查询 | `resource_booking` 上的 GiST 索引（排他约束自动创建） |
| 缺口聚合 | `idx_req_date_model(work_date, pump_model_id)` |
| 账龄 | `idx_invoice_customer_due(customer_id, due_date) WHERE status IN (...)` |
| 客户查重 | `gin (name gin_trgm_ops)` + `idx_customer_phone` |
| 移动端待办 | `idx_ws_review(review_status, submitted_at)` |
| 审计 | `audit_log` 按月、`field_change_log` 按季度 `PARTITION BY RANGE (created_at)`；**两者主键均为 `(id, created_at)`**（分区键必须进主键，NI-10）；新建分区由 `PartitionMaintenanceJob` 提前 3 个月创建，缺分区会导致写入失败 → 纳入 `SchemaGuard` 检查 |

### 3.10 派工时段冲突的实现（X-01 / X-02 / X-08 / H-04 / H-05）

**核心思路：把「占用」抽象为独立资源日历表，用 PostgreSQL 排他约束做并发安全的唯一真源。**

```sql
-- 前置：等值比较 text/uuid 需 btree_gist；range 重叠需内置 gist
CREATE EXTENSION IF NOT EXISTS btree_gist;

-- 统一占用表：泵車、機手共用一张，避免"派工查一次、维修查一次"的漏判
CREATE TABLE resource_booking (
  id            uuid PRIMARY KEY,
  resource_type text NOT NULL CHECK (resource_type IN ('PUMP','OPERATOR')),
  resource_id   uuid NOT NULL,
  occupied      tstzrange NOT NULL,
  source_type   text NOT NULL CHECK (source_type IN ('ASSIGNMENT','MAINTENANCE','ABSENCE','MANUAL')),
  source_id     uuid,
  status        text NOT NULL DEFAULT 'CONFIRMED'
                CHECK (status IN ('HOLD','CONFIRMED','RELEASED')),
  created_by    uuid NOT NULL,
  created_at    timestamptz NOT NULL DEFAULT now(),
  CHECK (NOT isempty(occupied))
);

-- 同一资源，未释放的时段不得重叠 —— 数据库层面兜底，任何并发都绕不过去
ALTER TABLE resource_booking
  ADD CONSTRAINT ex_booking_no_overlap
  EXCLUDE USING gist (resource_type WITH =, resource_id WITH =, occupied WITH &&)
  WHERE (status <> 'RELEASED');

CREATE INDEX idx_booking_resource ON resource_booking (resource_type, resource_id, occupied);
```

**落库流程（`BookingService.hold()`，在派工事务内）**

1. **计算占用窗口**（唯一出口 `OccupiedRange`，M-04 + B-07）。**两个出口必须分清**：

```java
// evr-domain/dispatch/OccupiedRange.java —— 全系统唯一时段计算出口
public final class OccupiedRange {
    private static final ZoneId HKT = ZoneId.of("Asia/Hong_Kong");

    /** ① 落库窗口：只含实际作业时段，不含任何缓冲（resource_booking.occupied 的唯一来源） */
    public static OccupiedRange window(LocalDate workDate, LocalTime timeFrom, LocalTime timeTo) {
        LocalDateTime start = LocalDateTime.of(workDate, timeFrom);
        LocalDate endDate = timeTo.isAfter(timeFrom) ? workDate : workDate.plusDays(1);
        LocalDateTime end = LocalDateTime.of(endDate, timeTo);
        return of(start.atZone(HKT).toInstant(), end.atZone(HKT).toInstant());
    }

    /** ② 预检/展示窗口：需要把缓冲算进去时用（候选查询、冲突提示、日历展示），不得写入 booking */
    public static OccupiedRange of(LocalDate workDate, LocalTime timeFrom, LocalTime timeTo,
                                   int bufferBeforeMin, int bufferAfterMin) {
        OccupiedRange plain = window(workDate, timeFrom, timeTo);
        return of(plain.from().minusSeconds(bufferBeforeMin * 60L),
                  plain.to().plusSeconds(bufferAfterMin * 60L));
    }

    /** 落库参数：生成 PG 的 tstzrange 字面量，禁止在 SQL 里裸写 date::timestamptz */
    public String toPgRange() {
        return "[" + from() + "," + to() + ")";
    }
}
```

> **M-04 缓冲口径（v1.5 定稿）**
> - `resource_booking.occupied` **只存不含缓冲的实际作业窗口**，因此 `ex_booking_no_overlap` 的排除约束只承担「实重叠」判定；
> - `assignment.buffer_before_min / buffer_after_min` 是**派工时点快照**，用于相邻间距判定与"为何判冲突"的解释，不参与 `occupied` 计算，也不回改历史行；
> - **相邻间距另做探测查询**（同一资源取紧邻在前/后的占用及其派工缓冲），判定式为：
>   - 与前单：`本单 start − 前单 end ≥ max(前单 buffer_after, 本单 buffer_before)`
>   - 与后单：`后单 start − 本单 end ≥ max(本单 buffer_after, 后单 buffer_before)`
>   - **单向取大，绝不相加**；边界 `gap = required` 放行，`gap < required` 阻断；
> - 缓冲值来源优先级：`site_transfer_matrix(from_site, to_site).travel_minutes` → 地盤 `access_from/access_to` 推导 → 全局默认 30 分钟（`dict_item(type='DEFAULT_BUFFER')`，可配）；
> - 需求行时段**必填**（不再有"未填即 08:00–18:00"的隐式默认），前端默认值取地盤进场窗；
> - 冲突两级：**实重叠 = 硬阻断**（`BIZ_409_SLOT_CONFLICT`，优先判定、不可覆盖）；**仅间距不足 = 默认 409**（`field=buffer`），仅 Operation 负责人填非空原因可放行，落库 `WARN_SLOT_TIGHT` + `override_reason`（X-11）；
> - 降级为纯软告警（200 + 警告、无需负责人确认）的前提：产品确认"允许无提示地压缩转场时间"，届时需新增独立的警告字段与前端二次确认交互。

2. 开事务 → **先 `SAVEPOINT sp_booking`** → 插入两条 booking（`PUMP`、`OPERATOR`，`source_type='ASSIGNMENT'`）→ 插入 `assignment`（`status='PENDING_REVIEW'`，引用两个 booking id）。
3. 若触发 `ex_booking_no_overlap`（SQLSTATE `23P01`），**必须先回滚到保存点再回查**，否则事务已 aborted（B-06）：

```java
// evr-domain/dispatch/BookingService.java（片段）
@Transactional
public Assignment hold(HoldCommand cmd) {
    jdbc.execute("SAVEPOINT sp_booking");
    try {
        assignmentMapper.insertDraft(cmd);                 // status=PENDING_REVIEW
        bookingMapper.insertBatch(cmd.bookings());         // 泵車 + 機手两条占用
        jdbc.execute("RELEASE SAVEPOINT sp_booking");
    } catch (DataIntegrityViolationException e) {
        if (!"23P01".equals(SqlStateUtils.code(e))) throw e;
        jdbc.execute("ROLLBACK TO SAVEPOINT sp_booking");  // 关键：否则后续查询报 25P02
        List<Conflict> conflicts = conflictMapper.findConflicts(cmd.bookings());
        auditWriter.writeConflict(cmd, conflicts);         // 失败也留痕
        throw new BizException(ErrorCode.BIZ_409_SLOT_CONFLICT, conflicts);
    }
    eventPublisher.publish(new AssignmentHeld(cmd.assignmentId()));  // 走 outbox
    return assignmentMapper.getById(cmd.assignmentId());
}
```

```sql
-- 冲突详情（供 UI 展示"与哪张单冲突"）—— 必须在 ROLLBACK TO SAVEPOINT 之后执行
SELECT b.source_type, b.source_id, b.resource_type, b.occupied,
       o.order_no, o.status, a.work_date
FROM resource_booking b
LEFT JOIN assignment a ON a.id = b.source_id AND b.source_type = 'ASSIGNMENT'
LEFT JOIN rental_order o ON o.id = a.order_id
WHERE b.resource_type = $1 AND b.resource_id = $2
  AND b.status <> 'RELEASED' AND b.occupied && $3;
```

> **B-06 补充：错误码与重试策略**（v1.0 只处理了 `23P01`）
>
> | SQLSTATE | 含义 | 处理 |
> |---|---|---|
> | `23P01` | 排他约束冲突 | `ROLLBACK TO SAVEPOINT` → 回查冲突 → `409 BIZ_409_SLOT_CONFLICT`（不重试，业务冲突） |
> | `40001` | 序列化失败 | 整事务重试，指数退避 3 次（100/300/900ms），附带抖动 |
> | `40P01` | 死锁 | 整事务重试 3 次；同时按 id 升序加锁、按 `resource_id` 排序插入以降低概率 |
> | `25P02` | 事务已中止 | **不允许出现在业务路径**（CI 断言：捕获 `23P01` 的代码块必须先有 `ROLLBACK TO SAVEPOINT`） |
>
> 实现位置：`common/db/retry.ts` 统一包装 `withRetryableTx()`，业务代码不各自 catch。

4. 释放：取消派工（T07/T19）、改派（F-409）、维修完工 → `UPDATE resource_booking SET status='RELEASED'`，**不物理删除**（保留占用历史供追溯）；同时 `assignment.status` 相应置 `RELEASED/CANCELLED`。
5. 维修计划（X-08）与機手休假（H-05）走同一张表 → 派工时天然被排他约束拦下，不需要额外写「维修区间比对」代码。
6. `DRAFT` 状态的试排：**不落 booking**，仅前端内存试算；落库即 `PENDING_REVIEW`（`assignment.pump_booking_id/operator_booking_id` 为 `NOT NULL`，DB 层不允许"有派工无占用"）。
7. **改时段（PATCH）**：同事务内先 `RELEASE` 旧 booking → 用新参数 `hold()` 新 booking → 更新 `assignment` 的两个 booking 引用；由 `trg_assignment_booking_guard` 保证引用与 `occupied` 一致（M-07）。

> 为什么不用应用层「先查后写」：两个 Operation 同时给同一台车派单，`SELECT ... WHERE NOT EXISTS` 在 `READ COMMITTED` 下都会通过，随后双写成功。排他约束是唯一在数据库层面无竞态的做法。代码审查要求：`resource_booking` 的任何写入路径必须经过 `BookingService`，且**任何 `23P01` 处理必须带 SAVEPOINT**。

**一致性兜底（M-07）**

| 手段 | 内容 |
|---|---|
| 结构约束 | `assignment.pump_booking_id / operator_booking_id` `NOT NULL + UNIQUE + FK`；`work_date` 由触发器校验等于 `pump_booking.occupied` 下界的香港日期 |
| 触发器 | `trg_assignment_booking_guard`：校验 booking 的 `resource_type`、`source_id` 指向本 assignment、`status<>'RELEASED'`、`occupied` 非空；`trg_booking_no_hard_delete`：禁止删除未被释放的 booking |
| 每日一致性任务 | 三类差异 → `HIGH` 告警：① 有效 assignment 缺 booking；② booking 的 `source_id` 指向不存在/已取消的 assignment；③ `work_date` 与 booking 下界日期不符 |

### 3.11 泵車可用性与候选查询（F-501 / F-401 / V-01~V-06）

**目标**：一次查询同时返回「可用车清单 + 每辆车逐项硬约束通过情况 + 不可选原因」，避免 N 次往返。

```sql
-- 输入：$1 work_date, $2 window(tstzrange，预检窗口 = 实际作业时段 + 默认/矩阵缓冲), $3 site_id
-- 说明：$2 只用于候选预检（宁可少列、不可错放）；落库另用「不含缓冲窗口」写 booking，
--       再对相邻占用做单向间距判定（见 3.10），因此候选与落库的窗口口径不同、判定目标相同
WITH site AS (
  SELECT s.*, pm.size_class AS required_size_class
  FROM site s LEFT JOIN pump_model pm ON pm.id = s.specified_pump_model_id
  WHERE s.id = $3
)
SELECT
  p.id, p.pump_no, pm.name AS model_name, pm.size_class,
  live.status AS display_status,
  -- 逐项硬约束（B-12：V-01 只看永久不可用，时间可用性一律由 booking 判定）
  (p.status <> 'DISABLED')                                       AS ok_v01_usable,
  NOT EXISTS (SELECT 1 FROM resource_booking b
              WHERE b.resource_type='PUMP' AND b.resource_id=p.id
                AND b.status<>'RELEASED' AND b.occupied && $2)    AS ok_v02_time,
  (site.specified_pump_model_id IS NULL
    OR site.specified_pump_model_id = p.model_id)                AS ok_v03_model,
  (site.max_footprint_l IS NULL
    OR (pm.footprint_l <= site.max_footprint_l
        AND pm.footprint_w <= site.max_footprint_w))             AS ok_v04_footprint,
  (site.max_chassis_height IS NULL
    OR coalesce(p.chassis_height, pm.chassis_height) <= site.max_chassis_height) AS ok_v05_chassis,
  (NOT site.requires_inspection OR p.inspection_expiry >= $1)     AS ok_v06_inspection,
  -- 辅助信息：下一占用、冲突来源（供 UI 展示原因）
  (SELECT min(b.occupied) FROM resource_booking b
   WHERE b.resource_type='PUMP' AND b.resource_id=p.id
     AND b.status<>'RELEASED' AND b.occupied > $2)                AS next_busy_at,
  hit.order_no   AS conflict_order_no,
  hit.occupied   AS conflict_window,
  p.current_site_id
FROM pump p
JOIN pump_model pm ON pm.id = p.model_id
LEFT JOIN v_pump_live_status live ON live.pump_id = p.id
CROSS JOIN site
LEFT JOIN LATERAL (
  SELECT o.order_no, b.occupied
  FROM resource_booking b
  LEFT JOIN assignment a ON a.id = b.source_id AND b.source_type = 'ASSIGNMENT'
  LEFT JOIN rental_order o ON o.id = a.order_id
  WHERE b.resource_type = 'PUMP' AND b.resource_id = p.id
    AND b.status <> 'RELEASED' AND b.occupied && $2
  LIMIT 1
) hit ON true
WHERE p.status <> 'DISABLED'
ORDER BY ok_v02_time DESC, ok_v03_model DESC, p.pump_no;
```

> 注：正式 SQL 由 `dispatch/pump-candidate.sql` 维护并纳入 SQL 快照测试；`ok_v01..ok_v06` 布尔列与 `conflict_order_no/conflict_window` 一起返回，前端无需二次请求。

**B-12 / M-05 三条口径统一**

| 项 | v1.1 规则 |
|---|---|
| V-01 | 只判 `p.status <> 'DISABLED'`（人工永久停用）。维修、已派、作业中一律由 `resource_booking` 判定，避免"今天的作业车明天不可用"的误拦与"当前空闲但明日排满"的漏判 |
| 窗口来源 | 候选查询用**含默认缓冲的预检窗口**（`OccupiedRange.of(date, from, to, buffer, buffer)`），落库用**不含缓冲的实际窗口**（`OccupiedRange.window(...)`）+ 相邻间距判定。接口只接受 `requirementId`（可选 `start/end` 仅用于试算，同样由服务端生成窗口）。单测断言（v1.5 定稿）：**候选报实重叠的车，落库必 409；候选 ok 的车，落库不得因实重叠失败，但可能因缓冲间距不足 409（Operation 负责人填原因可放行）** |
| 展示态 | `display_status` 来自 `v_pump_live_status`（booking + 开工事件派生），仅用于 UI 文案（"維修中"/"今日 14:00 後空閒"），**不参与 `ok_v0x` 判定** |

前端按 `ok_v01 … ok_v06` 渲染逐项 ✅/❌ 与原因文案（`該時段已被 SO-…-001 佔用` / `型號不符（地盤指定 46m）` / `佔地面積超出地盤限制`），符合「不允许静默放行」（3.2）。**v1.5 起 UI 文案须区分两类冲突**：「重疊」（实重叠，不可放行）与「間隔不足」（缓冲不足，Operation 负责人可填原因放行），不得统一显示为"已被佔用"。

**機手候选**同理：先硬约束过滤（H-01 型号等级、H-02 黑名单 `NOT EXISTS site_operator_blacklist`、H-03 证件、H-04 占用、H-05 状态/休假），再软性评分排序：

```
score = 0.35 * skill_score(operator, pump_model)          -- S-01
      + 0.30 * (1 - min(1, distance_km / 40))             -- S-02
      + 0.15 * chemistry(operator, hose_workers)          -- S-03
      + 0.10 * continuity(operator, site, date)           -- S-04
      + 0.10 * (employment='SELF' ? 1 : 0)                -- S-05
```

权重存 `dict_item`/配置表，可在管理端调整（S 系列只影响排序，不影响可派性）。**距离**：P0 用機手住址到地盤的直线距离 × 道路系数 1.4（避免依赖付费地图 API）；P1 接入路径规划。

### 3.12 泵車不足缺口计算（F-1701 / 3.4 / E-8）

```sql
-- 前置：连接固定 timezone=UTC（B-07）；所有 date→timestamptz 必须显式 AT TIME ZONE 'Asia/Hong_Kong'
WITH demand AS (
  SELECT r.work_date, r.pump_model_id, sum(r.pump_qty) AS demand_qty,
         array_agg(DISTINCT o.order_no) AS order_nos
  FROM order_requirement r
  JOIN rental_order o ON o.id = r.order_id
  WHERE r.status <> 'CANCELLED'
    AND o.status NOT IN ('CANCELLED','VOID','CLOSED')
    AND r.work_date BETWEEN $1 AND $2
  GROUP BY 1, 2
),
day AS (   -- 每个 work_date 的香港自然日区间，唯一口径
  SELECT d.*,
         tstzrange((d.work_date::timestamp AT TIME ZONE 'Asia/Hong_Kong'),
                   ((d.work_date + 1)::timestamp AT TIME ZONE 'Asia/Hong_Kong'), '[)') AS day_range
  FROM demand d
),
cap AS (
  SELECT d.work_date, d.pump_model_id,
    -- B-12 口径统一：车队总量与可用量都基于「未停用」+「该日无占用」，不再混用 IDLE/ASSIGNED
    count(p.id) FILTER (WHERE p.status <> 'DISABLED') AS fleet_qty,
    count(p.id) FILTER (
      WHERE p.status <> 'DISABLED'
        AND NOT EXISTS (
          SELECT 1 FROM resource_booking b
          WHERE b.resource_type='PUMP' AND b.resource_id=p.id
            AND b.status<>'RELEASED' AND b.occupied && d.day_range
        )
    ) AS avail_qty
  FROM day d
  LEFT JOIN pump p ON p.model_id = d.pump_model_id
  GROUP BY 1, 2
)
SELECT d.work_date, d.pump_model_id,
       d.demand_qty, c.fleet_qty, c.avail_qty,
       greatest(d.demand_qty - coalesce(c.avail_qty, 0), 0) AS gap,
       d.order_nos
FROM day d LEFT JOIN cap c USING (work_date, pump_model_id)
WHERE d.demand_qty > coalesce(c.avail_qty, 0);
```

- **B-07 时区口径**：`work_date` 与 `day_range` 的换算**只允许**出现在上面这段（以及 `toOccupiedRange()`）中；全库禁止裸 `date::timestamptz`（CI 用正则拦截）。同一数据集在 `TZ=UTC` 与 `TZ=Asia/Hong_Kong` 两种会话时区下结果必须一致（Testcontainers 双跑用例）。
- **B-12 口径统一**：`fleet_qty` 与 `avail_qty` 同时以 `status <> 'DISABLED'` 为基，差别只在"该日是否有未释放 booking"，不会出现"总量 3 / 可用 5"这类自相矛盾的数。
- **触发**：订单保存后、派工保存后、泵車转维修/停用后（事件驱动，去抖 500ms）；每日 18:00 由 `ShortageDailyJob`（`@Scheduled(cron="0 0 18 * * *", zone="Asia/Hong_Kong")` + ShedLock）生成次日清单；即使 Redis 丢失也不影响（DB 扫描为准，见 M-21）。
- **落库**：写 `shortage_alert`（幂等键 `work_date+model+当日`），再经 `notify` 推送 Operation 负责人 / 销售部负责人 / 管理者（A-05：缺口 ≥1 即告警）。
- **不阻断下单**（E-8），只告警；Operation 决策（改期/外租/调型号）记入订单备注与 `order_state_transition.payload`。

### 3.13 编号生成（F-203 / F-1202 / A-17）

```sql
INSERT INTO number_sequence (scope, period, prefix, next_val)
VALUES ('SO', to_char(now() AT TIME ZONE 'Asia/Hong_Kong', 'YYYYMMDD'), 'SO', 1)
ON CONFLICT (scope, period)
DO UPDATE SET next_val = number_sequence.next_val + 1
RETURNING prefix || '-' || period || '-' || lpad(next_val::text, 3, '0') AS no;
```

- 与业务写入**同一事务**：事务回滚则序列回滚（不会跳号）；Invoice 只在 `T31 审核通过` 时取号。
- 并发安全由 `ON CONFLICT DO UPDATE` 的行锁保证。
- 作废单**保留号码**，不回收（A-17）；`invoice_seq` 提供连续性校验任务（每日检查缺号并告警）。

### 3.14 迁移与初始化

1. **迁移工具链（M-20 修订，v1.2 简化）**：**Flyway 是唯一 DDL 入口**，`spring.flyway.enabled=true`、`baseline-on-migrate=false`；应用不自动建表（无 ORM schema sync），因此 v1.1 中"Prisma drift 会删掉排他约束"的风险**在 v1.2 结构上消失**。迁移文件按「建表 → 建约束/索引 → 建触发器 → 建视图」分段命名（`V1__schema.sql`、`V2__constraints.sql`、`V3__triggers.sql`、`V4__views.sql`），禁止在后续版本中重写历史文件。
2. **迁移后自检**（`V9x__verify.sql` 或启动时 `SchemaGuard` Bean，CI 与生产发布后必跑）：断言对象存在——`ex_booking_no_overlap`、`uq_instance_open`（**对象维度**）、`uq_app_user_operator`、`uq_integration_key`、`uq_shortage_daily`、`ck_assignment_booking_required`、`ck_attachment_binding`、`ck_invoice_amount_invariant`（`allocated+credited<=total`）、`uq_assignment_seq`（`(requirement_id, pump_id, seq_no)`）、`trg_assignment_booking_guard`、`trg_attachment_no_rebind`、`trg_pricing_rule_close_prev`（**SECURITY DEFINER**）、`v_assignment`（**含 `buffer_*`**）、`v_pump_live_status`、`ar_aging`；任一缺失则启动失败（fail-fast）。
> 另三条**行为式**自检（不只是查对象存在）：
> ① **全部分区表**的主键包含分区键（`pg_index` + `pg_partitioned_table` 联查，不再逐表列举）；
> ② 以**应用账号**执行 `CALL sp_pricing_rule_add(...)` 插入新规则必须成功，且旧行 `effective_to` 已封口（NB-06 的功能验证）；
> ③ 以**应用账号** `INSERT INTO attachment(owner_type NULL)` 必须成功、`INSERT ... owner_type='ORDER'` 但 `owner_dept_id IS NULL` 必须被 `ck_attachment_binding` 拒绝（NB-07）。
3. **账号权限**：`flyway` 使用 `MIGRATION_DATABASE_URL`（DDL 权限），应用使用 `DATABASE_URL`（仅 DML；审计三表只授 `INSERT`）。
4. Seed（可重复执行，`V0xx__seed.sql` 或 `DataSeeder`）：8 部门 + 8×3 角色 + 权限码全集 + 字典（含 `DEFAULT_WINDOW`/`DEFAULT_BUFFER`）+ 泵車型号 + 首版 `pricing_rule`（DC-02 默认值）+ `approval_flow` v1 + 管理员账号。
5. 历史数据（A-20）：`evr-app` 提供 `CsvImportRunner`（`--import=customers --dry-run`），先出校验报告（重复客户、非法日期、型号缺失），`--commit` 才落库；导入按行独立事务。

### 3.15 v1.0 → v1.1 数据模型变更补丁总表（v1.2 未改；v1.3 的变更见 3.16）

> 供复审逐条核对；「影响表」列可直接对应到迁移文件。

| # | 变更 | 类型 | 影响表 | 对应评审 |
|---|---|---|---|---|
| 1 | `app_user.operator_id uuid FK` + `uq_app_user_operator` 部分唯一索引 | 新增列/索引 | app_user | B-01 |
| 2 | `worksheet / quotation / finance_sales_order / invoice / payment / payment_allocation / department_task / attachment` 补齐 `dept_id`、`owner_dept_id`（NOT NULL） | 新增列 | 8 张 | B-02 |
| 3 | `worksheet.client_request_id` UNIQUE | 新增列 | worksheet | B-02/离线幂等 |
| 4 | `order_requirement.window_start_at/window_end_at timestamptz NOT NULL`；`time_from/time_to` 改 NOT NULL 且语义为 HKT 本地时间 | 新增/收紧 | order_requirement | B-07、M-04 |
| 5 | `assignment` 删除 `work_start_at/work_end_at`；新增 `pump_booking_id`、`operator_booking_id`（FK/UNIQUE）——**v1.3 修正：两列改「可空」并加 `ck_assignment_booking_required`，否则 DRAFT 无法插入（NB-03）；`buffer_before_min/buffer_after_min` 改为「快照保留」而非删除（NI-09）** | 删除+新增 | assignment | M-07、NB-03、NI-09 |
| 6 | 新增视图 `v_assignment`（暴露 `work_start_at/work_end_at/occupied`）；**v1.3 追加 `buffer_before_min/buffer_after_min`、`pump_admin_status`，出参字段清单只增不减（NI-09）** | 视图 | — | M-07、NI-09 |
| 7 | 新增触发器 `trg_assignment_booking_guard`、`trg_booking_no_hard_delete` | 触发器 | assignment / resource_booking | M-07 |
| 8 | `department_task` 唯一键纳入 `assignment_id`；`status` 增加 `VOIDED` | 约束/枚举 | department_task | M-20、B-05 |
| 9 | `approval_instance.expected_task_count NOT NULL`；新增 `uq_instance_open`——**v1.3 修正：唯一键维度由 `order_id` 改为 `(object_type, object_id, flow_code, node_code)`（NB-05），`order_id` 降为冗余查询列** | 新增列/索引 | approval_instance | B-05、M-10、NB-05 |
| 10 | `quotation / quotation_line / finance_sales_order / finance_sales_order_line / invoice_line` 行级快照：`unit_price_snapshot`、`rule_snapshot jsonb`、`discount_amount`、`price_rule_snapshot_id`；`finance_sales_order.discount_amount` | 新增列 | 5 表 | B-08、M-12 |
| 11 | `invoice.allocated_amount/credited_amount` + 两条 CHECK；`payment.allocated_amount` + CHECK；**v1.3 追加表级 `CHECK (allocated_amount + credited_amount <= total)`（NI-05）** | 新增列/约束 | invoice / payment | B-09、NI-05 |
| 12 | `payment.source`、`payment.external_id` + `uq_payment_external` | 新增列/索引 | payment | D-05 |
| 13 | `integration_sync.business_key/next_retry_at`；`uq_integration_key(system, entity_type, entity_id, idempotency_key)` | 新增列/索引 | integration_sync | B-10 |
| 14 | `attachment.owner_dept_id/uploaded_by_operator_id/bound_at`；`trg_attachment_no_rebind`；`owner_type` 允许 NULL——**v1.3 修正：`owner_dept_id` 同时改可空，并加 `ck_attachment_binding` 绑定完整性 CHECK（NB-07）** | 新增列/触发器/约束 | attachment | B-11、NB-07 |
| 15 | `pump.status` 语义降级（派生）；新增视图 `v_pump_live_status`——**v1.3 修正：`status` 列物理删除，改 `admin_status`（可写）+ 视图派生（NI-07），否则维修流程与投影任务双写** | 删列/新增列/视图 | pump | B-12、NI-07 |
| 16 | 新增 `site_transfer_matrix` 表 | 新增表 | — | M-04 |
| 17 | `audit_log` 主键改为 `(id, created_at)` | 约束修正 | audit_log | M-20 |
| 18 | `shortage_alert` 唯一约束改为表达式索引 `uq_shortage_daily` | 索引修正 | shortage_alert | M-20 |
| 19 | `pricing_rule` 只增不改：`trg_pricing_rule_close_prev`，收回应用账号 UPDATE/DELETE | 触发器/权限 | pricing_rule | M-12 |
| 20 | 表数量 55 → **56**（+`site_transfer_matrix`），视图 1 → **3**（`ar_aging`、`v_assignment`、`v_pump_live_status`） | 汇总 | — | — |

### 3.16 v1.2 → v1.3 数据模型变更（第二轮复审，共 9 项）

| # | 变更 | 类型 | 影响表 | 迁移注意 | 对应 |
|---|---|---|---|---|---|
| 1 | `assignment.pump_booking_id/operator_booking_id` 改**可空**，新增 `ck_assignment_booking_required` | 放宽+约束 | assignment | **顺序**：放宽 → 回填历史 DRAFT → 加 CHECK | NB-03 |
| 2 | `assignment.buffer_before_min/buffer_after_min` **恢复为快照列**（NOT NULL） | 新增列 | assignment | 回填取当时 booking 计算值 | NI-09 |
| 3 | `assignment.seq_no int NOT NULL DEFAULT 1`、`is_relay bool`，新增 `uq_assignment_seq(requirement_id, pump_id, seq_no)` | 新增列/索引 | assignment | 历史行 `seq_no=1`；若同键多行需人工确认后重排 | NI-13 |
| 4 | `rental_order.owner_dept_id` 改**可空**（语义＝当前待办部门，会签期间 NULL） | 放宽 | rental_order | 回填当前实际待办部门 | NB-01 |
| 5 | `attachment.owner_dept_id` 改**可空**，新增 `ck_attachment_binding` | 放宽+约束 | attachment | 回填：已绑定行按 owner 反查补齐，未绑定行保持 NULL | NB-07 |
| 6 | `invoice` 新增表级 `ck_invoice_amount_invariant`（`allocated+credited<=total`） | 约束 | invoice | 加约束前先跑校验查询，清理历史超额行 | NI-05 |
| 7 | `uq_instance_open` 重建为**对象维度**（含 `COALESCE(object_id, 哨兵)`） | 索引重建 | approval_instance | 先 `DROP INDEX` 再建；历史行回填 `object_type/object_id` | NB-05 |
| 8 | `field_change_log` 主键改 `(id, created_at)`；新增 `source`、`event_seq` | 约束修正/新增列 | field_change_log | 分区表需重建或 `ATTACH` 前调整；历史行 `source='APP'` | NI-10/NI-11 |
| 9 | `pump.status` **删除**，新增 `pump.admin_status`（NOT NULL DEFAULT `ACTIVE`） | 删列+新增列 | pump | 回填：`IDLE/ASSIGNED/WORKING/RETURNING→ACTIVE`，`MAINTENANCE→MAINTENANCE_LOCK`，`DISABLED→DISABLED`；`pump_status_log` 同步加 `event_type` | NI-07 |

> **表/视图数量（v1.3 不变）**：56 表 + 3 视图。v1.3 只做列与约束的增删，**不新增表**，因此 §3.1 清单与 ER 图无需改动。

---

## 4. 关键接口清单

### 4.0 通用约定

| 项 | 约定 |
|---|---|
| 基址 | `https://<host>/api/v1` |
| 认证 | `Authorization: Bearer <access_jwt>`；`POST /auth/refresh` 续期 |
| 请求头 | `X-Request-Id`（必带，回写审计）、`Idempotency-Key`（所有 POST 副作用接口）、`If-Match: <version>`（更新类，等价于 body.version） |
| 响应包络 | `{ "data": ..., "meta": { "page", "pageSize", "total" }, "requestId": "..." }` |
| 错误包络 | `{ "code": "BIZ_409_SLOT_CONFLICT", "message": "泵車該時段已被佔用", "details": [{ "field": "pump_id", "reason": "...", "conflictOrderNo": "SO-..." }], "requestId": "..." }` |
| 权限注解 | 每个接口标注 `perm`（功能权限码）与 `scope`（数据范围，见第 5 章）；未声明者默认拒绝（fail-closed） |
| **动作型接口** | **B-03：所有 `POST .../:id/{approve,reject,confirm,send,sign,reopen,allocate,transition}` 一律经 `ActionGuard`（任务/单据归属 + 状态 + 部门负责人三重校验），禁止仅凭 `id` 取对象后直接执行；见 5.4** |
| **幂等键作用域** | **`Idempotency-Key` 的存储键为 `(userId, method, path, key)`，有效期 24h；同键并发进行中返回 `409 BIZ_409_IDEMPOTENT_INFLIGHT`；跨账号重放必然不同键（S-02）** |
| 分页 | `?page=1&pageSize=20&sort=-created_at`，`pageSize ≤ 100` |
| 导出 | 统一 `POST /exports`，异步生成 + 水印 + `export_log` 留痕 |
| 契约 | **springdoc-openapi 生成 OpenAPI 3（`/v3/api-docs`）为唯一真源**；前端 `npm run gen:api` 用 `openapi-typescript` 生成 `src/api/generated/types.ts`，CI 校验"生成结果与仓库内文件一致"，过期即失败 |

### 4.1 认证与组织（M16）

| 方法 | 路径 | 说明 | perm | scope |
|---|---|---|---|---|
| POST | `/auth/login` | 账密登录，返回 access/refresh | — | — |
| POST | `/auth/otp/send`、`/auth/otp/verify` | 機手/工人手机号 OTP 登录（A-01） | — | — |
| POST | `/auth/refresh`、`/auth/logout` | 续期 / 注销 | — | — |
| GET | `/me` | 当前用户 + 部门 + 权限码 + 数据范围（前端菜单依据） | — | SELF |
| GET/POST/PATCH | `/departments`、`/users`、`/users/:id` | 组织与用户管理 | `org:manage` | ALL |
| PUT | `/users/:id/roles` | 授予角色 | `org:manage` | ALL |
| GET/PUT | `/roles/:id/permissions` | 角色权限与数据范围配置 | `org:manage` | ALL |
| POST | `/approval-delegates` | 设置审批代理 | `org:manage` | ALL |

### 4.2 客户与地盤（M1 / M8）

| 方法 | 路径 | 说明 | perm | scope |
|---|---|---|---|---|
| GET | `/customers` | 列表，支持 `q`（名称/电话模糊，F-102）、`sapCode` | `customer:read` | DEPT |
| GET | `/customers/check-duplicate?name=&phone=` | 查重（建档前调用，AC-02） | `customer:read` | DEPT |
| POST | `/customers` | 建档，返回 `customer_no` | `customer:create` | DEPT |
| GET/PATCH | `/customers/:id` | 详情 / 编辑（含 `version`） | `customer:read` / `customer:update` | DEPT |
| GET | `/customers/:id/360` | 订单/Invoice/未收款/欠款天数（F-103） | `customer:read` + `billing:read` | DEPT |
| POST | `/customers/:id/contacts`、`/customers/:id/price-agreements` | 联系人、协议价 | `customer:update` | DEPT |
| GET | `/sites`、`/sites/:id` | 地盤列表/详情（含约束字段） | `site:read` | DEPT |
| POST/PATCH | `/sites`、`/sites/:id` | 建档/编辑（大楼部、散喉部仅可改泵管/駁喉字段，4.5） | `site:update` | DEPT |
| GET/POST/DELETE | `/sites/:id/blacklist` | 機手黑名单维护（F-702/F-803） | `site:blacklist` | DEPT |

### 4.3 订单与确认（M2 / M3）

| 方法 | 路径 | 说明 | perm | scope |
|---|---|---|---|---|
| POST | `/orders/parse-message` | 粘贴群消息→结构化草稿（F-201，不落库，AC-01） | `order:create` | DEPT |
| GET | `/orders` | 列表；过滤 `status`、`workDate`、`customerId`、`siteId`、`urgent`、`dept` | `order:read` | DEPT_DOWNSTREAM |
| POST | `/orders` | 新建（含需求行数组；服务端做重复单检测 E-11） | `order:create` | DEPT |
| GET | `/orders/:id` | 详情（聚合需求行/派工/部门任务/施工單/审批）；**B-02：每类子集合按自身资源 scope 再过滤，逐层过 `field_policy`**（见 5.3④） | `order:read` | DEPT_DOWNSTREAM（子资源各自 scope） |
| PATCH | `/orders/:id` | 编辑（仅允许状态下的可编辑字段，5.7） | `order:update` | DEPT |
| POST | `/orders/:id/transitions` | **统一状态迁移入口**：`{action: "CONFIRM"\|"CANCEL"\|"RESCHEDULE"\|"ASSIGN_SUBMIT"\|"ASSIGN_RESUBMIT"\|..., reason, payload}`（T06/T07/T08/T09/**T17a**）；`ActionGuard` 校验订单归属与状态 | `order:transition:<action>` | DEPT |
| POST | `/orders/:id/confirm-call` | 登记电话确认（T06，通话时间/管工/结论） | `order:confirm` | DEPT |
| POST | `/orders/:id/cancel` | 取消（T07/T19，必填原因与取消方） | `order:cancel` | DEPT |
| POST | `/orders/:id/reschedule` | 改期（T08，留改期历史） | `order:update` | DEPT |
| GET | `/orders/:id/history` | 状态迁移 + 字段变更流水（AC-23） | `order:read` | DEPT_DOWNSTREAM |
| GET | `/orders/pending-confirm` | 待确认看板（F-302，按日期分组、超时高亮） | `order:read` | DEPT |

### 4.4 派工派车（M4 / M5 / M6 / M7）

| 方法 | 路径 | 说明 | perm | scope |
|---|---|---|---|---|
| GET | `/dispatch/operators/candidates?requirementId=` | 機手候选：硬约束过滤 + 评分排序 + 不可选原因（F-401） | `dispatch:read` | DEPT |
| GET | `/dispatch/pumps/candidates?requirementId=&start=&end=` | 泵車候选：逐项 V-01~V-06 结果（F-501，3.11） | `dispatch:read` | DEPT |
| POST | `/dispatch/assignments` | 保存派工（触发 BookingService + X-01~X-09 全部校验） | `dispatch:assign` | DEPT |
| PATCH | `/dispatch/assignments/:id` | 调整时段/换车/换人（F-409/F-505，重跑校验 + 留痕） | `dispatch:assign` | DEPT |
| DELETE | `/dispatch/assignments/:id` | 撤销派工（释放 booking，非物理删除） | `dispatch:assign` | DEPT |
| POST | `/dispatch/assignments/:id/hose-workers` | 散喉部填写实派駁喉工 | `hose:assign` | DEPT |
| GET | `/pumps`、`/pumps/:id` | 泵車台账（F-601/F-602） | `pump:read` | DEPT |
| POST/PATCH | `/pumps`、`/pumps/:id` | 建档/编辑（仓库维修部） | `pump:update` | DEPT |
| GET | `/pumps/availability?date=&modelId=` | 可用池（按日/型号汇总） | `pump:read` | DEPT |
| GET | `/pumps/:id/calendar?from=&to=` | 泵車日历（F-605） | `pump:read` | DEPT |
| POST | `/pumps/:id/status` | 状态变更（F-602，写 status_log） | `pump:status` | DEPT |
| POST | `/pumps/:id/maintenance-orders` | 开维修工单（F-603，联动状态 + booking） | `pump:maintenance` | DEPT |
| PATCH | `/maintenance-orders/:id` | 完工/取消（释放 booking） | `pump:maintenance` | DEPT |
| POST | `/pumps/:id/documents` | 上传驗機/保险（F-604） | `pump:update` | DEPT |
| GET | `/operators`、`/operators/:id` | 機手档案（敏感字段按 4.5 屏蔽） | `operator:read` | DEPT |
| POST/PATCH | `/operators`、`/operators/:id` | 建档/编辑 | `operator:update` | DEPT |
| POST | `/operators/:id/licenses`、`/operators/:id/absences` | 证件、休假 | `operator:update` | DEPT |
| GET | `/alerts/shortage?from=&to=` | 缺口清单（F-1701，3.12） | `alert:read` | ALL |

### 4.5 跨部门协同（M9）

| 方法 | 路径 | 说明 | perm | scope |
|---|---|---|---|---|
| GET | `/department-tasks` | 本部门任务列表（`status=PENDING` 即待确认） | `task:read` | DEPT |
| PATCH | `/department-tasks/:id` | 填安排（拖车车头/司机、泵管数量、実派人数） | `task:update` | DEPT |
| POST | `/department-tasks/:id/confirm` | 确认可执行（T12–T15，写 approval_task） | `task:approve` | DEPT |
| POST | `/department-tasks/:id/reject` | 驳回（T17，必填原因 + 建议调整，其他部门确认作废） | `task:approve` | DEPT |
| GET | `/board/orders` | 全流程看板（F-907，管理者/负责人） | `board:read` | DEPT_DOWNSTREAM |

### 4.6 施工單（M10）

| 方法 | 路径 | 说明 | perm | scope |
|---|---|---|---|---|
| GET | `/worksheets/my` | 機手本人待填/已填（移动端，F-1401） | `worksheet:read:self` | SELF |
| POST | `/worksheets` | 创建并提交（含材料行、照片、工时；幂等键 = 客户端 UUID，F-1404） | `worksheet:submit` | SELF |
| GET | `/worksheets/:id` | 详情（照片走预签名 URL） | `worksheet:read` | DEPT / SELF |
| PATCH | `/worksheets/:id` | 驳回后补录（仅 `REJECTED`/`IN_PROGRESS`） | `worksheet:update` | SELF/DEPT |
| POST | `/worksheets/:id/photos` | 登记已直传 S3 的文件（返回 `attachmentId`） | `worksheet:submit` | SELF |
| POST | `/worksheets/:id/submit` | 提交待审（S8→S9，AC-20） | `worksheet:submit` | SELF |
| POST | `/worksheets/:id/review` | Operation 负责人审核/驳回（T21/T22，AP-7） | `worksheet:approve` | DEPT |
| GET | `/worksheets?status=&from=&to=` | 待审列表（运营端） | `worksheet:read` | DEPT |
| POST | `/worksheets/:id/reopen` | 已审后重开（仅管理者，5.5） | `worksheet:reopen` | ALL |

### 4.7 报价 / 销售订单 / Invoice / 收款（M11 / M12 / M13）

| 方法 | 路径 | 说明 | perm | scope |
|---|---|---|---|---|
| POST | `/quotations` | 由已审施工單生成报价草稿（金额由 `evr-domain/pricing` 算，行级冻结 `rule_snapshot`，F-1101） | `quotation:create` | DEPT |
| PATCH | `/quotations/:id` | 改价/折扣（记录 `price_deviation_flag`；**已审后不可改，需驳回重开**） | `quotation:update` | DEPT |
| POST | `/quotations/:id/submit`、`/approve`、`/reject` | T23/T24/T25（AP-8）；**`ActionGuard`：调用者须为本单所属部门 `DEPT_HEAD` 且单据处于该节点**（B-03） | `quotation:approve` | DEPT + 归属 |
| GET | `/quotations/:id/pdf` | 报价单 PDF（F-1105） | `quotation:read` | DEPT |
| POST | `/finance-sales-orders` | 财务据已审报价开销售订单（F-1103，**拷贝报价行快照，不重算**） | `finso:create` | DEPT |
| POST | `/finance-sales-orders/:id/approve`、`/reject` | T27/T28（AP-9）；**`ActionGuard` 同上**（B-03） | `finso:approve` | DEPT + 归属 |
| POST | `/invoices` | 一键生成 Invoice 草稿（F-1201；**B-08：行级深拷贝 + 结构校验**，不再是"重算并要求相等"） | `invoice:create` | DEPT |
| GET | `/invoices/preview` | **开票前预览**：按当前规则重算的差异与提示（不阻断，B-08） | `invoice:create` | DEPT |
| POST | `/invoices/:id/signature` | 销售签名留底（T30，绑定 `invoice.version`） | `invoice:sign` | DEPT |
| POST | `/invoices/:id/approve` | 会计负责人审核并取号（T31，无签名则拒绝，AC-15）；**`ActionGuard`：`FIN` 部门 `DEPT_HEAD` + 单据状态 `PENDING_REVIEW`**（B-03） | `invoice:approve` | DEPT + 归属 |
| POST | `/invoices/:id/reject` | T32（同上归属校验） | `invoice:approve` | DEPT + 归属 |
| POST | `/invoices/:id/send` | 发送客户 + 生成对账单（F-1204，T33） | `invoice:send` | DEPT |
| GET | `/invoices`、`/invoices/:id`、`/invoices/:id/pdf` | 列表/详情/PDF | `invoice:read` | DEPT / **DEPT_CUSTOMER（销售，NI-14）** |
| POST | `/credit-notes` | 贷项通知单（F-1205） | `creditnote:create` | DEPT |
| POST | `/payments` | 登记收款（F-1301，`Idempotency-Key` 必填；`source=LOCAL` 时标注来源，D-05） | `payment:create` | DEPT |
| POST | `/payments/:id/allocations` | 核销到 Invoice（**B-09：锁 payment + invoice 行、累加汇总列、CHECK 兜底**） | `payment:allocate` | DEPT + 归属 |
| POST | `/payments/:id/qb-sync` | 手动触发 QuickBooks 同步（A-13；**B-10：失败可重触发，幂等键为业务号**） | `payment:sync` | DEPT |
| GET | `/reports/aging?asOf=` | 账龄报告 30/60/90+（F-1303，AC-17；读 `allocated_amount/credited_amount` 汇总列） | `report:read` | DEPT/ALL |
| GET | `/reports/customer-pl` | 客户收支与毛利（F-1304）；**M-03：原生 SQL 必须拼 `scopePredicate`** | `report:read` | DEPT |

### 4.8 审批 / 通知 / 报表 / 审计（M15 / M17 / M19 / M20）

| 方法 | 路径 | 说明 | perm | scope |
|---|---|---|---|---|
| GET | `/approvals/inbox` | 我的待审（F-1503，含超时标识；**只返回 `assignee_id = 本人` 或代理命中本人的任务**） | `approval:read` | SELF |
| POST | `/approvals/tasks/:id/approve` | 通过（含会签推进与状态迁移）；**B-03：`ActionGuard` 以 `(task.id, assignee_id=ctx.userId, status='PENDING')` 三元条件取任务，取不到即 403** | `approval:decide` | SELF |
| POST | `/approvals/tasks/:id/reject` | 驳回（白名单目标状态，5.5）；同上归属校验 | `approval:decide` | SELF |
| POST | `/approvals/instances/:id/resume` | **升级/超时后的唯一恢复入口**（R-1/R-3）：`ESCALATED→PENDING` + `EXPIRED`/失联任务重派 + `repair_count+1`；`/reassign` 为同义别名。仅 `DEPT_HEAD`(本部门)/`ADMIN`，必填 `reason` | `approval:resume` | DEPT/ALL |
| GET | `/approvals/:instanceId` | 审批详情（含历史与意见） | `approval:read` | SELF/DEPT |
| GET/PUT | `/approval-flows/:code` | 流程配置（F-1501，管理者） | `org:manage` | ALL |
| GET | `/notifications`、`POST /notifications/:id/read` | 站内信 | — | SELF |
| GET | `/reports/dashboard` | 运营看板（F-1901） | `report:read` | DEPT |
| GET | `/audit/logs`、`/audit/field-changes` | 审计查询（F-2001/F-2002） | `audit:read` | DEPT/ALL |
| POST | `/exports` | 导出（水印 + 留痕，P-07） | `<module>:export` | DEPT |
| GET | `/healthz`、`/readyz`、`/metrics` | 探针（内网） | — | — |

### 4.9 集成与文件

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/files/presign` | **B-11：仅接收 `{mime, size}`，`file_key` 由服务端生成；不接受客户端指定 owner/路径** |
| POST | `/files/:id/complete` | 校验 magic bytes + sha256，剥离 EXIF；此时 `owner_type` 仍为 NULL（未绑定） |
| POST | `/files/:id/bind` | 显式绑定（如订单附件）：校验 `uploaded_by=本人 AND owner_type IS NULL` 且对目标 owner 有写权限；绑定后不可改挂 |
| GET | `/files/:id/download` | 解析 owner → `assertInScope` → 5 分钟签名 URL（唯一下载入口） |
| POST | `/integrations/sap/customers/import` | SAP 客户 CSV 导入（dry-run / commit） |
| POST | `/integrations/quickbooks/sync` | 批量同步 Invoice/Payment（**B-10 幂等键=业务号；失败可重触发**） |
| GET | `/integrations/sync-logs` | 同步记录、尝试次数与下次重试时间 |
| POST | `/integrations/whatsapp/parse` | 群消息模板解析（可复用 `/orders/parse-message`） |

---

## 5. 权限与数据隔离落地（C1 / P-01~P-08）

### 5.1 双维度模型

```
能否调用接口  = 功能权限码（perm_code）存在
能看到哪些行  = 数据范围（scope）+ 资源类型（resource）解析出的 SQL 谓词
能看到哪些列  = 字段策略（field_policy）
```

**数据范围枚举**

| scope | 语义 | 典型角色 |
|---|---|---|
| `SELF_OPERATOR` | **機手维度**：本人作为 `assignment.operator_id`，或本人作为 `assignment_hose_worker.worker_operator_id`；需 `ctx.operatorId`，**无绑定即 403**（不降级） | 機手、駁喉工（P-06） |
| `SELF_CREATED` | **创建人维度**：`created_by = ctx.userId`（或本人经手的单据），**不依赖 `operatorId`** | 普通销售看自己创建的单、各部门 MEMBER 看自己录的单 |
| `DEPT` | 仅本部门（`dept_id` / `owner_dept_id` 命中） | 各部门普通用户 |
| `DEPT_DOWNSTREAM` | **已下发且涉及本部门任务**的订单（**纯任务驱动，不含本部门交项**，见 5.3 与 NB-01） | 拖车/大楼/散喉/仓库 |
| `DEPT_CUSTOMER` | 通过客户归属可达：**只用 `customer.dept_id = ctx.deptId`**（`customer` 表无 `sales_owner_dept_id` 列，NC-02 已按现有 schema 收敛，不新增列/迁移） | 销售看本客户发票/收款（NI-14） |
| `ALL` | 全流程 | 管理者、财务部分报表 |

> **NI-01 修正**：v1.2 只有单一 `SELF`，实现里一律走 `selfOrderWhere()`（必须 `operatorId`），导致"普通销售看自己单"直接 `403 SEC_NO_OPERATOR_BINDING`。v1.3 拆成两个值，**由 `role_permission.scope` 显式声明**，不再在代码里按资源猜；`SELF` 作为兼容别名仅保留在迁移期（映射到 `SELF_OPERATOR`），新配置一律写具体值。

### 5.2 权限码设计（节选）

| 资源 | 权限码 | 说明 |
|---|---|---|
| 订单 | `order:read` `order:create` `order:update` `order:confirm` `order:cancel` `order:transition:*` | `transition:*` 再按 action 细分，便于「销售不能确认订单」 |
| 派工 | `dispatch:read` `dispatch:assign` `dispatch:approve` | `approve` 仅 `DEPT_HEAD` |
| 泵車 | `pump:read` `pump:update` `pump:status` `pump:maintenance` | 状态变更与档案维护分离 |
| 施工單 | `worksheet:read` `worksheet:read:self` `worksheet:submit` `worksheet:approve` `worksheet:reopen` | `reopen` 仅管理者 |
| 财务 | `quotation:approve` `finso:create` `invoice:create` `invoice:sign` `invoice:approve` `invoice:send` `payment:create` `payment:allocate` | 财务 vs 会计岗位拆分（A-11）用权限码实现，不用部门拆分 |
| 审计 | `audit:read` | 管理者全量，部门负责人仅本部门且不可删改 |

### 5.3 强制点与实现

**① Guard 链（接口层，不可绕过）**

```java
@GetMapping("/{id}")
@RequirePermission(PermCode.ORDER_READ)
@DataScope(Resource.ORDER)            // 声明资源类型，由 DataScopeInterceptor 解析
public Result<OrderDetail> detail(@PathVariable String id) {
    return Result.ok(orderQueryService.detail(id, ScopeContextHolder.get()));  // Service 必须接收 scope
}
```

```java
// evr-common/scope/DataScopeInterceptor.java
// NC-08：① 片段只产出「占位符 + 参数 Map」，不再字符串拼接（杜绝注入）；
//        ② MappedStatement 是全局缓存对象，必须 clone 后再改写，否则并发下不同用户的 where 会串味。
@Component
@Intercepts({
    @Signature(type = Executor.class, method = "query",
        args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}),
    @Signature(type = Executor.class, method = "update",
        args = {MappedStatement.class, Object.class})                       // NC-09：写路径同样过拦截器
})
public class DataScopeInterceptor implements Interceptor {

    @Override
    public Object intercept(Invocation inv) throws Throwable {
        ScopeContext ctx = ScopeContextHolder.get();
        MappedStatement ms = (MappedStatement) inv.getArgs()[0];
        ScopeSpec spec = ScopeRegistry.of(ms.getId());
        if (spec == null) return inv.proceed();                  // 未登记的语句启动自检即失败

        // R-4：Executor.update 同时覆盖 INSERT/UPDATE/DELETE —— 只有 UPDATE/DELETE 才注入
        //       （给 INSERT 追加 WHERE 会直接语法错误，M1 一开工全站插入失败）
        SqlCommandType t = ms.getSqlCommandType();
        if (t == SqlCommandType.INSERT) return inv.proceed();
        if (t == SqlCommandType.SELECT) return inv.proceed();    // SELECT 走 query 分支（另一签名）
        if (t != SqlCommandType.UPDATE && t != SqlCommandType.DELETE) return inv.proceed();
        if (SqlRewriter.alreadyScoped(ms)) return inv.proceed();  // 已含 scopeFragment 的语句不重复注入

        ScopeFragment f = buildFragment(spec, ctx);              // {sql: "... #{scope.deptCode} ...", params: {...}}
        MappedStatement scoped = SqlRewriter.cloneWithWhere(ms, f);   // 不修改原 ms（线程安全）
        inv.getArgs()[0] = scoped;
        // 参数并入 parameterObject（Map 包装），随 SQL 一起绑定
        inv.getArgs()[1] = ParamMaps.merge(inv.getArgs()[1], f.params());
        return inv.proceed();
    }

    ScopeFragment buildFragment(ScopeSpec spec, ScopeContext ctx) {
        Resource r = spec.resource();
        String alias = Aliases.of(r);                            // NC-16：按资源取别名，越界即 1=0
        if (ctx.isFieldWorker()) return selfOperator(r, alias, ctx);

        return switch (ctx.scopeOf(r, spec.perm())) {
            case ALL -> ScopeFragment.TRUE;
            case SELF_OPERATOR -> selfOperator(r, alias, ctx);
            case SELF_CREATED  -> selfCreated(r, alias, ctx);
            case DEPT_CUSTOMER -> deptCustomer(r, alias, ctx);
            case DEPT_DOWNSTREAM -> downstream(r, alias, ctx);
            case DEPT -> dept(r, alias, ctx);
        };
    }

    /** SELF_OPERATOR（NC-02：施工單不能引用不存在的列，必须经 assignment 关联） */
    ScopeFragment selfOperator(Resource r, String a, ScopeContext ctx) {   // R-5：补 ctx 形参
        Map<String,Object> p = Map.of("opId", ctx.operatorId());   // 无绑定在此前已 403
        return switch (r) {
            case ORDER -> frag("EXISTS (SELECT 1 FROM assignment a WHERE a.order_id = " + a + ".id"
                    + " AND (a.operator_id = #{scope.opId} OR EXISTS ("
                    + "  SELECT 1 FROM assignment_hose_worker h WHERE h.assignment_id = a.id"
                    + "  AND h.worker_operator_id = #{scope.opId})))", p);
            // v1.3 曾写 w.submitted_by_operator_id —— worksheet 表没有该列（只有 submitted_by），运行期 42703
            // 同时补上 A-03 的駁喉工：他需要给"機手那张"施工單补工时，只按提交人过滤会看不到
            case WORKSHEET -> frag("EXISTS (SELECT 1 FROM assignment a WHERE a.id = " + a + ".assignment_id"
                    + " AND (a.operator_id = #{scope.opId} OR EXISTS ("
                    + "  SELECT 1 FROM assignment_hose_worker h WHERE h.assignment_id = a.id"
                    + "  AND h.worker_operator_id = #{scope.opId})))", p);
            case ATTACHMENT -> frag(a + ".uploaded_by = #{scope.userId}", Map.of("userId", ctx.userId()));
            default -> ScopeFragment.FALSE;                      // 未定义即拒绝，不猜
        };
    }

    /** SELF_CREATED（NC-02：四张表都有 created_by，去掉不存在的 x.created_by 别名写法） */
    ScopeFragment selfCreated(Resource r, String a, ScopeContext ctx) {
        return switch (r) {
            case ORDER, QUOTATION, FINANCE_SALES_ORDER, WORKSHEET, INVOICE, PAYMENT ->
                frag(a + ".created_by = #{scope.userId}", Map.of("userId", ctx.userId()));
            default -> ScopeFragment.FALSE;
        };
    }

    /** DEPT_CUSTOMER（NC-02：customer 表只有 dept_id，无 sales_owner_dept_id → 只用现有列，不新增迁移） */
    ScopeFragment deptCustomer(Resource r, String a, ScopeContext ctx) {
        Map<String,Object> p = Map.of("dept", ctx.deptId());
        return switch (r) {
            case INVOICE -> frag("EXISTS (SELECT 1 FROM rental_order o2"
                    + " JOIN customer c ON c.id = o2.customer_id"
                    + " WHERE o2.id = " + a + ".order_id AND c.dept_id = #{scope.dept})", p);
            case PAYMENT -> frag("EXISTS (SELECT 1 FROM customer c"
                    + " WHERE c.id = " + a + ".customer_id AND c.dept_id = #{scope.dept})", p);
            default -> ScopeFragment.FALSE;
        };
    }

    /** DEPT_DOWNSTREAM（NB-01 保持：纯任务驱动，无 dept 交项；NC-16：非订单资源直接拒绝） */
    ScopeFragment downstream(Resource r, String a, ScopeContext ctx) {
        if (r != Resource.ORDER) return ScopeFragment.FALSE;
        return frag("EXISTS (SELECT 1 FROM department_task t WHERE t.order_id = " + a + ".id"
             + " AND t.dept_code = #{scope.dept}"
             + " AND t.status IN ('PENDING','CONFIRMED','REJECTED'))"
             + " AND " + a + ".status IN ('DISPATCHED','READY','IN_PROGRESS','WS_SUBMITTED',"
             + " 'WS_APPROVED','QUOTE_DONE','SO_DONE','INVOICE_ISSUED','AR_SENT',"
             + " 'PARTIAL_PAID','CLOSED','TERMINATED','ON_HOLD')",
             Map.of("dept", ctx.deptCode()));
    }
}
```

> **NC-02 的根治手段（不只是改这两处）**：`SchemaGuard` 启动时扫描 `ScopeRegistry` 登记的全部片段，用 `information_schema.columns` 校验**每个片段引用的「表.列」真实存在**（片段以 `ScopeFragment.declaredRefs()` 显式声明 `[("worksheet","assignment_id"), ("assignment","operator_id"), …]`），任一不存在即启动失败。这样"文档写了、代码引用、库里没有"的漂移在**启动**就暴露，而不是等到機手打开 `/m/tasks` 报 `42703`。

- **仓储层兜底**：`ScopedRepository` 的所有查询方法先取 `ScopeContext`，由 `DataScopeInterceptor` 注入谓词；**`Mapper` 不允许被 Controller/Service 直接注入**（ArchUnit 规则：`..api..` 与 `..service..` 不得依赖 `..mapper..`），从依赖关系上杜绝绕过。
- **详情接口二次校验**：`assertInScope(entity, ctx)` 先按 scope 判断，失败抛 `403 SEC_SCOPE_DENIED`，**不返回任何业务字段**（AC-18）。
- **越权审计**：403 同时写 `audit_log(result='DENIED')`（P-08）。
- **原生 SQL（M-03）**：候选、缺口、账龄、客户毛利等复杂查询写在 `resources/mapper/*.xml`，语句内必须包含 `<include refid="scopeFragment"/>`；启动自检扫描 XML，缺该 include 的语句注册失败；报表单测断言跨部门返回 0 行。
- **防退化测试**：单测扫描所有 Controller 方法，缺失 `@RequirePermission` 或 `@DataScope` 即失败；另有一条矩阵用例覆盖 **8 角色 × 4 范围 × 5 资源（ORDER/WORKSHEET/INVOICE/PAYMENT/ATTACHMENT）**，并对"跨部门详情 403 且响应体无业务字段"逐项断言（评审复审核查项 2）。

**② 字段级屏蔽（4.5）**

| 字段 | 策略 | 实现 |
|---|---|---|
| `customer.agreement_price` / `discount` | 普通销售只看折后价 | `FieldMaskInterceptor` 依 `field_policy` 将原字段置 `null` 并加 `_masked: ["agreement_price"]` |
| `pump.rent_cost` / `maintenance.cost` | 仅财务、管理者 | 同上；导出时同样生效 |
| `operator.id_card_no` / `home_address` | 仅 Operation、管理者 | 信封加密存储 + 出参脱敏（`A123****`） |
| `invoice.amount` 明细 | 非财务角色只读总数 | 按角色返回不同 DTO 变体 |

**③ 导出管控（P-07 / F-2003）**：导出统一走 `POST /exports`，写入 `export_log`，PDF/Excel 页脚加水印「导出人 + 时间 + 用途」；跨部门导出仅 `DEPT_HEAD` 与 `ADMIN`。**M-01：异步导出任务持久化 `{userId, permCode, scopeSnapshot, normalizedFilters, watermark}`，worker 用同一 `ScopedRepository` 重建查询；`filters` 过字段/类型白名单。**

**④ 移动端轻账号（P-06 / A-01）**：`level=MEMBER`、`dept=OPS`、角色 `FIELD_WORKER`，权限仅 `worksheet:submit` `worksheet:read:self` `order:read:self`；`scope=SELF`，谓词按 **`ctx.operatorId`**（来自 `app_user.operator_id`）过滤，见上文 `selfOrderWhere()`。**`operator_id` 为空时任何移动端业务接口直接 403，不降级为部门范围。**

**⑤ 详情聚合的子资源过滤（B-02 第 3 点）**

`GET /orders/:id` 返回的需求行/派工/部门任务/施工單/审批，**每一类都独立过自己的 scope 与 `field_policy`**，不允许继承父级的宽范围：

| 子集合 | 过滤条件 | 说明 |
|---|---|---|
| `requirements` | 随父订单（订单可见即可见） | 无独立部门字段 |
| `assignments` | `DEPT`→订单范围；`SELF`→`operatorId`/`workerOperatorId` 命中 | 機手只看自己被派的那条 |
| `departmentTasks` | `owner_dept_id = ctx.deptId`，非本部门任务**返回 `{id, deptCode, status}` 摘要**（不含 payload 与人员信息） | 跨部门协作需要"知道有任务"，但不需要看细节 |
| `worksheets` | `worksheet.dept_id/owner_dept_id` 命中 或 `SELF` 命中機手 | 施工單照片同样过 `field_policy` |
| `approvals` | 仅返回 `assignee_id = ctx.userId` 的任务详情；其余仅返回 `{nodeCode, status}` | 防止看到他人审批意见 |
| `attachments` | 按 `owner_type/owner_id` 递归解析后 `assertInScope` | B-11 |

> 实现方式：`OrderDetailAssembler` 对每个子集合调用 `scopedRepository.find(childResource, orderId, ctx)`，由拦截器按子资源各自的 `ScopeSpec` 注入谓词；单测断言"任一子集合 SQL 必须命中 `ScopeSpec` 登记表"（缺则测试失败）。

**⑥ 写路径的 scope 强制（NC-09）**

v1.3 的拦截器只挂 `query`，`insert/update/delete` 完全不经 scope —— `PUT /orders/{id}` 里一句 `updateById` 就能改他人订单，安全性靠"先 scoped 查再改"这一**未成文约定**。v1.4 补三道结构性约束：

| 层 | 做法 | 失败表现 |
|---|---|---|
| 拦截器 | `@Signature(method="update")` 同样注入 scope 片段（见上），`UPDATE ... WHERE` 自动带范围条件 | 不在范围内的行**更新 0 行** |
| `ScopedRepository` | `update/delete` 包装：执行后断言 `affected == 1`，否则抛 `403 SEC_SCOPE_DENIED` 并写 `audit_log(result='DENIED')` | 明确 403，不再是"静默 0 行" |
| CI（ArchUnit） | 禁止 `..service..`/`..api..` 直接调用 `BaseMapper.updateById/deleteById`（只允许 `ScopedRepository`）；同时禁止手写 XML 的 `<update>` 不带 `scopeFragment` | 构建失败 |

> 三者的组合语义：**越权写在 SQL 层就改不到行**（第 1 道），**改不到时给出明确错误而非静默**（第 2 道），**没人能绕过仓库层**（第 3 道）。

### 5.4 动作型接口的归属校验（B-03）

**问题**：v1.0 的 `/approvals/tasks/:id/approve`、`/invoices/:id/approve`、`/quotations/:id/approve` 等接口只声明了 `scope`，实现里"按 id 取对象 → 执行动作"，**没有校验调用者是不是该任务的归属人或该部门负责人**。UUID 虽难猜，但 taskId 会随通知、`related_id`、待办列表下发，构成 IDOR 面；普通成员可代行负责人审核，且审计记在"负责人"名下。

**做法：`ActionGuard`（守卫 + 服务层双检）**

```java
// ② ActionAspect：归属判定只在这里写一次，Service 复用同一个 Predicate（NI-02）
//    v1.2 的 Guard 允许 ADMIN、Service 却写死 assigneeId=ctx.userId → 代审被二次校验挡死
@Around("@annotation(action)")
public Object resolve(ProceedingJoinPoint pjp, Action action) throws Throwable {
    ScopeContext ctx = ScopeContextHolder.get();
    String id = (String) pjp.getArgs()[0];
    switch (action.kind()) {
        case APPROVAL_TASK -> {
            String where = OwnershipPredicates.task(id, ctx);   // 唯一口径，见下
            ApprovalTask t = taskMapper.selectOwned(where);
            if (t == null) throw new BizException(ErrorCode.SEC_TASK_NOT_ASSIGNED);
            if (t.getAssigneeId().equals(ctx.userId())) {
                // 正常审批
            } else if (ctx.isAdmin() || t.getOriginalAssigneeId().equals(ctx.userId())) {
                // 代审：必须是 ADMIN，或本人是"被代理的原审批人"
                if (StringUtils.isBlank(actionProxyReason(pjp)))              // 必填
                    throw new BizException(ErrorCode.BIZ_422_PROXY_REASON_REQUIRED);
                AuditContext.markProxy(ctx, t.getAssigneeId());               // actor_id=真实操作者
            } else {
                throw new BizException(ErrorCode.SEC_TASK_NOT_ASSIGNED);
            }
            return pjp.proceed();
        }
        case INVOICE, QUOTATION, FINANCE_SALES_ORDER -> {
            Object doc = actionScopedRepo.findFirst(id, action.requiredStatus());
            if (doc == null) throw new BizException(ErrorCode.SEC_SCOPE_DENIED);
            if (!(ctx.isAdmin() || (ctx.isDeptHead() && ctx.deptId().equals(ownerDeptOf(doc)))))
                throw new BizException(ErrorCode.SEC_NOT_DEPT_HEAD);
            return pjp.proceed();
        }
        default -> { return pjp.proceed(); }
    }
}

// OwnershipPredicates —— Guard 与 Service 共用，杜绝"两套口径"（NI-02 根因）
public static String task(String taskId, ScopeContext ctx) {
    return "id = '" + taskId + "' AND status = 'PENDING' AND ("
         + "assignee_id = '" + ctx.userId() + "'"
         + " OR original_assignee_id = '" + ctx.userId() + "'"
         + (ctx.isAdmin() ? " OR 1=1" : "") + ")";
}
```

**四条规则**

| # | 规则 |
|---|---|
| 1 | 动作路由**必须**带 `@Action`；缺注解的 `POST/PATCH/DELETE .../:id/...` 由启动自检拒绝启动（与 `@RequirePermission` 同等级） |
| 2 | 取对象一律带**归属 + 状态双条件**（`findFirst` + `where` 含 `assigneeId/ownerDeptId/status`），禁止 `findUniqueOrThrow({id})` 后再判断 |
| 3 | 代审：仅 `level=ADMIN`，必须传 `proxyReason`，写 `is_proxy=true` + `original_assignee_id`（＝原任务归属人），并在 `audit_log.extra` 记代理原因；`DEPT_HEAD` 不得代审其他部门 |
| 4 | 审计记录 `actor_id` 恒为**真实操作者**，`approval_task.assignee_id` 保留归属人；报表统计"审批人"时以 `actor_id` 为准，避免代审污染绩效数据 |

**自动化防御**：单测遍历路由表，对每个 `:id` 动作路由用「非归属人 / 跨部门 / 低层级」三种身份调用，断言 403；新增路由未纳入遍历则测试失败（评审复审核查项 3）。

---

## 6. 审批状态机与并行会签

### 6.1 状态机的实现形态

**不在代码里写 `if/else` 拼状态**，而是：

1. **声明式迁移表**（`order/order-fsm.def.ts`，与需求 5.3 的 T01–T40 一一对应）：

```ts
export const ORDER_FSM: TransitionDef[] = [
  { action: 'CONFIRM_CALL', from: ['S3'], to: 'S4', guard: ['CALL_INFO_REQUIRED'],
    perm: 'order:confirm', effects: ['NOTIFY:SALES,TOW', 'EVENT:OrderConfirmed'] },
  { action: 'CANCEL', from: ['S1','S3','S4','S5','S6','S7'], to: 'X1',
    guard: ['CANCEL_REASON_REQUIRED'], perm: 'order:cancel',
    effects: ['RELEASE_BOOKINGS','CLOSE_DEPT_TASKS','VOID_APPROVALS','NOTIFY:ALL'] },
  { action: 'ASSIGN_SUBMIT', from: ['S4'], to: 'S5',
    guard: ['HARD_CONSTRAINTS_PASS', 'ALL_REQUIREMENTS_ASSIGNED'],   // DC-08
    perm: 'dispatch:assign', effects: ['OPEN_APPROVAL:AP-2'] },
  // B-04 新增：四部门驳回后订单停在 S5，而 AP-2 实例已关闭 → 无出边即死锁。
  // 对应需求新增迁移 T17a「派工重提」（保留原订单号，开启新一轮会签）。
  { action: 'ASSIGN_RESUBMIT', from: ['S5'], to: 'S5',
    guard: ['HARD_CONSTRAINTS_PASS', 'ALL_REQUIREMENTS_ASSIGNED', 'ASSIGNMENT_CHANGED_SINCE_REJECT'],
    perm: 'dispatch:assign',
    effects: ['VOID_APPROVALS:AP-2', 'REBUILD_DEPT_TASKS_UPSERT', 'OPEN_COUNTERSIGN:AP-3~6',
              'BUMP_ROUND', 'NOTIFY:DEPTS'] },
  { action: 'DISPATCH_REJECTED', from: ['S6'], to: 'S5', guard: ['REJECT_REASON_REQUIRED'],
    perm: 'task:approve', effects: ['VOID_DEPT_TASKS', 'NOTIFY:OPS'] },
  { action: 'DEPT_CONFIRM_ALL', from: ['S6'], to: 'S7',
    guard: ['ALL_DEPT_TASKS_CONFIRMED'],                              // DC-08
    perm: 'system', effects: ['NOTIFY:ALL'] },
  { action: 'WS_SUBMIT', from: ['S8'], to: 'S9',
    guard: ['ALL_REQUIREMENTS_DONE', 'WORKSHEET_REQUIRED_FIELDS'],    // DC-08
    perm: 'worksheet:submit', effects: ['NOTIFY:OPS'] },
  ...
];
```

> **DC-08 三个守卫（整单聚合推进）**
> | 守卫 | 语义 | 用在 |
> |---|---|---|
> | `ALL_REQUIREMENTS_ASSIGNED` | 全部非 `CANCELLED` 需求行均已完成派工（行状态 `ASSIGNED`） | T09 / T17a（S4→S5、S5→S5） |
> | `ALL_DEPT_TASKS_CONFIRMED` | 四个部门任务均 `CONFIRMED`（依 `expected_task_count`） | T16（S6→S7） |
> | `ALL_REQUIREMENTS_DONE` | 全部非取消行均有已提交施工單 | T20（S8→S9） |
>
> 行级 4 态（`PENDING/ASSIGNED/DONE/CANCELLED`）只做可见性与守卫依据，**不复制 18 态**；若全部行取消，守卫触发订单自动转 `X1`。

> **B-04 三点说明**
> 1. `ASSIGN_RESUBMIT` 是 **S5→S5 的自环**，语义是"同一轮失败后重新提交"，不改变状态码但会 `BUMP_ROUND`（`approval_instance.round_no+1`）、`reroute_count+1`，并重建四部门任务与会签实例。业务上等价于需求 T11/T17 之后 Operation 再次提交。
> 2. **需求侧已同步**：`requirements.md` **v1.2 已包含 T17a**（§5.3 迁移表）与 §5.2 流转图的 `S5 --> S5 : 派工重提`，与本节 `ASSIGN_RESUBMIT` 编号一一对应，不存在漂移（v1.4 的"需在需求侧增加"已过时，NC-14 修正）。
> 3. **可达性门禁**（评审复审核查项 3）：CI 跑穷举测试——对每个非终态断言 `ORDER_FSM.filter(t => t.from.includes(state)).length >= 1`；同时断言 T01–T40（含 T17a）每个编号都能在 `ORDER_FSM` 找到对应 `action`，缺失即失败。

2. **迁移执行器**（唯一写状态的地方）：

```java
// evr-domain/order/OrderFsm.java —— 唯一写状态的地方
@Transactional
public TransitionResult transition(String orderId, String action, ScopeContext ctx, Map<String,Object> payload) {
    TransitionDef def = registry.require(action);
    // ① 乐观锁 + 状态前置条件：一条 SQL 完成"检查-更新"，竞态安全
    int rows = orderMapper.compareAndSetStatus(orderId, def.from(), def.to(), (Integer) payload.get("version"));
    if (rows == 0) throw new BizException(ErrorCode.BIZ_409_STATE_CONFLICT);   // 已被他人推进
    // ② 守卫（读同一事务快照）：硬约束、必填、审批完成度
    guardChain.run(def.guards(), orderId, ctx, payload);
    // ③ 审计流水 + Outbox 事件（外部动作全部异步）
    transitionMapper.insert(TransitionRow.of(orderId, def, ctx, payload));
    def.effects().forEach(e -> outbox.append(orderId, e, payload));
    return TransitionResult.of(def.to());
}
```

3. **守卫即需求的硬约束**：`HARD_CONSTRAINTS_PASS` 复用 `dispatch/conflict.ts`（与保存派工同一份实现，避免两处口径不一致）；`ALL_DEPT_TASKS_CONFIRMED` 直接查 `department_task` 四个 `dept_code` 均 `CONFIRMED`（AC-10）。

4. **副作用只发事件**：`outbox_event` 由 worker 消费，负责通知、缺口重算、QuickBooks 同步。保证「状态已改但通知丢失」不会发生（at-least-once + 消费幂等）。

### 6.2 并行会签（AP-3~AP-6，T12–T17）

```
S5 ASSIGNED ──(AP-2 通过)──▶ S6 DISPATCHED
                               │ 创建 1 个 COUNTERSIGN 实例 + 4 条 task（TOW/BLD/HOSE/WH）
                               ├─ 拖车 通过 → task=APPROVED，实例仍 PENDING
                               ├─ 大楼 通过 → task=APPROVED
                               ├─ 散喉 驳回 → task=REJECTED，其余 3 条 VOIDED，
                               │             实例=REJECTED，订单回 S5，通知 Operation
                               └─ 四部门全 APPROVED → 实例=APPROVED → 自动 S7 READY
```

**推进算法（`countersign.service.ts`）**

```java
// evr-domain/workflow/CountersignService.java（v1.3 重写：NB-02 拆事务 + NB-04 全量作废）
@Service
public class CountersignService {

    /** 主事务：只做"本任务落 APPROVED + 计数 + 推进"，绝不在此事务里写 ESCALATED */
    @Transactional
    public DecideResult decide(String taskId, Decision decision, String note, ScopeContext ctx) {
        ApprovalTask task = taskMapper.selectOwned(OwnershipPredicates.task(taskId, ctx));   // NI-02 同一口径
        if (task == null) throw new BizException(ErrorCode.SEC_TASK_NOT_ASSIGNED);
        ApprovalInstance inst = instanceMapper.selectForUpdate(task.getInstanceId());        // 串行化同一实例
        // NC-01：只有 PENDING 可推进；ESCALATED 必须显式恢复（resumeFromEscalated），
        //   否则会绕过"缺签"直接通过。恢复后实例回到 PENDING，本方法自然允许继续审批。
        if ("ESCALATED".equals(inst.getStatus()))
            throw new BizException(ErrorCode.BIZ_409_INSTANCE_ESCALATED,
                "该会签已升级管理者，请先由管理者执行恢复（resume）后再审批");
        if (!"PENDING".equals(inst.getStatus()))
            throw new BizException(ErrorCode.BIZ_409_INSTANCE_CLOSED);
        if (taskMapper.decideIfPending(taskId, decision, note, ctx, AuditContext.actorId()) == 0)
            throw new BizException(ErrorCode.BIZ_409_TASK_ALREADY_DECIDED);

        if (decision == Decision.REJECTED) {
            // NB-04 + NC-05：只作废 PENDING 的 approval_task，保留 APPROVED 的审批事实
            //   v1.3 的 voidAllOf 把"某部门曾批准"也抹掉了，与 department_task 保留 VOIDED 的口径不一致
            taskMapper.voidPendingOf(inst.getId());          // APPROVED/REJECTED 原样保留
            // department_task 仍全量作废（它是执行记录，不是审批事实）

            departmentTaskMapper.voidAllOf(inst.getOrderId(), VoidReason.COUNTERSIGN_REJECTED);
            instanceMapper.close(inst.getId(), "REJECTED");
            orderFsm.transition(inst.getOrderId(), "DISPATCH_REJECTED", ctx, Map.of("reason", note));
            return DecideResult.rejected(inst.getId());
        }

        Counts c = taskMapper.countByInstance(inst.getId());          // approved / alive（含 EXPIRED 不计）
        if (c.approved() == inst.getExpectedTaskCount()) {
            instanceMapper.close(inst.getId(), "APPROVED");
            orderFsm.transition(inst.getOrderId(), "DEPT_CONFIRM_ALL", ctx, Map.of());
            return DecideResult.approved(inst.getId());
        }
        if (c.alive() < inst.getExpectedTaskCount()) {
            // NB-02：不在本事务写 ESCALATED —— 提交本事务（保住本次审批），由下面独立的
            //        REQUIRES_NEW 事务落 ESCALATED + 告警；两者不可能同时丢失
            return DecideResult.needsEscalation(inst.getId(), c);
        }
        return DecideResult.waiting(inst.getId(), c);
    }

    /** 独立事务：ESCALATED + 告警 + 通知；即便本方法失败也不影响已提交的审批 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markEscalated(String instanceId, Counts c) {
        instanceMapper.close(instanceId, "ESCALATED");
        alertService.raise("CONSIGN_INCOMPLETE", instanceId,
            Map.of("approved", c.approved(), "alive", c.alive(),
                   "expired", c.expired(), "expected", c.expected()));
        notifyService.toDeptHeadsAndAdmin(instanceId, "COUNTERSIGN_ESCALATED");
        outbox.append("approval_instance", instanceId, "CONSIGN_ESCALATED", Map.of("reason", "INCOMPLETE"));
    }

    /**
     * NC-01：升级后的恢复路径 —— ESCALATED → PENDING，并把 EXPIRED 任务重派给现职审批人。
     * v1.3 只把 EXPIRED 任务重置为 PENDING，却没把实例从 ESCALATED 拉回，
     * 导致"升级即永久卡死"（decide 对非 PENDING 实例一律 409），C4 的兜底实际不可用。
     */
    @Transactional
    public ResumeResult resumeFromEscalated(String instanceId, String reason, ScopeContext ctx) {
        ApprovalInstance inst = instanceMapper.selectForUpdate(instanceId);
        if (!"ESCALATED".equals(inst.getStatus()))
            throw new BizException(ErrorCode.BIZ_409_INSTANCE_NOT_ESCALATED);   // 只处理升级态

        // ① 实例回到 PENDING（round_no 不变：仍是同一轮的修复，不是新一轮会签）
        int n;
        try {
            n = instanceMapper.reopen(instanceId);                 // ESCALATED→PENDING，WHERE status='ESCALATED'
        } catch (DuplicateKeyException e) {                        // 23505 → 该对象已有另一条在途实例
            // R-2：并发下可能已有别人新建的 PENDING 实例，语义是"已有人在推进"，不是系统错误
            throw new BizException(ErrorCode.BIZ_409_INSTANCE_ALREADY_OPEN,
                "该审批对象已有在途实例（可能由他人重建），请刷新后在同一实例上继续");
        }
        if (n == 0) throw new BizException(ErrorCode.BIZ_409_STATE_CONFLICT);

        // ② EXPIRED / 无审批人的任务重派给"当前在岗"的部门负责人（含代理与兜底人）
        List<ApprovalTask> stale = taskMapper.findExpiredOrOrphan(instanceId);   // status='EXPIRED' OR assignee 失效
        for (ApprovalTask t : stale) {
            String newAssignee = approverResolver.resolveDeptHead(t.getDeptCode(), inst.getObjectId());
            taskMapper.reassign(t.getId(), newAssignee,
                    t.getAssigneeId(),                 // 记入 original_assignee_id，保留"曾派给谁"
                    reason, DecideSource.RESUME);
            auditWriter.write("APPROVAL_TASK_REASSIGNED", instanceId, t.getId(), reason);
        }
        // ③ 仍在 PENDING 的正常任务不动（他们的票继续有效）
        instanceMapper.bumpRepairCount(instanceId);
        return new ResumeResult(instanceId, stale.size(), "PENDING");
    }
}
```

```java
// 控制器：主事务成功提交后，再开新事务；错误码明确告诉审批人"你的审批已生效，实例被升级"
@PostMapping("/tasks/{id}/approve")
public Result<InstanceView> approve(@PathVariable String id, @RequestBody ApproveReq req) {
    DecideResult r = countersignService.decide(id, Decision.APPROVED, req.getNote(), ctx());
    if (r.needsEscalation()) {
        countersignService.markEscalated(r.instanceId(), r.counts());   // REQUIRES_NEW
        throw new BizException(ErrorCode.BIZ_409_COUNTERSIGN_ESCALATED,
            "您的审批已记录；该会签缺少 N 个部门任务，已升级管理者处理");   // 409 + 明确文案
    }
    return Result.ok(instanceQuery.view(r.instanceId()));
}
```

**建实例时固化应有数**

```java
// NC-04：拆成"会签"与"单审"两类入口，所有维度一律取自 command
//   v1.3 的通用 open() 硬编码 flowCode='ORDER_DISPATCH'/nodeCode='AP-3~6'/expected=4，
//   与 findOpen(cmd…) 的查重键不一致，且对单审批人节点（AP-2/AP-7/AP-10）永远凑不满 4 → 永不关闭
@Service
public class ApprovalInstanceService {

    /**
     * 会签入口（AP-3~AP-6 四部门并行）
     * R-6：应有票数 = 部门数（一部门一条 approval_task）。department_task 是"执行记录"，
     *      大楼部的 install+remove 两条不算票数（NI-12 定稿口径），两者不可混算。
     */
    @Transactional
    public ApprovalInstance openCountersign(OpenCommand cmd) {
        int expected = cmd.depts().size();              // ← 与下面 for 循环建 task 的次数**同源**
        return open(cmd, expected, TaskPlan.perDept(cmd.depts()));
    }

    /**
     * 单审入口（AP-1、AP-2、AP-7~AP-11）
     * R-7：审批人按 node 的 role 解析，**不依赖 depts**（单审节点 depts 为空，
     *      若沿用"按部门建 task"会一条都不建 → 该节点永远凑不满 expected → AP-7/AP-10 永不关闭）
     */
    @Transactional
    public ApprovalInstance openSequential(OpenCommand cmd) {
        String assignee = approverResolver.resolve(cmd.role(), cmd.deptCode(), cmd.objectId());
        if (assignee == null) throw new BizException(ErrorCode.BIZ_422_NO_APPROVER_RESOLVED,
                "节点 " + cmd.nodeCode() + " 未解析到审批人（role=" + cmd.role() + "）");
        return open(cmd, 1, TaskPlan.single(cmd.deptCode(), assignee, cmd.role()));
    }

    /** 建实例 + 建任务：expectedTaskCount 与 plan 的条目数必须相等（构造期断言，R-6） */
    private ApprovalInstance open(OpenCommand cmd, int expectedTaskCount, TaskPlan plan) {
        if (plan.size() != expectedTaskCount)
            throw new IllegalStateException("expectedTaskCount 与实建任务数不一致: "
                    + expectedTaskCount + " vs " + plan.size());      // 编译期口径，运行期兜底
        // ① 唯一键与查重键必须同源：全部取自 cmd，不写死任何常量
        // R-2：在途 = PENDING ∪ ESCALATED。只看 PENDING 会在升级期间重复建实例，
        //      随后 resume() 的 reopen 必撞 uq_instance_open 的 23505
        Optional<ApprovalInstance> open = instanceMapper.findInFlight(
                cmd.objectType(), cmd.objectId(), cmd.flowCode(), cmd.nodeCode());
        if (open.isPresent()) return open.get();

        ApprovalInstance inst = ApprovalInstance.builder()
            .objectType(cmd.objectType()).objectId(cmd.objectId())   // NB-05 唯一维度
            .orderId(cmd.orderId())                                  // 仅查询冗余
            .flowCode(cmd.flowCode())                                // ← 取自 cmd
            .flowVersion(cmd.flowVersion())
            .nodeCode(cmd.nodeCode())                                // ← 取自 cmd
            .mode(cmd.mode()).quorum(cmd.quorum())
            .expectedTaskCount(expectedTaskCount)                    // ← 由 nodes 推导（NI-12）
            .roundNo(instanceMapper.maxRound(cmd.orderId(), cmd.flowCode(), cmd.nodeCode()) + 1)
            .status("PENDING").build();
        instanceMapper.insert(inst);

        // R-6 / R-7：一律按 plan 建 approval_task（会签＝每部门 1 条；单审＝1 条按 role 解析）
        for (TaskPlan.Item it : plan.items()) {
            createApprovalTaskInSameTx(inst, it.deptCode(), it.assigneeId(), it.role(),
                                       it.assigneeId());               // assignee 与 original 初始相同
        }
        // department_task 只是执行记录：会签节点四部门各建一条，可多于 approval_task 条数
        if (plan.isCountersign()) {
            for (String dept : cmd.depts()) {
                departmentTaskMapper.reviveOrInsert(cmd.orderId(), dept, cmd.assignmentId(), cmd.taskType());
            }
        }
        return inst;
    }
}
```

```sql
-- 幂等 upsert 依据：唯一键允许把 VOIDED 行"复活"，因此索引全量、不加 status 过滤
-- NC-07：assignment_id 可空（订单级任务），NULL 在唯一索引中互不相等 → 必须用 COALESCE 哨兵
-- NC-06：全库只此一份定义，3.5 表内的重复描述已删除
CREATE UNIQUE INDEX uq_dept_task_natural
  ON department_task (
        order_id, dept_code, task_type,
        COALESCE(assignment_id, '00000000-0000-0000-0000-000000000000'::uuid));

UPDATE department_task
   SET status='PENDING', confirmed_by=NULL, confirmed_at=NULL, reject_reason=NULL,
       round_no = round_no + 1, revived_at = now()
 WHERE order_id=$1 AND dept_code=$2 AND task_type=$3
   AND COALESCE(assignment_id, '00000000-0000-0000-0000-000000000000'::uuid)
     = COALESCE($4::uuid, '00000000-0000-0000-0000-000000000000'::uuid)
   AND status IN ('VOIDED','CANCELLED');        -- 复用旧行
-- 0 行受影响则 INSERT 新行
```

**关键保证**

| 问题 | 处理 |
|---|---|
| 两个部门同时点通过 | 实例行 `SELECT ... FOR UPDATE` 串行推进；`updateMany where status='PENDING'` 保证同一任务只生效一次；计数在同一把锁内读取，不会出现"各自看到对方 PENDING"的僵局 |
| 一部门通过、另一部门驳回同时发生 | 事务内先看实例状态；已 `REJECTED` 则本任务记为 `VOIDED` 并提示「已整体退回」 |
| **有任务被作废但未重建（B-05）** | `alive < expected_task_count` → 实例 **不允许** APPROVED，转 `ESCALATED` 并告警管理者；宁可卡住也不漏签 |
| **升级后恢复（NC-01）** | `resumeFromEscalated()`：`ESCALATED→PENDING` + `EXPIRED`/失联任务重派（保留 `original_assignee_id`）+ `repair_count+1`；恢复后 `decide()` 重新可用；`reassign` 复用同一方法 |
| **重复建实例（M-10）** | `uq_instance_open` 部分唯一索引 + 幂等键；重复提交返回既有实例 |
| 审批人不是归属人（B-03） | `ActionGuard` + 服务层双检 `assigneeId = ctx.userId`；管理者代审需 `level=ADMIN` + `proxyReason`，写 `original_assignee_id` |
| 负责人休假 | `approval_delegate` 命中则改派 `assignee_id`，保留 `original_assignee_id` |
| 部门负责人缺失 | 兜底：升级至管理者（`escalate` 规则，F-1504）；SLA 用 **DB 扫描**（`sla_due_at < now() AND notified_at IS NULL`）而非仅靠 Redis 延时任务（M-21） |
| 驳回后重走 | 新 `round_no = round_no + 1`，创建新实例；旧实例保留供审计；`order.reroute_count += 1`，≥3 标红（5.5） |
| 驳回目标状态 | 白名单校验（5.5 的「可退回目标」），非法目标直接拒绝，杜绝任意跳状态 |

### 6.3 串签节点（AP-1、AP-2、AP-7~AP-11）

单节点单审批人：`approval_instance(mode='SEQUENTIAL', quorum='ALL')` + 1 条 task。通过即 `instance=APPROVED` 并推进状态；驳回按白名单回退。

- AP-10 额外守卫：`EXISTS invoice_signature WHERE invoice_id=? AND invoice_version=invoice.version`（AC-15）。
- AP-9 额外守卫：销售订单金额 = 报价金额（**结构一致性**：行集合一致、行内 `qty × unit_price_snapshot − discount = amount`、`Σ amount − 单头折扣 = total`；**不做规则重算**，B-08）。
- AP-11 额外守卫：`payment.amount − allocated_amount ≥ 0`、`invoice.total − allocated_amount − credited_amount ≥ 0`，且 `payment.status<>'REVERSED'`；核销动作本身已在事务内 `FOR UPDATE` 锁两行（B-09），审批只复核汇总列与流水的一致性。

### 6.4 状态机可达性与重提路径（B-04 收口）

| 检查 | 内容 | 门禁 |
|---|---|---|
| 每个非终态有出边 | `S1…S15 / X2 / X3` 逐一断言 `ORDER_FSM.filter(t => t.from.includes(s)).length >= 1` | CI 单测，失败即阻断合并 |
| 迁移编号全覆盖 | 需求 T01–T40 + 新增 T17a，每条都能映射到唯一 `action` | CI 单测（读 `requirements.md` 表格做对照，防止文档/实现漂移） |
| 驳回后可达 | `S5 --ASSIGN_RESUBMIT--> S5 --AP-2 通过--> S6`；`S6 --DISPATCH_REJECTED--> S5` 形成闭环 | 集成测试用例（AC-11 延伸） |
| 终态无出边 | `S16 / X1 / X4` 断言无 `from` 命中 | CI 单测 |
| 越级禁止 | `to` 只允许取「迁移表 + 5.5 驳回白名单」中的值 | 运行时 + 单测 |

### 6.5 状态机与前端

`GET /me` 返回权限码；订单详情返回 `availableActions: [{action, label, enabled, reason}]`，由 `ORDER_FSM` + 当前状态 + 权限实时计算。前端不硬编码按钮，**按钮可见性 = 后端可用动作**，避免「按钮能点但接口 403」。

---

## 7. 移动端方案（C3 / M14）

### 7.1 形态与路由

同一 Vue 3 应用内的 `/m` 路由组（独立 layout、隐藏桌面导航），由 `vite-plugin-pwa` 生成可安装 PWA：

| 页面 | 路由 | 功能 | 对应 |
|---|---|---|---|
| 我的任务 | `/m/tasks` | 今日/明日被指派订单：地盤地址（可点击导航）、进场时间、泵車编号、管工电话（一键拨号） | F-1401 |
| 订单详情 | `/m/orders/:id` | 只读：需求行、派工、部门任务、施工單状态 | F-1401 |
| 施工單填写 | `/m/worksheets/new?assignmentId=` | 拍照、材料勾选/输入、泵機型號、进场/完工时间、加班、客户签收 | F-1001/F-1003 |
| 我的施工單 | `/m/worksheets` | 状态（待审/驳回/已审）+ 驳回原因 | F-1005 |
| 审批待办 | `/m/approvals` | 部门负责人确认/驳回（含驳回原因与建议） | F-1402 |
| 发票进度 | `/m/invoices` | 销售查看开票与收款状态 | F-1407（P1） |
| 扫码 | `/m/scan` | 扫泵車/订单二维码定位 | F-1406（P2） |

### 7.2 施工單拍照上传链路

```
[手机] 选择/拍摄照片 (input capture)
   ↓ 浏览器端压缩：canvas 长边 ≤1600px，JPEG quality 0.8 → 通常 200–500KB
   ↓ POST /files/presign  {mime, size}            ← B-11：不再传 ownerType/ownerId
   ↓   服务端生成 key = worksheets/{orderId}/{uuid}，返回 {fileId, uploadUrl}
   ↓ PUT 预签名 URL 直传 MinIO（API 不中转二进制，策略内含 key 与大小/mime 限制）
   ↓ POST /files/:id/complete → 校验 magic bytes + sha256、剥离 EXIF
   ↓ 得到 attachmentId（owner_type 仍为 NULL，仅上传者本人可绑定）
   ↓ ① POST /worksheets {status:DRAFT, clientRequestId}   ← 先建单，拿到 worksheetId
   ↓ ② POST /worksheets/{id}/photos {attachmentIds:[…]}   ← 一次性绑定 owner，不可再挂他处
   ↓ ③ POST /worksheets/{id}/submit {clientRequestId}     ← 提交待审（S8→S9）
```

- **B-11 与 v1.0 的差异**：① `ownerType/ownerId` 不再由客户端决定，presign 阶段**不写 owner**；② 绑定只发生在 `/worksheets/{id}/photos`，条件为 `uploaded_by = ctx.userId AND owner_type IS NULL`，绑定即由 owner **反查**写 `owner_dept_id` 与 `bound_at`，触发器禁止改挂（NB-07）；③ 附件列表与下载都按 `owner_dept_id` + owner 解析走 `assertInScope`（见 5.3、3.8）。
- **NI-16 修正（三步式，顺序必须与接口一致）**：v1.2 把"绑照片"画在建单之前，而绑定接口以 `worksheetId` 为路径参数、且绑定是一次性的 → 按文档顺序现场必然卡在最后一步。v1.3 固定为 **① 建单(DRAFT) → ② 绑照片 → ③ 提交**：
  - `POST /worksheets` 只做最小校验（订单、機手、日期），返回 `worksheetId` 与 `uploadToken`；
  - 绑定接口幂等：同一 `attachmentId` 重复绑定返回首次结果；已绑定到本单的附件再次提交不报错（便于重试）；
  - `POST /worksheets/{id}/submit` 校验"至少 1 张照片 + 工时非空 + 材料行合法"，通过后 `DRAFT→PENDING`；
  - **离线队列以"三步"为一个幂等单元**：`clientRequestId` 贯穿全程，队列项记录 `{phase, worksheetId, attachmentIds}`；重连后从最小未完成 phase 继续，不重复建单（命中 `client_request_id` 唯一索引即取回既有 id）；超过 `DRAFT_TTL_HOURS` 的本地草稿在提交前先校验服务端是否已被清理。
- **EXIF 剥离**：`sharp().withMetadata({exif:{}})` 重写文件；剥离前后各存一份 hash 以便取证。
- **弱网**：单张上传失败自动重试 3 次（指数退避）；整单提交失败则留在本地队列；已绑定成功的 attachmentId 复用于重试，不重复上传。
- **可见性延迟**：提交后写 `worksheet(status=PENDING)` + outbox `WorksheetSubmitted` → 运营端待审列表实时可见（AC-20「1 分钟内」，实测为秒级，SSE 推送待审数）。

### 7.3 离线暂存与幂等重传（F-1404）

```ts
// src/utils/offline-queue.ts（IndexedDB / idb）
type QueueItem = {
  clientRequestId: string;      // uuid，一次"业务意图"的唯一键
  endpoint: string;
  payload: unknown;
  attachments: string[];        // 已上传的 attachmentId，避免重复上传
  status: 'PENDING' | 'SENDING' | 'FAILED';
  attempts: number;
};

// 后端：client_request_id 唯一索引 + 命中即返回首次结果（不重复建单）
CREATE UNIQUE INDEX uq_worksheet_client_req ON worksheet (client_request_id);
```

- 在线状态用 `navigator.onLine` + `visibilitychange` + 定时 ping `/healthz` 综合判断（避免 iOS 误报）。
- 恢复联网后按 FIFO 重放；服务端返回 `200 + 已存在` 视为成功（幂等）。
- **冲突**：同一施工單被两次不同内容提交 → 以 `client_request_id` 首次落库为准，第二次返回 `409 BIZ_409_IDEMPOTENT_CONFLICT`，提示「已提交，请刷新查看」，防止现场重复填写。

### 7.4 推送与通知

| 场景 | 通道 | 说明 |
|---|---|---|
| 新派工 / 待审 / 驳回 | Web Push（VAPID）+ 站内信 | iOS 需「添加到主屏幕」后才有 Push；因此**站内信为必达通道** |
| 部门审批待办 | Web Push + 邮件（负责人） | F-1402 |
| 兜底 | 短信 / WhatsApp Cloud API（P1） | F-1703；WhatsApp 不可用时降级为短信 |
| 缺口告警 | 站内 + Push（高优） | 3.12 |

> 明确取舍：**不把关键业务通知只放在 Push 上**，因为 iOS PWA 推送依赖用户手动安装，现场工人不一定安装。站内信 + 待办角标是基本盘。

### 7.5 财务「一键生成 Invoice」（C3 关键闭环）

```java
// evr-domain/billing/InvoiceService.java —— B-08：深拷贝已审销售订单行，不重算
@Transactional
public Invoice createFromSalesOrder(String soId, ScopeContext ctx) {
    SalesOrder so = soRepo.getWithLines(soId, ctx);
    if (!"APPROVED".equals(so.getStatus())) throw new BizException(ErrorCode.BIZ_412_SO_NOT_APPROVED);
    if (!worksheetRepo.existsApprovedForOrder(so.getOrderId(), ctx))
        throw new BizException(ErrorCode.BIZ_412_WORKSHEET_NOT_APPROVED);

    // ① 逐行深拷贝：单价取快照、金额取原值，绝不按当前规则重算
    List<InvoiceLine> lines = so.getLines().stream().map(l -> InvoiceLine.builder()
            .itemType(l.getItemType()).description(l.getDescription())
            .qty(l.getQty()).unit(l.getUnit())
            .unitPriceSnapshot(l.getUnitPriceSnapshot())    // 快照
            .ruleSnapshot(l.getRuleSnapshot())              // 行级规则快照原样带过去
            .discountAmount(l.getDiscountAmount())
            .amount(l.getAmount())                          // 原值，不重算
            .sourceSoLineId(l.getId()).build()).toList();

    // ② 只做结构性/合计校验
    Reconcile.assertStructure(lines, so.getLines());        // 行集合一一对应
    Reconcile.assertLineConsistent(lines);                  // qty*price-discount=amount
    Reconcile.assertTotals(lines, so.getTotal(), so.getDiscountAmount());

    // ③ 重算仅用于"偏差提示"，写 price_deviation_flag，永不阻断
    List<Deviation> preview = pricing.recomputeForPreview(so, pricingRuleRepo.current());

    return invoiceRepo.createDraft(so, lines, customerPaymentTerm(so), preview);
}
```

- **B-08 核心变化**：v1.0 用「当前规则重算 + 必须相等」，一旦 `pricing_rule` 或协议价调整，历史订单**永远开不出票**。v1.1 改为**快照拷贝 + 结构校验**：Invoice 金额恒等于已审销售订单，规则变化只影响新单，历史单可正常开票（对应复审准入第 7 项「规则变更后仍可对历史订单开票」）。
- **工时/加班/材料不重新录入**，全部来自 `worksheet`（已由 Operation 审核，AC-13 的前置条件）。
- Invoice 状态为草稿，需「销售签名（T30）→ 会计负责人审核并取号（T31）」才生效。
- **AC-14 措辞**：现为「与已审销售订单一致（差异为 0）」，不再隐含"按当前规则重算"，需产品经理同步修订需求文档（见 §13 待确认）。
- PDF：Playwright 渲染 `invoice.hbs`（繁体中文、公司抬头、银行账户、付款指示），与报价单/对账单共用模板引擎与字体（Noto Sans HK）。

---

## 8. 与 SAP、QuickBooks、WhatsApp 的集成边界与降级

### 8.1 统一形态：端口 + 适配器

```java
// evr-infra/integration/ports/*.java —— 业务侧只依赖接口，实现按配置装配
public interface SapPort {
    List<SapCustomer> pullCustomers(Instant since);
    void writeBackQuoteRef(String orderNo, String sapQuoteNo);
}

public interface QuickBooksPort {
    String upsertInvoice(InvoicePayload inv, String idemKey);   // 幂等键 = qb:invoice:<invoice_no>
    String upsertPayment(PaymentPayload pay, String idemKey);    // 幂等键 = qb:payment:<payment_no>
    List<QbPayment> pullPayments(Instant since);
}

public interface MessagingPort {
    void sendWhatsApp(String to, String template, Map<String, String> vars);
}
```

每个端口有两个实现：`RealXxxAdapter`（HTTP/API）与 `CsvXxxAdapter`（导入导出）。切换由 `INTEGRATION_MODE=sap:csv|api` 环境变量控制，**业务代码只依赖端口**，不感知模式。

### 8.2 SAP（A-14：不做深度双向）

| 项 | 边界 |
|---|---|
| 职责 | SAP 是**客户主数据**的权威源；**报价金额以本系统为唯一权威**（D-04 默认口径，见 0.4.3），SAP 报价单号仅归档 |
| 集成方向 | 单向读：SAP 客户 → 本系统（按 `sap_code` 对齐，F-102）；单向写：仅回填 `sap_quote_no`（不写 SAP） |
| 不做 | 不在 SAP 实时开报价单；不做双向库存/财务过账 |
| 金额一致性 | `quotation.sap_quote_amount` 为选填；若填写且与系统 `total` 存在差异（`sap_amount_diff <> 0`），**必须由销售部负责人审批并留痕**后才能进入 T24，避免"客户手上的 SAP 报价与 Invoice 不一致"（评审 M-19） |
| 降级方案 | ① 客户：CSV 导入（`/integrations/sap/customers/import`，dry-run 报告 + commit）；② 报价单：销售在 SAP 开单后**手工回填单号**（+可选金额），系统校验格式并做差异审批；③ 提供「待回填 SAP 单号」待办清单 |
| 失败处理 | 导入按行独立事务，失败行输出原因文件；不复用半成品数据 |

### 8.3 QuickBooks（A-13 / B-10）

| 项 | 边界 |
|---|---|
| 版本假设 | **QuickBooks Online**（API v3，OAuth2）；若为 Desktop → 直接走 CSV 降级（标注假设 T-05） |
| 同步对象 | Invoice（开票后）、Payment（收款核销后）；客户可预同步（按 `sap_code`/名称匹配） |
| 同步方向 | 主：本系统 → QB（push Invoice）；**P0 的收款侧回填不用 API，而是"银行流水 CSV 导入 + 匹配"**（`payment.source='BANK_CSV'`）；QBO API pull（`payment.source='QB'`）为 **P1**。v1.2 曾把 pull 写成 P0，与 DC-05「P0 不依赖 API」冲突（NI-06） |
| 幂等键（B-10） | **`qb:invoice:<invoice_no>` / `qb:payment:<payment_no>`** —— 绑定**不可变业务号**，与 `version` 解耦。Invoice 内容变更后同步走**同一键 + QB update**，不再 create 第二张 |
| 幂等命中语义 | 仅 `status='SUCCESS'` 时直接返回首次结果；`PENDING/FAILED` 命中返回 `202 {status:'RETRYING'}` 并继续尝试 |
| 失败重试 | 指数退避 5 次（1m/5m/30m/2h/12h），同一 `integration_sync` 行内累加 `attempts` 与 `next_retry_at`，**不因唯一约束而锁死**；仍失败 → `status=FAILED` + 待办提醒财务，可 `POST /payments/:id/qb-sync` 手动重触发 |
| 拉取去重 | `payment.external_id`（QB `Payment.Id`）+ `UNIQUE(source, external_id)`；本地手工登记标 `source=LOCAL` |
| 降级方案 | ① 导出 QuickBooks 可导入的 Invoice/Payment CSV（含 `DocNumber`、`CustomerRef`、`Line`、`TxnDate`）；② 导出「月度收款核销表」供人工在 QB 录入；③ 同步状态 `qb_sync_status` 标注 `SKIPPED`，报表区分「已同步/未同步」避免重复入账；④ 无 QB 时用「银行流水 CSV 导入 + 匹配」，账龄仍可算（M-18 的 P0 退路） |
| 对账 | 每日生成「本系统应收 vs QB 应收」差异报表，差异只提示不自动修 |

### 8.4 WhatsApp

| 项 | 边界 |
|---|---|
| 现状 | 订单来源是**群消息文本**，无结构化接口 |
| P0 方案 | **粘贴/转发 + 模板解析 + 人工校对**（F-201）：正则 + 命名实体兜底（日期「12月31日/31/12/听日」、型号「46米/52米」、人数「2個駁喉」），解析置信度低的字段高亮待确认；原文留底 `rental_order.raw_message` |
| P1 方案 | WhatsApp Cloud API：① 出站通知（派工确认、待办提醒）走模板消息；② 入站 webhook 接收群消息自动落草稿（仍需人工确认，避免误单） |
| 降级 | 通知通道降级顺序：WhatsApp → 短信 → 邮件 → 仅站内信；解析失败 → 手工新建订单（F-202） |
| 不做 | 不做「自动接单」（业务要求人工电话确认，文档 STEP2 明确） |

### 8.5 集成通用约束

- 所有外部调用经 `integration` 模块，**业务事务内绝不调用外部 API**（避免长事务与外部故障牵连）；一律 outbox 异步。
- 每次调用记 `integration_sync`（请求/响应/耗时/状态），可重放。
- 外部系统不可用时，**主链路必须可继续**：SAP 缺失只影响客户自动带出，QB 缺失只影响财务同步，WhatsApp 缺失只影响通知渠道——三者都不阻断「接单→派工→施工→开票→收款」。

---

## 9. 运行与部署

### 9.1 部署拓扑（单机起步，可水平扩展）

```yaml
# deploy/docker-compose.yml（生产精简版）
services:
  nginx:      { image: nginx:1.27-alpine, ports: ["80:80","443:443"], volumes: ["./nginx/conf.d:/etc/nginx/conf.d:ro", "./certs:/etc/nginx/certs:ro"] }
  web:        { image: nginx:1.27-alpine, volumes: ["../frontend/dist:/usr/share/nginx/html:ro"] }  # Vue 构建产物
  api:        { image: evr/app:latest, environment: [SPRING_PROFILES_ACTIVE=prod, DATABASE_URL, MIGRATION_DATABASE_URL, REDIS_URL, S3_*, JWT_SECRET, INTEGRATION_MODE] }
  job:        { image: evr/app:latest, command: "java -jar app.jar --spring.profiles.active=job" }  # @Scheduled + ShedLock（单实例执行）
  db:         { image: postgres:16-alpine, volumes: ["pgdata:/var/lib/postgresql/data"], shm_size: 256mb }
  redis:      { image: redis:7-alpine, command: "redis-server --appendonly yes" }
  minio:      { image: minio/minio, command: "server /data --console-address ':9001'", volumes: ["miniodata:/data"] }
  backup:     { image: postgres:16-alpine, entrypoint: ["/bin/sh","/backup/run.sh"], volumes: ["./backup:/backup:ro","pgbackup:/backups"] }
volumes: { pgdata: {}, miniodata: {}, pgbackup: {} }
```

- 规格建议：4–8 vCPU / 16GB RAM / 200GB SSD（附件按 5 年估算 < 300GB，可外挂对象存储）。
- 部署地点：香港本地机房或香港区云主机（数据不出境，符合客户预期；A-20 需确认）。
- 外网仅暴露 443（Nginx），DB/Redis/MinIO 只在 Docker 内网。
- **连接串（B-07）**：`DATABASE_URL=postgres://app:***@db:5432/evr?options=-c%20timezone%3DUTC&statement_timeout=15000`。**禁止在会话内改时区**；任何本地时间换算只经 `toOccupiedRange()`。
- **双数据库账号（评审 M-15）**：`DATABASE_URL` 为应用账号（仅 DML；`audit_log / field_change_log / order_state_transition` 只授 `INSERT`，`pricing_rule` 只授 `SELECT/INSERT`）；`MIGRATION_DATABASE_URL` 仅 CI/发布用（DDL）。这样"审计不可篡改"才是运行时事实，而非文档声明。

### 9.2 环境与发布

| 环境 | 用途 | 数据 |
|---|---|---|
| `dev` | 本地 Docker Compose，seed 假数据 | 造数脚本 |
| `staging` | UAT，业务方验收（对 AC-01~AC-24） | 脱敏样本 + 少量真实客户 |
| `prod` | 生产 | 真实 |

- CI：`lint → typecheck → vitest → prisma migrate deploy（staging）→ testcontainers 集成测试 → build 镜像 → 手动审批 → prod`。
- 数据库变更**只允许向前迁移**；破坏性变更采用「加列 → 双写 → 回填 → 切读 → 删列」四步。
- 发布窗口：非工作时段（20:00 后），蓝绿/滚动由 Nginx upstream 切换；`prisma migrate` 与代码同版本发布。
- 回滚：镜像回滚 + 迁移提供 `down` 脚本（仅限非破坏性迁移）。

### 9.3 备份与恢复

| 项 | 策略 |
|---|---|
| 数据库 | 每日 02:00 `pg_dump -Fc` 全备 + 每小时 WAL 归档；保留 30 天日备 + 12 个月月备 |
| 附件 | MinIO 版本化 + 每日 `mc mirror` 到异机/NAS |
| 恢复演练 | 每季度一次，目标 RPO ≤ 15 分钟、RTO ≤ 4 小时 |
| 恢复验证 | 恢复后跑 `verify` 脚本：表行数比对、Invoice 编号连续性、最近 7 天订单状态抽检 |

### 9.4 安全与合规

- 密码 argon2id；登录失败 5 次锁定 15 分钟；JWT 短时效 + refresh 轮换（旧 refresh 立即失效）。
- 全站 HTTPS（HSTS）；Cookie `HttpOnly + Secure + SameSite=Lax`（仅 refresh）。
- 附件私有桶，下载走短时签名（5 分钟）且**每次下载校验数据范围**。
- `audit_log` / `field_change_log` / `order_state_transition` 三张表：仅 `INSERT`，通过 PG 角色权限收回 `UPDATE/DELETE`。
- 敏感字段（機手证件号、银行账号）列级加密；日志脱敏（手机号中间四位、金额不落 debug 日志）。
- 越权访问（403）与导出行为单独归集，供管理者周审。

### 9.5 可观测

- 结构化日志（pino）：`requestId`、`userId`、`dept`、`route`、`durationMs`、`result`。
- `/healthz`（进程存活）、`/readyz`（DB/Redis/S3 连通）。
- 慢查询：`pg_stat_statements` + 应用侧 >500ms 打印执行计划摘要。
- 业务指标（Prometheus 文本格式或每日报表）：待审积压数、缺口台数、逾期未回单、同步失败数、SLA 超时数。

---

## 10. 分阶段落地建议（P0 优先）

> 阶段以**可验收的业务闭环**划分，而非按技术层次。每阶段结束即可给业务方演示，避免一次性交付。

| 阶段 | 目标（业务闭环） | 交付内容 | 验收锚点 |
|---|---|---|---|
| **M0 地基** | 能登录、能配权限、能看菜单 | Maven 多模块骨架 + Vue 工程、Jenkins/GitLab CI、Flyway 迁移框架、组织/角色/权限码/`DataScopeInterceptor`、审计与 outbox、MinIO 上传、字典与型号/计价 seed | P-02 越权单测；AC-18/AC-19 雏形 |
| **M1 接单** | 销售能把群消息变成订单 | 客户建档/查重、地盤档案、订单 + 需求行、群消息解析、编号规则、待确认看板 | AC-01、AC-02、AC-03、AC-11 |
| **M2 派工派车** | Operation 能选機手与泵車，系统会拦住错派 | 機手/泵車台账与状态、候选推荐、硬约束校验、`resource_booking` 排他约束、缺口告警 | AC-04~AC-09、AC-21 |
| **M3 部门会签** | 四个部门确认后订单才能进场 | 部门任务生成、并行会签、驳回与回退、待办与通知、状态机全量迁移 | AC-10、AC-11 |
| **M4 施工与开票** | 手机填单 → 财务一键开票 | 移动端 `/m`、施工單 + 三联单 + 照片、工时/加班、AP-7 审核、报价单、销售订单、Invoice + 签名 + 取号、PDF | AC-12~AC-15、AC-20、AC-22、AC-23 |
| **M5 收款与报表** | 钱能对上 | 收款登记与核销、**银行流水 CSV 导入与自动/人工匹配（P0 收款回填路径）**、账龄、客户收支、QuickBooks Invoice push 与 CSV 降级、看板 | AC-16、AC-17、AC-24；**新增锚点：银行流水 CSV 导入后账龄净额正确、无重复入账**（NI-06） |
| **M6 加固** | 可长期运行 | 备份恢复演练、性能调优（缺口/账龄物化视图）、导出水印、E2E 全量回归、历史数据迁移 | 24 条 AC 全绿 |

**P0 / P1 / P2 落位**

- P0（M0–M5 必做）：需求中 M1–M18 的 P0 功能 + M19 的看板雏形 + M20 全量。
- P1（M6 后首个迭代）：F-103/F-104/F-206/F-302 增强、F-405 日历、F-407 批量派工、F-604 到期提醒、F-1104 协议价、F-1205 贷项、F-1404 离线、F-1406/F-1504 超时升级、F-1901 完整看板、F-2003 导出水印。
- P2（按需）：GPS/里程、保养计划、二维码、多语言、现金流预测、外租泵車全流程。

**里程碑准入条件（防止提前进入下一阶段）**：当前阶段对应 AC 全部通过 + 数据范围越权测试通过 + 关键表有变更留痕 + 备份可恢复。

---

## 11. 假设与待确认项

### 11.1 沿用需求文档第 8 章的 20 条假设（本方案不改变结论，仅补技术落点）

> **v1.1 状态**：其中 **A-01、A-02、A-04、A-06、A-13/T-05、A-15** 已由 `decisions.md` v1.1（DC-01~DC-07）**正式确认**，并已回写 `requirements.md` v1.1；**T-04、R-06** 由 DC-07/DC-08 确认（见 11.2）。其余条目仍为本方案假设，需业务逐条确认。

| 编号 | 需求原假设 | 本方案技术落点 |
|---|---|---|
| A-01 | 機手/駁喉工为移动端轻账号，归属 Operation，仅「我的任务/施工單回填」 | `app_user.is_external` + 角色 `FIELD_WORKER` + `scope=SELF`；OTP 登录（7.1/5.3） |
| A-02 | 施工單按「一份三联」建模，第二张单据做成可配置项 | `worksheet` + `worksheet_copy(WHITE/BLUE/YELLOW)`；`dict_item(type='WORKSHEET_FORM')` 控制是否启用第二联（3.6） |
| A-03 | 機手填主机数据、駁喉工填駁喉工时，Operation 汇总审核 | `worksheet.submitted_by` 区分来源；`worksheet_material` 与 `assignment_hose_worker.work_hours` 分别落库，AP-7 汇总 |
| A-04 | 标准工时 8h/台班，加班=超出部分，倍率与最低计费可配 | `pricing_rule` 表 + `EXCLUDE` 保证同时仅一条生效（3.3/3.13） |
| A-05 | 缺口 ≥1 即告警，次日高优 | `shortage_alert.level`：`work_date = 次日` → `HIGH`，否则 `NORMAL`（3.12） |
| A-06 | Operation 定人数，散喉部按人数派工并确认 | `order_requirement.hose_worker_qty`（需求）vs `assignment_hose_worker` 实派数比对，不足即 X-07 阻断（AP-5） |
| A-07 | 型号档案维护大/小机归类 | `pump_model.size_class` 为 H-01 唯一判据，不在地盤/订单上另设 |
| A-08 | 地盤黑名单由 Operation 维护，可申请解除并留痕 | `site_operator_blacklist` + `released_at/release_approved_by`；预留 `resource_type` 支持泵車/供应商黑名单 |
| A-09 | 按泵車维护驗機有效期，30/15/7 天提醒 | `pump_document.valid_to` + `pump.inspection_expiry` 冗余列（供查询快），定时任务提醒 |
| A-10 | 默认账期可配（如 30 天），香港无 VAT 税额留空 | `customer.payment_term_days`；`invoice.tax_amount` 默认 0，字段保留 |
| A-11 | 财务与会计为同部门两岗位 | `department.code='FIN'` + `app_user.position ∈ {FIN_ORDER, FIN_ACCOUNT}`，权限码区分 |
| A-12 | 支持一单多需求行（多日/多车型/多台数） | `order_requirement` 独立表，`pump_qty` 可 >1，派工按台逐一建立 |
| A-13 | QuickBooks 优先 API，失败降级 CSV，幂等键防重 | 端口/适配器 + `idempotency_key` + CSV 导出（8.3） |
| A-14 | SAP 仅记录报价单号，不深度双向 | 仅 `quotation.sap_quote_no` + 客户 CSV 导入（8.2） |
| A-15 | 未开工取消不计费，已出车按实际发生计 | 取消时可登记「拖车出车费」附加行；**未出车不开票；已出车产生的票 `total` 必 > 0（DC-06），不支持 0 元 Invoice** |
| A-16 | 上传签名图片 + 审核留痕，法律效力依公司政策 | `invoice_signature.file_id + sign_hash + invoice_version`（3.7） |
| A-17 | SO-/INV-/PAY- + 日期 + 序号；Invoice 不跳号 | `number_sequence` 同事务取号 + `invoice_seq` 连续性校验（3.13） |
| A-18 | 界面优先繁体中文，简体/英文 P2 | 前端 i18n key 化（默认 `zh-Hant`），不在代码里写死文案 |
| A-19 | 拖车=运输泵車到场；大楼=装拆泵管；散喉=駁喉与落石屎 | `department_task.task_type` 枚举固定这三类 + 仓库备料（3.5） |
| A-20 | 历史 Excel 与 SAP 客户需初始化导入 | `import-export` 命令 + dry-run 报告（3.14） |

### 11.2 技术侧补充假设（需产品/业务确认）

| 编号 | 事项 | 本方案假设 | 若假设不成立的影响 |
|---|---|---|---|
| T-01 | 部署位置 | 香港本地/香港区单机自建（Docker Compose），用户 ≤200、日订单 ≤300 | 若需公有云 SaaS 多租户，需增加 `tenant_id` 与租户隔离层，改动涉及所有表 |
| T-02 | 并发规模 | 峰值 30 并发写、100 在线 | 若远超，需读写分离 + 缺口/账龄物化视图前置 |
| T-03 | 需求行时段与缓冲 | **（v1.5 定稿）时段必填**，默认值取地盤 `access_from/access_to`，无配置才用 `08:00–18:00`；缓冲**单向取大**、默认 30 分钟、优先取 `site_transfer_matrix`；**实重叠硬阻断不可覆盖；间距不足默认 409，仅 Operation 负责人填非空原因放行并留 `WARN_SLOT_TIGHT`/`override_reason`** | 若实际时段/转场差异大，仅需调矩阵与默认值，不改表结构（M-04）；降级为纯软告警需产品另行确认并补警告字段+前端二次确认 |
| T-04 | 一台泵車一次派工只对应一名機手 | `assignment` = 1 泵車 + 1 機手 | 若存在「一车双机手」，按 3.5 注新增 `assignment_member`，影响面已收敛（D-01） |
| T-05 | QuickBooks 版本 | QuickBooks Online（API v3） | Desktop 版只能走 CSV 降级，同步能力下降 |
| T-06 | 附件保留 | 照片与单据扫描件保留 7 年，单文件 ≤10MB | 存储成本与备份窗口需重算 |
| T-07 | 电子签名效力 | 仅作为内部留底，不接入第三方 CA | 若需法律级电子签，需接第三方（如 DocuSign）并加签验流程 |
| T-08 | 繁体为默认语言 | 界面默认繁体，简体/英文后续 | 若现场工人需印尼语/英语，需提前做 i18n 词条 |
| T-09 | 审批人为部门负责人 | 每部门 `DEPT_HEAD` 1–2 人，缺位时升级管理者 | 若审批人按项目/金额动态指定，需扩展 `approval_flow.nodes` 的条件表达式 |
| T-10 | 金额与工时精度 | 金额 2 位小数、工时 0.5 步长 | 若需按分钟计费，需改 `numeric(8,2)` 分钟口径并重算所有公式 |
| **T-11** | **JDK 版本约束** | **OpenJDK 11 → 只能用 Spring Boot 2.7.x（2.7.18）**；无法使用 Boot 3 / Jakarta EE 9+ / GraalVM 原生镜像 | 若后续升级 JDK 17+，需整体迁 `jakarta.*`、Boot 3、以及部分依赖（MyBatis-Plus/springdoc 对应版本），属一次性升级专项，不影响数据模型 |
| **T-12** | **PDF 引擎能力** | openhtmltopdf 对 CSS Grid/Flex 支持有限，模板按"表格 + 绝对定位"子集编写 | 若设计稿依赖复杂 CSS，需换 headless Chromium（增加容器依赖） |

> 以上任一条被推翻，都需回到本文件更新对应章节，并在 `docs/adr/` 留一条决策记录。

---

## 12. 测试策略与验收映射

| 层次 | 工具 | 覆盖重点 |
|---|---|---|
| 单元测试 | **JUnit 5 + AssertJ**（领域层，无 Spring 容器）+ **Vitest**（前端组件） | 计价引擎（工时/加班/最低收费/夜间附加）、软性评分、状态机守卫、编号格式、字段脱敏、**`toOccupiedRange()` 跨零点与缓冲单向取大**、**状态机可达性（每个非终态 ≥1 出边）** |
| 集成测试 | **JUnit 5 + Testcontainers（真 PG16）** | **排他约束并发**（两事务同时派同一车，一成一败）、**23P01 后 SAVEPOINT 回查可用**、会签并发、**超额核销并发（一成一败）**、幂等重放、账龄/缺口 SQL、**`TZ=UTC` 与 `TZ=Asia/Hong_Kong` 双跑** |
| 接口测试 | **Spring Boot Test + MockMvc / RestAssured** | 权限矩阵（8 角色 × 20 模块抽样）、**6 个 scope × 5 资源，每个组合"正向 1 条 + 反向 1 条"成对断言**（NI-17：只测不可见会漏掉"全都看不见"）、403 不返回字段、`version` 冲突 409、**所有 `:id` 动作接口的非归属人 403**、**ADMIN 代审成功且 `actor_id`=ADMIN、`assignee_id` 不变、`proxy_reason` 必填**（NI-02） |
| E2E | **Playwright**（对构建后的前端 + 真实后端） | 主链路：接单 → 确认 → 派工 → 会签 → **驳回 → S5 重提** → 施工單 → 报价 → 销售订单 → Invoice → 收款；移动端视口跑施工單拍照上传 |
| 数据校验 | **`SchemaGuard` 启动断言（含 3.14 的三条行为式自检）+ JdbcTemplate SQL 断言脚本** | Invoice 编号连续、金额三层逐行一致、**有效 assignment 必有两条 booking 且时段一致**、无孤儿 booking、**迁移后扩展对象存在性（EXCLUDE/部分唯一索引/触发器/视图）** |

**v1.3 新增的五个定点用例（放行条件 #15，必须在 Testcontainers 上跑绿）**

| 用例 | 断言要点 | 关联 |
|---|---|---|
| `rbac/downstream-visible` | **正向**：拖车部 `GET /orders` 必须查到 1 条 `DISPATCHED`（任务归属本部门）且 `departmentTasks` 只含本部门明细；**反向**：查不到 `ASSIGNED`（S4）。v1.2 只有否定断言，NB-01 因此逃逸 | NB-01 / NI-17 |
| `workflow/escalate-rollback` | 作废 1 条 task 后审批：**实例落库为 `ESCALATED`**、告警存在、审批人的 `APPROVED` 未被吞、接口返回 409 且文案说明"审批已记录" | NB-02 |
| `dispatch/draft-without-booking` | `status='DRAFT'` 且两 booking 列为 NULL 可插入；置 `PENDING_REVIEW` 时被 `ck_assignment_booking_required` 拒绝；超 TTL 草稿被自动置 `CANCELLED` | NB-03 |
| `workflow/rebuild-twice` | 驳回 → `ASSIGN_RESUBMIT` → 再驳回 → 再重提，**两轮无 `23505`**；`department_task` 复用旧行且 `round_no` 递增 | NB-04 |
| `pricing/rule-append` | **以应用账号** `CALL sp_pricing_rule_add`：插入成功、旧行 `effective_to` 被封口；`NIGHT`/`HOLIDAY` 多 code 并存不报 `23P01` | NB-06 |
| `workflow/escalate-resume` | **NC-01 断言：升级后可恢复** —— 制造 `alive<expected` → 实例 `ESCALATED` → `POST /approvals/instances/:id/resume` 后实例回 `PENDING`、`EXPIRED` 任务被重派且 `original_assignee_id` 保留、之后 `decide()` 可继续（不再 409） | NC-01 |
| `workflow/expired-must-escalate` | **NC-03 断言：EXPIRED 必触发升级** —— 4 条任务中 1 条置 `EXPIRED` → `alive=3 < expected=4` → 必须返回 `needsEscalation` 且实例落 `ESCALATED`；同时断言 `approved/alive/expired/total` 四个计数与 §3.8 的 SQL **直接引用执行**一致 | NC-03 |
| `rbac/scope-column-exists` | **NC-02 断言：scope 片段列名可校验** —— 启动 `SchemaGuard` 读取 `ScopeFragment.declaredRefs()`，逐项查 `information_schema.columns`，断言全部存在；另对 6 个 scope × 5 资源实际执行一次查询（`SELF_OPERATOR` 打开 `/m/tasks`、销售 `GET /invoices`），断言无 `42703` | NC-02 / NC-08 |

**验收标准 → 测试用例映射（节选，评审补充项以粗体标注；测试类名沿用 v1.1，按 Java 命名规范置于 `src/test/java`）**

| AC / 评审项 | 测试位置 | 断言要点 |
|---|---|---|
| AC-04 | `dispatch/conflict.spec.ts` | 小機手 + 大機型 → `BIZ_422_H01_LEVEL_MISMATCH` |
| AC-07 | `dispatch/assignment.e2e.ts` | 停用车/时段冲突直传 id → 422 `BIZ_409_SLOT_CONFLICT`，**非 500**（B-06） |
| AC-08 | `dispatch/conflict.spec.ts` | 返回逐项 `ok_v01..ok_v06` + `conflictOrderNo`，至少一项失败即拒 |
| AC-09 | `report/shortage.spec.ts` | 需求 5 / 可用 3 → `gap=2` + 告警记录；**UTC 与 HKT 会话结果一致**（B-07） |
| AC-10/11 | `workflow/countersign.spec.ts` | 3/4 确认不流转；驳回后其余 task=`VOIDED`、已确认 task=`VOIDED`、订单回 S5；**再走 `ASSIGN_RESUBMIT` 可重新进入 S6**（B-04） |
| **B-05** | `workflow/countersign-void.spec.ts` | 人为作废 1 条 task（4→3 alive）→ 实例**不得** APPROVED，转 `ESCALATED` |
| **B-06** | `dispatch/savepoint.spec.ts` | 冲突后同一事务仍能查回冲突详情（无 `25P02`），返回 409 而非 500 |
| **B-07** | `timezone/occupied-range.spec.ts` | 夜间单 22:00–02:00 跨零点归属正确；两会话时区结果一致；`work_date` CHECK 生效 |
| **B-09** | `billing/allocation-concurrent.spec.ts` | 两并发核销同一 Invoice：一成一败；`allocated_amount` CHECK 拦截超额 |
| **B-12** | `dispatch/pump-availability.spec.ts` | 今日作业中的车**明日可选**；当前空闲但明日已排满**不可选**；`pump.status` 改动不影响判定 |
| AC-13 | `billing/invoice.spec.ts` | 施工單未审 → `BIZ_412` |
| AC-14 | `billing/invoice-snapshot.spec.ts` | 行金额 = 销售订单快照原值；**切换 `pricing_rule` 版本后仍可开票且金额不变**（B-08） |
| AC-15 | `billing/invoice.spec.ts` | 无签名 → 审核拒绝；签名版本不匹配 → 拒绝；**非 `FIN` 部门负责人调用 → 403**（B-03） |
| AC-16/17 | `billing/aging.spec.ts` | 部分收款后余额与账龄分桶合计一致，**读汇总列**而非实时 SUM（B-09） |
| AC-18/19 | `rbac/scope.e2e.ts` | 403 响应体无业务字段；S4 订单不出现在拖车部列表；**详情子集合按各自 scope 过滤**（B-02） |
| **B-01** | `rbac/self-binding.spec.ts` | `operator_id` 为空 → 403 `SEC_NO_OPERATOR_BINDING`；绑定后可看到本人派工与駁喉工任务 |
| **B-11** | `files/attachment-binding.spec.ts` | 已绑定附件再次绑定 → 403；他人附件 presign 走 owner 校验；下载越权 403 |
| AC-23 | `audit/field-change.spec.ts` | 工时修改产生 `field_change_log`（原值/新值/人/原因） |
| AC-24 | `integration/qb.spec.ts` | 同 `invoice_no` 二次同步不产生第二条外部记录；**`FAILED` 后可重试成功**（B-10） |

---

## 13. 风险与待决策

| 编号 | 风险 | 影响 | 应对 |
|---|---|---|---|
| R-01 | 现场工人不愿用手机填单（习惯纸质三联） | 施工單回填率低，财务开票被卡 | 保留纸质扫描上传通道（`source=PAPER`）；先在一个地盤试点；把「填单」减到 5 个字段 + 拍照 |
| R-02 | 群消息格式极不规范，解析准确率不足 | AC-01 体验差，销售仍手工录 | 解析结果永远可编辑；命中率低的字段高亮；逐步沉淀模板库（按客户/销售的习惯格式） |
| R-03 | 泵車/機手基础数据不全（型号尺寸、证件、住址） | 硬约束校验失效或误拦 | 上线前做一次数据清洗（A-20）；校验「缺失即不可派」并给出补录入口 |
| R-04 | QuickBooks 科目/客户映射需财务确认 | 同步后对账不平 | 先跑「只导出不写入」两个月，人工核对；映射表可视化维护 |
| R-05 | 审批人集中（老板一人兼多部门） | 会签形同虚设，且成瓶颈 | `approval_flow` 支持「一人多角色自动合并节点」；SLA 与代审机制兜底 |
| R-06 | 一单多日/多车型导致状态机粒度不足 | 部分需求行已派工、部分未派，订单状态无法表达 | 已按需求行拆 `order_requirement.status` 与 `assignment`；订单状态取「最落后需求行」的聚合态（实现时需在 `ALL_REQUIREMENTS_ASSIGNED` 守卫中体现） |
| R-07 | ~~排他约束与「改期」自锁~~ | — | **v1.1 已关闭**：改期在事务内先 `RELEASE` 旧 booking 再 `hold()` 新 booking，booking 与 assignment 的引用由触发器校验（见 3.10 第 7 步 / M-07） |
| R-08 | 金额规则未定稿（A-04） | 计价引擎可能返工 | 规则全部进 `pricing_rule`（只增不改）+ `evr-domain/pricing` 纯函数；行级 `rule_snapshot` 冻结历史（B-08/M-12） |
| **R-09** | **需求文档与实现漂移** | T17a、AC-14 措辞需同步，否则复审无法对齐 | 已列入下方待确认；状态机测试读 `requirements.md` 表格做编号对照，漂移即 CI 失败 |
| **R-10** | **`expected_task_count` 与实际部门数不一致**（某部门停用/合并） | 会签可能永远无法凑满 | 建实例时读 `department` 有效部门数固化；部门变更后由定时任务检测"PENDING 实例的 expected 与当前部门数不符"并告警，人工决定重建轮次 |

**需产品经理确认的事项（v1.1 更新：5 条评审项已由 `decisions.md` 关闭，余 2 条）**

| # | 事项 | v1.1 现状 | 需要产品做什么 |
|---|---|---|---|
| 1 | ~~D-01 一车双機手 / 一人两车~~ | **已关闭（DC-07）**：1 派工 = 1 泵車 + 1 機手，轮班用时段切分；已据此删除会误拦接力的唯一键 | 无 |
| 2 | ~~D-02 多需求行推进方式~~ | **已关闭（DC-08）**：整单聚合 + 行级 4 态 + 三个守卫；按订单开票 | 无 |
| 3 | ~~D-03 未开工取消计费~~ | **已关闭（DC-06）**：未出车不计费不开票；已出车收出场费；**不支持 0 元 Invoice** | 无 |
| 4 | **D-04 SAP 报价 vs 系统报价的金额权威** | **`decisions.md` 未覆盖**；v1.1 暂定「系统内报价为唯一权威，SAP 单号归档，差异需负责人审批」 | 书面确认（涉及对客户可见金额），并回写 A-14 |
| 5 | **D-05 收款权威** | **部分关闭（DC-05 已定「收款权威 = QB」）** | 仅需确认「P0 用银行流水 CSV 回填」的过渡期是否接受（影响账龄口径说明） |
| 6 | **需求侧修订（已完成，编号已合并）**：T17a「派工重提」、AC-14 措辞「与已审销售订单一致」、§5.2 `S5→S5` 三处均已在 `requirements.md` v1.2 落地，与 §6.1/§6.4 一一对应（原两条重复的"第 6 项"已合并为本行，NC-13/NC-14） | 已实现且需求侧已同步 | — |

---

## 14. 变更记录

| 版本 | 日期 | 变更内容 | 编制 |
|---|---|---|---|
| v1.0 | 2026-12-30 | 首版技术方案：技术栈与架构取舍、16 个领域模块与目录结构、55 张表 + 1 视图的数据模型（含排他约束与可用性/缺口 SQL）、60+ 接口清单、RBAC 与数据范围强制点、状态机与并行会签实现、移动端 PWA 与离线幂等、SAP/QuickBooks/WhatsApp 端口与降级、部署与备份、M0–M6 分期、20 条沿用假设 + 10 条技术补充假设、AC 映射与风险 | 开发工程师 |
| **v1.5** | 2026-12-30 | **按 `signoff-v1.4.md` 签字核对：R-6（会签应有票数=部门数，与实建 task 同源）、R-7（单审按 role 解析审批人）、R-2（在途含 ESCALATED + 23505 转译）、R-4（update 拦截按 SqlCommandType 分流）、R-1/R-3/R-5、NC-14 文档闭环** | 开发工程师 |
| **v1.4** | 2026-12-30 | **按第三轮复审（`review-v1.3.md`，"有条件通过"）定点修订：关闭 NC-01（ESCALATED 恢复）/ NC-02（scope 列名）/ NC-03（alive SQL）/ NC-04（open 取参）/ NC-05（作废范围）/ NC-06·NC-07（索引唯一化 + COALESCE）/ NC-08（占位符 + clone）/ NC-09（写路径 scope）；文档清理 NC-12/13/14 + NS-11~NS-16；§12 增 3 条断言** | 开发工程师 |
| **v1.3** | 2026-12-30 | **按第二轮复审（`review-v1.1.md`）修订：关闭 NB-01~NB-07 七条新阻断、处理 NI-01/02/03/04/05/06/07/08/09/10/11/12/13/14/15/16/17，新增 §17 NB 对照表与 §18 放行条件对照，新增 5 个定点用例；数据模型仅动 6 处（assignment 可空列与 seq_no、attachment 可空列、invoice 表级 CHECK、实例唯一键维度、field_change_log 主键、pump.admin_status 替代 status）** | 开发工程师 |
| **v1.2** | 2026-12-30 | **技术栈变更：后端 OpenJDK 11 + Spring Boot 2.7、前端 Vue 3 + Vite + Element Plus。重写第 1 章（选型/分层/取舍）、第 2 章（Maven 多模块 + Vue 目录）、迁移工具改 Flyway（M-20 收敛）、定时任务改 `@Scheduled`+ShedLock（M-21）、PDF 改 Thymeleaf+openhtmltopdf、全部实现片段改 Java；新增 0.5 技术栈映射表与 T-11/T-12 假设；数据模型与业务规则不变** | 开发工程师 |
| **v1.1** | 2026-12-30 | **按第 1 轮设计评审修订：关闭 B-01~B-12 全部 12 条阻断；同步处理 M-04/M-07/M-10/M-12/M-20；与 `decisions.md` v1.1（DC-01~DC-08 已确认）对齐并修正 3 处技术口径（DC-03 谓词、DC-05 幂等键、DC-07 唯一键）；新增 0.4 修订说明、3.15 变更补丁总表、5.4 动作接口归属校验、6.5 状态机可达性门禁、16 阻断关闭对照表；表 55→56、视图 1→3** | 开发工程师 |

---

## 15. 修订记录

### 15.0 v1.0 → v1.1 逐章差异

| 章节 | v1.0 | v1.1 | 动因 |
|---|---|---|---|
| 文档头 | v1.0 | v1.1 + 修订依据 + `decisions.md` 缺失说明 | 评审可追溯 |
| 0.3 设计原则 | 5 条 | +「单一真源先于冗余」「安全默认拒绝」 | B-06/B-08/B-11/B-12 的共性 |
| **0.4 修订说明（新）** | — | 修订范围、阻断一览、D-01~D-05 依赖标注 | 复审入口 |
| 3.0 通用约定 | 时间/部门归属两行 | 补 `timezone=UTC`、`toOccupiedRange()` 唯一出口、B-02 强制清单、快照改行级、加密改信封加密 | B-02/B-07/B-08/M-12/M-16 |
| 3.2 app_user | 无 `operator_id` | +`operator_id` + 部分唯一索引 + 三条绑定规则 | B-01 |
| 3.4 pump | `status` 参与校验 | `status` 降级为展示派生态 + 一致性守卫 | B-12 |
| 3.5 order_requirement | 时段可空、默认 08:00–18:00 | 时段必填 + `window_start_at/end_at` 权威列 + 跨日口径 + 缓冲单向取大 | B-07/M-04 |
| 3.5 assignment | 自存时段与缓冲 | **现行做法**：删时段列；两个 `booking_id` **可空** + `ck_assignment_booking_required`；`buffer_*` 为派工时点快照（非真源）；`seq_no` 由服务端生成 | M-07 / NB-03 / NS-11 / NS-12 |
| 3.5 department_task | 唯一致命 3 列、状态 4 值 | 唯一键加 `assignment_id`；状态加 `VOIDED`；补部门字段 | M-20/M-09/B-02 |
| 3.6 worksheet | 无部门字段 | 补 `dept_id/owner_dept_id`、`client_request_id` | B-02 |
| 3.7 三层单据 | 行级快照不全、开票重算、无汇总列 | 行级 `unit_price_snapshot/rule_snapshot/discount`、深拷贝、`allocated_amount/credited_amount` + CHECK、payment 来源字段 | B-08/B-09/M-12/D-05 |
| 3.8 approval_instance | 无 `expected_task_count` | **现行做法**：`expected_task_count` 固化在实例上；**会签 `expected = depts.size()`（一部门一条 `approval_task`，`department_task` 另计）、单审 `expected = 1` 且审批人按 `role` 解析**；唯一键 `uq_instance_open(object_type, object_id, flow_code, node_code)`（非 order_id），在途判定 `PENDING ∪ ESCALATED` | B-05 / M-10 / NB-05 / R-6 / R-7 |
| 3.8 attachment | 多态无归属校验 | +`owner_dept_id/uploaded_by_operator_id/bound_at` + 一次性绑定触发器 + 下载唯一入口 | B-11 |
| 3.8 integration_sync | 键含 version、失败锁死 | 键改业务号、唯一键调整、`attempts/next_retry_at` | B-10 |
| 3.8 audit_log / shortage_alert | DDL 非法 | 主键 `(id, created_at)`、表达式唯一索引 | M-20 |
| 3.10 冲突落库 | 同事务回查（必崩） | SAVEPOINT + ROLLBACK TO + 错误码重试表 + 一致性兜底 | B-06/M-07 |
| 3.11 候选 SQL | `status='IDLE'` 判可用 | 只判 `DISABLED`，其余靠 booking；候选/落库共用窗口函数；返回冲突订单号 | B-12/M-05 |
| 3.12 缺口 SQL | 裸 `::timestamptz`、口径混用 | 显式 `AT TIME ZONE`、`day_range` 统一口径、`fleet/avail` 同基准 | B-07/B-12 |
| **3.15 变更补丁总表（新）** | — | 20 条新增列/约束/视图/触发器清单 | 复审对齐 |
| 4.0/4.3/4.7/4.8/4.9 | 仅标 `scope` | 动作接口统一 `@Action`；幂等键作用域；presign 不接受 owner；preview 接口 | B-03/B-10/B-11 |
| 5.1/5.3 | 单一 scope、SELF 用 userId | `(permCode, resource)` 二元组、`ctx.operatorId`、子资源逐层过滤、原生 SQL scope 片段 | B-01/B-02 |
| **5.4 动作接口归属校验（新）** | — | `ActionGuard`、四条规则、自动化遍历测试 | B-03 |
| 5.3⑤ | — | 新增「详情聚合的子资源过滤」表（6 类子集合各自的 scope 与字段策略） | B-02 |
| 6.1 FSM | 无 S5 出边 | +`ASSIGN_RESUBMIT`、`DISPATCH_REJECTED`，对应 T17a | B-04 |
| 6.2 会签 | `pending=0` 即通过 | `approved = expected_task_count` + `alive` 校验 + ESCALATED | B-05 |
| 6.3/6.5 | 串签守卫、无可达性门禁 | AP-9/AP-11 改结构校验；新增可达性表 | B-08/B-09/B-04 |
| 7.2 上传链路 | 客户端定 owner | 服务端定 key、先上传后绑定、一次性绑定 | B-11 |
| 7.5 Invoice 生成 | 重算 + 必须相等 | 深拷贝 + 结构校验 + 偏差仅提示 | B-08 |
| 8.2/8.3 | SAP 权威含糊、QB 键含 version | D-04 明确系统权威 + 差异审批；QB 键改业务号 + 失败可重试 + pull 提 P0 | M-19/B-10/M-18 |
| 11.2 | T-03 默认 08:00–18:00 | 时段必填、缓冲单向取大、转场矩阵 | M-04 |
| 12 | 测试层次 | +SAVEPOINT/跨时区/并发核销/SELF 绑定/附件绑定/状态机可达性/迁移对象断言 | 复审准入 2~8 |
| 13 | 3 条待确认 | 5 条待决策 + 2 条需求侧修订 + R-09/R-10 | 与评审 §5 对齐 |
| **16 阻断关闭对照表（新）** | — | 12 条逐条证据 | 评审要求 |

### 15.1 v1.2（技术栈变更）逐章差异

| 章节 | v1.1 | v1.2 | 说明 |
|---|---|---|---|
| 文档头 / 0.5 | — | 新增版本、技术栈映射表（13 行） | 本次变更的入口 |
| 1.1 选型总览 | TS 全栈 | Java 11 / Boot 2.7 / MyBatis-Plus / Flyway / Vue 3 / Element Plus / openhtmltopdf | 全部替换 |
| 1.2 架构分层 | NestJS + Prisma | Spring Boot + Filter 链 + MyBatis 拦截器 + `@Scheduled` | 语义等价 |
| 1.3 关键取舍 | 含"为何选 TS/Nest" | 改为"在 Java/Vue 栈内如何取舍"，补"Boot 版本受 JDK 11 限制""失去类型共享的补偿" | 决策依据重写 |
| 2.2 目录结构 | pnpm monorepo | `backend/` 四模块（common/domain/infra/app）+ `frontend/` | 结构重写 |
| 2.3 依赖规则 | Controller 不持 Prisma | Controller 不注入 Mapper + ArchUnit + XML scope 片段自检 | 规则更硬 |
| 3.10 / 3.14 / 5.3 / 5.4 / 6.1 / 6.2 / 7.5 / 8.1 | TS/Prisma 片段 | Java 片段（`OccupiedRange`、`BookingService`、`DataScopeInterceptor`、`ActionAspect`、`OrderFsm`、`CountersignService`、`InvoiceService`、`SapPort`） | 实现层转写 |
| 9.1 部署 | Node 容器 + BullMQ worker | `app.jar` + `job` profile + Nginx 托 Vue 产物 | 部署形态 |
| 11.2 | T-01~T-10 | +T-11（JDK 11 → Boot 2.7 上限）、+T-12（PDF CSS 子集） | 新增约束 |
| 12 测试 | Vitest/Supertest | JUnit 5/MockMvc/Testcontainers + Vitest/Playwright | 工具替换 |
| 16 | M-20 行按 Prisma 描述 | 改为 Flyway 收敛 | 与 3.14 一致 |

> 第 3/4/5/6/7/8/10 章中**未被上述条目覆盖的内容与 v1.1 完全一致**（表结构、接口语义、权限与审批规则、集成边界、分期计划）。

### 15.2 v1.3（第二轮复审关闭）逐章差异

| 章节 | 改动 | 关联 |
|---|---|---|
| 文档头 / 0.6 | 版本、修订依据、NB 一览表 | 本轮入口 |
| 2.3 依赖规则 | 新增第 7 条（触发器唯一写入方）、第 8 条（安全边界用 PG 权限表达、`SECURITY DEFINER` 必带 `search_path`） | 放行 #13、NB-06 |
| 3.3 `pricing_rule` | 写入走 `sp_pricing_rule_add`（DEFINER）、封口带 `code = NEW.code`、排他约束按 code 分片、自检行为化 | NB-06 |
| 3.4 `pump` | 删除可写 `status`，新增 `admin_status`；三概念分离表；守卫三档（NI-08）；日志加 `event_type` | NI-07 / NI-08 |
| 3.5 `assignment` | booking 列改**可空 + `ck_assignment_booking_required`**；`work_date` 基准改 `window_start_at`；新增 `seq_no/is_relay` + `UNIQUE(requirement_id,pump_id,seq_no)`；新增 `buffer_*` 快照 | NB-03 / NI-03 / NI-09 / NI-13 |
| 3.5 `rental_order` | `owner_dept_id` 语义改为"当前待办部门"，会签期间置 NULL | NB-01 |
| 3.7 `invoice` | 表级 `CHECK (allocated + credited <= total)`；开票守卫覆盖**全部**已审施工單 | NI-05 / NI-04 |
| 3.8 `approval_instance` | `uq_instance_open` 改**对象维度** + NULL 哨兵；`EXPIRED` 口径与重派路径；NI-12 粒度统一 | NB-05 / NB-02 / NI-12 |
| 3.8 `attachment` | `owner_dept_id` 改可空 + `ck_attachment_binding`；绑定由 owner 反查；列表/下载谓词写法 | NB-07 |
| 3.8 `field_change_log` | 主键 `(id, created_at)`；**触发器唯一写入方** + 会话变量传 reason；加 `source/event_seq` | NI-10 / NI-11 |
| 3.9 索引与分区 | 两张分区表主键规则统一；分区预建纳入 `SchemaGuard` | NI-10 |
| 3.14 迁移与自检 | 自检扩为 15 个对象 + **3 条行为式断言**（分区主键、`sp_pricing_rule_add`、`attachment` CHECK） | NB-06 / NB-07 / NI-10 |
| 5.1 范围枚举 | `SELF` 拆为 `SELF_OPERATOR` / `SELF_CREATED`，新增 `DEPT_CUSTOMER`；`DEPT_DOWNSTREAM` 语义改写 | NI-01 / NI-14 / NB-01 |
| 5.3 `buildWhere` | 外勤顶部短路（NI-15）；`DEPT_DOWNSTREAM` **去 dept 交项**改任务驱动；SELF 两路实现 | NB-01 / NI-01 / NI-15 |
| 5.4 `ActionAspect` | 归属谓词抽为 `OwnershipPredicates`（Guard/Service 共用）；代审分支 `ADMIN ∨ 原审批人` + `proxy_reason` 必填 | NI-02 |
| 6.1 迁移表 | `REBUILD_DEPT_TASKS` → `REBUILD_DEPT_TASKS_UPSERT` | NB-04 |
| 6.2 会签 | `decide` 主事务 + `markEscalated` 独立事务；驳回**全量 VOID**；建实例 upsert；`Counts` 口径含 `EXPIRED` | NB-02 / NB-04 |
| 7.2 移动端 | 拍照链路改为**建单 → 绑照片 → 提交**三步；绑定接口幂等；队列按三步一个幂等单元 | NI-16 |
| 8.3 QuickBooks | 同步方向改"P0 = 银行流水 CSV + 匹配；P1 = QBO pull" | NI-06 |
| 10 分期 | M5 交付物补"银行流水 CSV 导入与匹配"及验收锚点 | NI-06 |
| 12 测试 | 新增 5 个定点用例；scope 矩阵改"正反成对"断言；补代审用例 | 放行 #15 / NI-17 / NI-02 |
| 17 / 18 | 新增 NB 关闭对照表、放行条件逐条对照 | 本轮 |

### 15.3 v1.4（第三轮定点修订）逐章差异

| 章节 | 改动 | 关联 |
|---|---|---|
| 0.7 | 新增本轮修订说明与分组表 | 入口 |
| 3.4 `maintenance_order` | `planned_start/planned_end` 在 `OPEN` 状态必填 | NS-16 |
| 3.5 `assignment.seq_no` | 去 `DEFAULT 1`，改服务端 `max+1`，客户端不得传 | NS-12 |
| 3.5 `department_task` | 删除部分索引，指向 6.2 的全量索引 + `COALESCE` 哨兵 | NC-06/07 |
| 3.5 M-07 注 | `buffer_*` 改为"派工时点快照" | NS-11 |
| 3.7 `invoice` | `CHECK (total > 0)`；`invoice_no` 全表唯一 | NC-12、NS-14 |
| 3.7 `credit_note` | `CHECK (amount > 0)` + 应用层上限断言 | NS-13 |
| 3.8 `alive` SQL | `EXPIRED` 不再算存活，补 `expired/total` 计数 | NC-03 |
| 3.8 绑定窗口 | 去掉 24h 时间窗，改"未绑定即可绑 + 7 天清理" | NS-15 |
| 5.3 `DataScopeInterceptor` | 占位符 + 参数、`clone` 语句、`update` 也拦截、施工單经 `assignment`、`DEPT_CUSTOMER` 只用 `customer.dept_id`、`declaredRefs` 元数据校验 | NC-02/08/09 |
| 6.2 `decide` | 驳回只 VOID `PENDING`；`ESCALATED` 专用错误码 | NC-05、NC-01 |
| 6.2 `resumeFromEscalated` | 新增；`markEscalated` 补 outbox 事件 | NC-01 |
| 6.2 `open` | 拆会签/单审两入口，维度取自 `cmd` | NC-04 |
| 6.2 唯一索引 | `COALESCE(assignment_id, 哨兵)` | NC-06/07 |
| 11.1 A-15 | 删"支持 0 元 Invoice" | NC-12 |
| 12 测试 | 新增 3 条断言（`escalate-resume`、`expired-must-escalate`、`scope-column-exists`） | 放行 #15 |
| 13 / 0.4 / 19 | T17a 阻塞项标"已同步"并移出阻塞清单 | NC-13 |
| 16.1 | M-07 / M-10 行改现行做法 | NC-14 |
| 18 | 表头加"证据"要求；4 行改为"v1.4 补齐 NC-xx" | 评审 §5 第 3 句 |
| 20 | 新增 NC/NS 定点对照（含 diff 位置） | 本轮 |

---

## 16. 阻断关闭对照表（B-01 ~ B-12）

> 「证据」列即复审准入清单要求的证据形式（差异说明 / 章节行号 / 测试用例名）。行号为 v1.1 文件行号量级，复审以章节号为准。

| 编号 | 评审问题（摘要） | v1.1 关闭做法（关键实现） | 修改后章节 | 证据 / 验收方式 |
|---|---|---|---|---|
| **B-01** | `app_user.id` 与 `operator.id` 混用，SELF 范围失效甚至横向越权 | ① `app_user.operator_id` FK + `uq_app_user_operator` 部分唯一；② `ScopeContext.operatorId` 参与 SELF 谓词（本人开机 OR 本人作駁喉工）；③ 无绑定即 `403 SEC_NO_OPERATOR_BINDING`，**禁止降级 DEPT**；④ `operator.status=DISABLED` 联动禁用账号 | 3.2、3.4、5.1、5.3①、5.3④ | `rbac/self-binding.spec.ts`：空绑定 403；绑定后仅见本人派工与駁喉工任务 |
| **B-02** | 核心单据表无部门字段；SELF 在订单上退化为 DEPT；详情聚合未按子资源过滤 | ① 8 张表补齐 `dept_id/owner_dept_id`（NOT NULL，CI 列存在性断言）；② scope 解析改 `(permCode, resource)` 二元组，外勤账号白名单走 SELF；③ `DEPT_DOWNSTREAM` 增加**订单状态白名单**；④ 详情 6 类子集合各自 scope + `field_policy`，单测断言每条 SQL 都带 scope 片段 | 3.0、3.5、3.6、3.7、5.1、5.3①⑤ | `rbac/scope.e2e.ts` 矩阵（8 角色 × 4 scope × 5 资源）；`rbac/detail-children.spec.ts` 断言子集合 scopeWhere 注入 |
| **B-03** | 审批/发票/报价动作接口未校验任务与单据归属（IDOR） | ① 所有动作路由 `@Action`，启动自检缺注解即拒绝启动；② 取对象带 `assigneeId/ownerDeptId/status` 条件，取不到 403；③ 代审仅 `ADMIN` + `proxyReason` + `original_assignee_id`；④ 审计 `actor_id` 恒为真实操作者 | 4.0、4.7、4.8、5.4、6.2、6.3 | `rbac/action-ownership.spec.ts` 遍历全部 `:id` 动作路由，三种越权身份均 403 |
| **B-04** | S5 无出边，部门驳回后流程死角 | ① 新增 `ASSIGN_RESUBMIT (S5→S5)`，效果：作废旧 AP-2、重建四部门任务、开新一轮会签、`round_no+1`、`reroute_count+1`；② 补 `DISPATCH_REJECTED (S6→S5)` 使闭环显式；③ 对应需求新增 T17a | 0.4.2、4.3、6.1、6.5 | 可达性 CI：每个非终态 ≥1 出边、T01–T40+T17a 全覆盖；`workflow/resubmit.spec.ts` 驳回后重提可回到 S6 |
| **B-05** | 会签用 `PENDING=0` 判定，`VOIDED` 可致漏签放行 | ① 判定改 `approved = expected_task_count`；② `expected_task_count` 建实例时固化；③ `alive < expected` 时**不得 APPROVED**，转 `ESCALATED` 并告警；④ `VOIDED` 既不分子也不分母 | 3.8、6.2 | `workflow/countersign-void.spec.ts`：4→3 alive 时不放行；正常情况下 4/4 才进 S7 |
| **B-06** | 23P01 后同事务回查必被 25P02 拒绝 | ① 插 booking 前 `SAVEPOINT sp_booking`；② 捕 23P01 → `ROLLBACK TO SAVEPOINT` → 再回查冲突并写审计 → 抛 409；③ 补 `40001/40P01` 指数退避重试（`withRetryableTx`）；④ CI 断言"捕 23P01 必先 ROLLBACK TO" | 3.10（步骤 2–3 + SQLSTATE 表） | `dispatch/savepoint.spec.ts`：并发冲突返回 409 且含冲突订单号，日志无 25P02 |
| **B-07** | 占用窗口/缺口按会话时区隐式换算，夜间与跨日错位 | ① 连接串 `options=-c timezone=UTC`；② `date+time→timestamptz` 只经 `toOccupiedRange()`，SQL 显式 `AT TIME ZONE 'Asia/Hong_Kong'`；③ `order_requirement.window_start_at/end_at` 权威列 + `work_date` CHECK；④ `time_to <= time_from` 表跨零点；⑤ 禁裸 `::timestamptz`（CI 正则） | 3.0、3.5、3.10、3.12 | `timezone/occupied-range.spec.ts`：夜间 22:00–02:00 归属正确；UTC 与 HKT 双跑一致 |
| **B-08** | Invoice 用当前规则重算并要求相等 → 规则一改永远开不出票 | ① Invoice 行 = 销售订单行**深度拷贝**（`unit_price_snapshot/rule_snapshot/discount/amount` 原样）；② `reconcile` 只校验「行集合一致 + 行内自洽 + 合计一致」；③ 重算仅用于 `GET /invoices/preview` 偏差提示；④ `pricing_rule` 只增不改 | 3.0、3.7、7.5、6.3 | `billing/invoice-snapshot.spec.ts`：切换规则版本后历史单仍可开票且金额不变；构造结构差异时抛 `BIZ_422` |
| **B-09** | 核销无行锁与汇总约束，并发可超额核销 | ① `invoice.allocated_amount/credited_amount`、`payment.allocated_amount` + CHECK；② 事务内按 id 升序 `FOR UPDATE` 锁两行后累加；③ 汇总列为唯一余额来源；④ 冲销回落汇总列，禁物理删除 | 3.7、4.7、6.3 | `billing/allocation-concurrent.spec.ts`：两并发核销一成一败；CHECK 拦截越界 |
| **B-10** | QB 幂等键含 `version` 导致重复入账；失败记录锁死重试 | ① 键改 `qb:invoice:<invoice_no>` / `qb:payment:<payment_no>`；② 唯一键 `(system, entity_type, entity_id, idempotency_key)`；③ 仅 `SUCCESS` 命中返回首次结果，`FAILED/PENDING` 原地重试（`attempts/next_retry_at`）；④ 支持手动重触发；⑤ pull 提 P0 + `external_id` 去重 | 3.8、4.7、8.3 | `integration/qb.spec.ts`：二次同步不新增外部单；FAILED 后可重试成功 |
| **B-11** | 附件多态归属无鉴权，`ownerType` 由客户端决定，可越权挂载/读取 | ① presign 不收 owner、key 服务端生成；② `attachment.owner_dept_id/uploaded_by_operator_id/bound_at`，绑定条件 `uploaded_by=本人 AND owner_type IS NULL`；③ 绑定后不可改挂（触发器）；④ 下载唯一入口 + `assertInScope`；⑤ magic bytes/mime 白名单 | 3.8、4.9、5.3⑤、7.2 | `files/attachment-binding.spec.ts`：二次绑定 403、他人附件不可挂、跨部门下载 403 |
| **B-12** | 用瞬时 `pump.status` 判未来可用性，且与 booking 双真源 | ① `ok_v01` 只判 `<>'DISABLED'`；② 时间可用性一律由 `resource_booking` 判定；③ `pump.status` 改 `v_pump_live_status` 派生展示态；④ 一致性守卫（MAINTENANCE ⟺ 未释放 MAINTENANCE booking）；⑤ 缺口 `fleet_qty/avail_qty` 同基准 | 3.4、3.11、3.12 | `dispatch/pump-availability.spec.ts`：今日作业车明日可选；当前空闲但明日排满不可选；改 `pump.status` 不影响结果 |

### 16.1 同步处理的重要问题（M 系列）

| 编号 | 问题 | v1.1 做法 | 章节 |
|---|---|---|---|
| **M-04** | 缓冲双向叠加 + 默认时段使单车日容量退化为 1 单 | 缓冲**单向取大**（默认 30 分钟，优先取 `site_transfer_matrix`）；`occupied` 只存不含缓冲的实际窗口，缓冲只作快照用于相邻间距判定；时段**必填**（默认取地盤进场窗）；冲突两级：**实重叠硬阻断（不可覆盖）**、**间距不足默认 409（仅 Operation 负责人填原因放行并留 WARN_SLOT_TIGHT/override_reason）** | 3.5（M-04 注③）、3.10 步骤 1、11.2 T-03 |
| **M-07** | `assignment` 与 `resource_booking` 双写无运行时保障 | booking 为唯一时段真源；`assignment` 只存两个 `booking_id`（NOT NULL/UNIQUE/FK）；触发器 `trg_assignment_booking_guard` + 每日一致性任务 | 3.5 assignment 注、3.10 一致性兜底、3.15 #5~#7 |
| **M-10** | `approval_instance` 缺"每节点单活实例"约束 | `uq_instance_open(order_id, flow_code, node_code) WHERE status='PENDING'` + 建实例幂等（命中返回既有实例） | 3.8、6.2 |
| **M-12** | 快照字段不完整、`pricing_rule` 可原地改、折扣跨层断裂 | 行级 `unit_price_snapshot/rule_snapshot(jsonb)/discount_amount`；单头 `price_rule_snapshot_id`；`finance_sales_order.discount_amount`；`pricing_rule` 只增不改（触发器封口 + 收回 UPDATE 权限） | 3.3、3.7、6.3 |
| **M-20** | ORM 自动建表与手写 DDL drift；三处 DDL 无法执行 | v1.2 改用 **Flyway 单一 DDL 入口**（无 ORM schema sync），drift 风险结构性消除；迁移后 `SchemaGuard` 断言 12 个扩展对象；`audit_log` PK 改 `(id, created_at)`；`shortage_alert` 改表达式唯一索引；`department_task` 唯一键纳入 `assignment_id` | 3.8、3.14、3.15 #8/#17/#18 |

### 16.2 未在本次范围内关闭的评审条目（明确声明，避免误读为"已全部处理"）

| 条目 | 状态 | 说明 |
|---|---|---|
| M-01、M-02、M-03、M-14、M-15、M-16、M-17、M-18、M-19、M-21 | 部分采纳 | 与 B-01~B-12 同段落者已顺带修订（如 M-03 原生 SQL scope、M-14 审计触发器、M-16 信封加密、M-18 QB pull 提 P0、M-19 SAP 差异审批、M-21 SLA 扫描），**其余细节留待进入对应模块开发前定稿** |
| M-05、M-06、M-08、M-09、M-11、M-13 | 部分采纳 | M-05（候选/落库同窗口）与 M-09（驳回置 `VOIDED`、状态白名单）已随 B-12/B-02 关闭；M-06/M-08/M-11/M-13 未展开，列入下一轮 |
| S-01 ~ S-10 | 未逐条处理 | S-02（幂等键作用域）、S-09（物化视图刷新）已在相关段落带过；其余留待性能与可验收性专项 |

> 本表用于如实标注修订边界：**第一轮 12 条阻断 + 第二轮 7 条新阻断（NB-01~NB-07）共 19 条全部关闭**；21 条重要问题中 5 条（M-04/M-07/M-10/M-12/M-20）按要求同步关闭；第二轮 NI-01~NI-17 全部处理（见 §18）。




---

## 17. NB 关闭对照表（NB-01 ~ NB-07，第二轮复审）

| 编号 | 复审指出的缺陷 | v1.3 关键做法 | 位置 | 可验证证据 |
|---|---|---|---|---|
| **NB-01** | `DEPT_DOWNSTREAM` 与 `dept` 条件取 `AND`，订单 `dept_id/owner_dept_id` 永不为下游部门 → 拖车/大楼/散喉/仓库**全部看不到订单**；AC-19 只断言"不可见"故假通过 | ① 谓词改为**纯任务驱动**：`EXISTS(department_task WHERE order_id=o.id AND dept_code=ctx.deptCode AND status IN ('PENDING','CONFIRMED','REJECTED')) AND o.status IN (下游白名单)`，**去掉 dept 交项**；② "本部门创建也可见"若需要则用 **`OR`** 单列一条 `own` 规则，绝不与任务条件 `AND`；③ `rental_order.owner_dept_id` 语义收敛为"当前待办部门"，会签期间置 NULL，多值责任由 `department_task.owner_dept_id` 承担；④ 测试补**正向断言**（拖车部必须查到 1 条 `DISPATCHED`，且子集合只含本部门） | 5.1、5.3、3.5、12 | `rbac/downstream-visible`：正向 1 条 + 反向 1 条 |
| **NB-02** | 写 `ESCALATED` 后立即 `throw` → 同事务回滚，实例仍 PENDING、告警丢失、审批被吞 | ① 主事务只做"任务 APPROVED + 计数 + 推进"；② `alive < expected` 时**先提交主事务**，再由 `@Transactional(propagation=REQUIRES_NEW)` 的 `markEscalated()` 写 `ESCALATED` + 告警 + 通知 + outbox；③ 接口按 `instanceStatus` 返回并明示"您的审批已记录"；④ `EXPIRED` 口径固定 `IN ('APPROVED','PENDING','REJECTED')`，落入 `alive < expected` → **唯一出口 `POST /approvals/instances/:id/resume`**（`/reassign` 为同义别名）：实例 `ESCALATED→PENDING` + 重派 + `repair_count+1` | 6.2、3.8、4.7 | `workflow/escalate-rollback`：实例=ESCALATED、告警存在、审批未丢、返回 409 |
| **NB-03** | booking 两列 `NOT NULL` 与"DRAFT 不落 booking"互斥 → 草稿无法插入 | ① 两列改**可空**；② 新增 `ck_assignment_booking_required`：`status='DRAFT' OR (两列均非空)`；③ 触发器 `trg_assignment_booking_guard` 继续校验 booking 归属与状态；④ 草稿 TTL（24h 提醒 / 72h 自动 `CANCELLED`），避免长期占位；⑤ 迁移顺序固定"加列可空 → 回填 → 加 CHECK" | 3.5、3.15 #5 | `dispatch/draft-without-booking`：DRAFT 可插、转 PENDING_REVIEW 被 CHECK 拒、TTL 生效 |
| **NB-04** | 驳回只 VOID `CONFIRMED`，`PENDING/REJECTED` 残留仍占唯一索引 → 首次重提 `23505` | ① 驳回分支**全量作废**：`PENDING/CONFIRMED/REJECTED → VOIDED`（含 `department_task`）；② 重建改**幂等 upsert**：唯一键 `uq_dept_task_natural` 不加 status 过滤，`VOIDED/CANCELLED` 行**复活**（重置状态 + 清确认痕迹 + `round_no+1`），0 行受影响才 INSERT；③ 动作名改 `REBUILD_DEPT_TASKS_UPSERT`；④ 用例覆盖"驳回→重提→再驳回→再重提"两轮 | 6.2、6.1、3.5 | `workflow/rebuild-twice`：两轮无 23505 |
| **NB-05** | `uq_instance_open(order_id, ...)` 使一单多派工时 AP-7 实例互斥，第二张施工單无法提交 | 唯一键改**对象维度**：`(object_type, COALESCE(object_id, 哨兵uuid), flow_code, node_code) WHERE status='PENDING'`；`order_id` 降为查询冗余列（保留 `IDX(order_id,status)`）；`NULL` 用固定哨兵避免唯一索引中互不相等 | 3.8、6.2 | 一单两派工 → 两张施工單各自建 AP-7 实例并通过 |
| **NB-06** | 收回 `UPDATE` 权限后 invoker 触发器封口必然 `42501`；且只封 `code='DEFAULT'` 致 NIGHT/HOLIDAY 重叠 | ① 写入唯一入口改存储过程 `CALL sp_pricing_rule_add(...)`（`SECURITY DEFINER`，owner=`evr_rule_owner`，`SET search_path`），应用账号仅 `SELECT`；② 兜底触发器同样 `SECURITY DEFINER` 且封口条件带 `code = NEW.code`；③ 排他约束按 `(code, 区间)` 分片；④ 自检改为**以应用账号实际插入一条**并断言旧行已封口 | 3.3、3.14、2.3 | `pricing/rule-append`：应用账号插入成功、旧行封口、多 code 不报 23P01 |
| **NB-07** | `attachment.owner_dept_id NOT NULL` 与"上传时未绑定"互斥；填上传者部门会导致归属错误 | ① 改**可空**；② `ck_attachment_binding`：未绑定态四列全空 / 已绑定态四列全非空，中间态不可能存在；③ 绑定事务内**由 owner 反查**写 `owner_dept_id`（`ORDER→order.dept_id` 等），禁止客户端或上传者部门填入；④ 列表/下载谓词 = `owner_dept_id = ctx.deptId OR (owner_type IS NULL AND uploaded_by = ctx.userId)` | 3.8、4.9、7.2 | `attachment-binding`：未绑定可插、非法中间态被拒、绑定后可按部门检索 |

**NI 项处理摘要（12 条与正确性直接相关）**

| NI | 处理 | 位置 |
|---|---|---|
| NI-01 | `SELF` 拆 `SELF_OPERATOR`（`ctx.operatorId`）与 `SELF_CREATED`（`created_by`），销售 SELF 不再 403 | 5.1、5.3 |
| NI-02 | 归属谓词抽 `OwnershipPredicates`，Guard 与 Service 共用；代审 = `ADMIN ∨ originalAssignee`，`proxy_reason` 必填，`actor_id` 恒为真实操作者 | 5.4、6.2 |
| NI-03 | `work_date` 校验基准改 `window_start_at`，并与 `order_requirement.work_date` 直接比对（凌晨单不再误拒） | 3.5 |
| NI-04 | 开票守卫覆盖"全部非取消派工的施工單"，缺单返回清单；`assertStructure` 增"SO 行覆盖全部已审施工單" | 3.7、7.5 |
| NI-05 | `CHECK (allocated_amount + credited_amount <= total)` 表级不变式 | 3.7 |
| NI-06 | QB P0 改为"银行流水 CSV + 匹配"，QBO pull 降 P1；M5 交付物与验收锚点同步 | 8.3、10 |
| NI-07 | 删除可写 `pump.status`，拆 `admin_status`（可写）/ `resource_booking`（唯一真源）/ `v_pump_live_status`（派生只读） | 3.4 |
| NI-08 | 守卫三档：`DISABLED`+当日或更早 booking 才告警；未来 booking 只出"待改派清单" | 3.4 |
| NI-09 | `assignment` 增 `buffer_*` 快照列，`v_assignment` 补 `buffer_before_min/buffer_after_min`，字段只增不减 | 3.5、3.15 #6 |
| NI-10 | `field_change_log` 主键 `(id, created_at)`；自检对**全部分区表**断言主键含分区键 | 3.8、3.9、3.14 |
| NI-11 | 触发器唯一写入方，应用只 `SET LOCAL app.change_reason/request_id` | 3.8、2.3 |
| NI-12 | `expected_task_count` 以 `approval_task` 条数为唯一口径；`department_task` 仅执行记录；详情返回 `x/y` | 3.8、6.2 |
| NI-13 | 新增 `seq_no` + `UNIQUE(requirement_id, pump_id, seq_no)`，落地 X-09 又可表达接力 | 3.5 |
| NI-14 | 新增 `DEPT_CUSTOMER` 范围，销售可按客户归属看发票/收款 | 5.1、4.7 |
| NI-15 | `isFieldWorker()` 在 `buildWhere` **顶部统一短路**，任何资源只走 SELF_OPERATOR | 5.3 |
| NI-16 | 移动端固定三步（建单→绑照片→提交），队列按三步一个幂等单元 | 7.2、7.3 |
| NI-17 | scope 测试改"每个取值正反成对断言" | 12 |

---

## 18. 放行条件逐条对照（#1 ~ #15）

> **v1.4 说明**：第三轮复审指出本节"15 个 ✅ 里 4 个不成立，根因是对照表由实现者自填"。v1.4 起本表**每行必须挂"可由 CI 复现的证据"**（用例名 + 断言），无证据支撑的行一律标 ⏳，不再标 ✅。

| # | 放行条件 | v1.3 状态 | 落地位置与可验证方式 |
|---|---|---|---|
| 1 | `DEPT_DOWNSTREAM` 谓词重构 | ✅ 关闭 | 5.3 `downstreamWhere()` 去 dept 交项；`owner_dept_id` 语义在 3.5 与迁移注释一致；`rbac/downstream-visible` 正反各一条 |
| 2 | `ESCALATED` 与审批提交分离事务 | ✅ 关闭（v1.4 补齐 NC-01/NC-03） | 6.2 `decide()` + `markEscalated(REQUIRES_NEW)` + **`resumeFromEscalated()`**；3.8 `alive` SQL 与正文同口径；证据：`workflow/escalate-rollback`、**`workflow/escalate-resume`**、**`workflow/expired-must-escalate`** |
| 3 | `assignment` booking 列"可空 + 状态 CHECK" | ✅ 关闭 | 3.5 `ck_assignment_booking_required` + 触发器共存；3.15 #5 已同步改写；`dispatch/draft-without-booking` |
| 4 | 驳回全量 VOID + 重建 upsert | ✅ 关闭（v1.4 收窄为"任务只 VOID PENDING"） | 6.2 `voidPendingOf`（approval_task）+ `voidAllOf`（department_task）+ `reviveOrInsert`；6.1 动作改名；证据：`workflow/rebuild-twice` |
| 5 | `uq_instance_open` 改对象维度 | ✅ 关闭（v1.4 补齐 NC-04） | 3.8 索引（含 NULL 哨兵）；6.2 **`openCountersign/openSequential` 全部维度取自 cmd**；证据：一单两派工两张 AP-7 实例均通过 |
| 6 | `pricing_rule` 封口改 `SECURITY DEFINER` | ✅ 关闭 | 3.3 `sp_pricing_rule_add` + 触发器 SQL + `code=NEW.code`；3.14 行为式自检；`pricing/rule-append` |
| 7 | `attachment.owner_dept_id` 可空 + 完整性 CHECK | ✅ 关闭 | 3.8 `ck_attachment_binding` + 反查写入规则；5.3 谓词含"未绑定仅上传者可见" |
| 8 | `SELF` 语义拆分 | ✅ 关闭（v1.4 补齐 NC-02） | 5.1 两个范围值 + 5.3 两路实现（施工單经 `assignment` 关联、`DEPT_CUSTOMER` 只用 `customer.dept_id`）；证据：`rbac/scope-column-exists` |
| 9 | 代审双门口径统一 | ✅ 关闭 | 5.4 `OwnershipPredicates.task()` 共用；`proxy_reason` 必填；12 章补代审用例 |
| 10 | 金额两条不变式 | ✅ 关闭 | 3.7 表级 CHECK；3.7/7.5 开票守卫覆盖全部施工單 |
| 11 | 快照/视图出参不减少 | ✅ 关闭 | 3.5 `buffer_*` 快照 + `v_assignment` 字段清单；3.15 #6 写明"只增不减" |
| 12 | 时区与日期基准 | ✅ 关闭 | 3.5 `work_date` 对齐 `window_start_at` / 需求行日期；3.10 `toOccupiedRange` 唯一出口；双时区双跑用例 |
| 13 | 触发器唯一写入方原则 | ✅ 关闭 | 2.3 第 7 条为审查项；`field_change_log` 单写；`pricing_rule`/`assignment`/`attachment` 三处边界在 3.3/3.5/3.8 写明 |
| 14 | 文档自洽 | ✅ 关闭（v1.4 清理 NC-12/13/14/NS-11） | A-15 删"0 元票"且 3.7 改 `CHECK (total > 0)`；§13 第 6 条与 §19 改"已同步（需求 v1.2 含 T17a）"；§16.1 M-07/M-10 改为现行做法；§3.5 M-07 注改为"buffer 为快照" |
| 15 | 测试补齐 | ✅ 关闭 | 12 章新增 5 个用例表 + scope"正反成对"断言；全部要求在 Testcontainers 上跑绿 |

> **v1.4 追加规则**：本节所有 SQL 片段（`alive` 计数、`uq_dept_task_natural`、`ck_*`）**必须被集成测试直接引用执行**，不允许"正文一份、测试另一份"——第三轮的 3 条阻断全部属于"文档说做了、代码做不到"，根因就在这里。
>
> **放行判定**：#15 现为 8 个用例（原 5 + NC-01/NC-03/NC-02 三例），全部在 Testcontainers 上跑绿后，按 `review-v1.3.md` §4 的边界解除 M2/M3/M4 冻结。

---

## 19. 未关闭项与仍需产品动作

| 项 | 状态 | 说明 |
|---|---|---|
| ~~`requirements.md` 缺 T17a~~ | ✅ 已关闭 | 需求 v1.2 已登记 `T17a` 与 `S5→S5`（NC-13），技术方案 §6.1 与其编号一致 |
| D-04 SAP 金额权威 | ⚠️ 待产品 | 现按"系统内报价为唯一权威 + 差异需销售部负责人审批"实现（`sap_amount_diff`），决策文件未覆盖 |
| NS-05/NS-07/NS-08 等建议项 | ⏸ 未处理 | 属措辞与排版类，已在 §15.2 登记，不影响放行 |
| 第二轮 NI 中涉及测试脚本命名的部分 | ✅ 已处理 | 用例名以"逻辑名"给出，实际类名按 Java 规范落地 |

---

## 20. v1.4 定点修订对照（NC-01 ~ NC-09 + 清理项）

> 供第三轮签字逐条核对；「证据」列对应 §12 的用例名。

| 编号 | 处置 | 修改位置（章节 / 代码块） | 关键语句 | 证据 |
|---|---|---|---|---|
| **NC-01** | 已关闭 | 6.2 `CountersignService`（新增 `resumeFromEscalated`）、6.2 `decide` 前置校验、6.2 关键保证表 | `ESCALATED→PENDING`；`findExpiredOrOrphan` 重派并保留 `original_assignee_id`；`repair_count+1`；`decide` 对 `ESCALATED` 抛 `BIZ_409_INSTANCE_ESCALATED` 引导先恢复 | `workflow/escalate-resume` |
| **NC-02** | 已关闭 | 5.3 `selfOperator(WORKSHEET)`、`deptCustomer()`、`buildFragment` 后新增的说明段 | 施工單：`EXISTS(assignment a WHERE a.id=w.assignment_id AND (a.operator_id=? OR EXISTS(assignment_hose_worker…)))`；`DEPT_CUSTOMER`：`JOIN customer c ON c.id=o2.customer_id AND c.dept_id=?`；`declaredRefs()` + `information_schema.columns` 启动校验 | `rbac/scope-column-exists` |
| **NC-03** | 已关闭 | 3.8 `alive` SQL 代码块 | `alive = count(*) FILTER (WHERE status IN ('APPROVED','PENDING','REJECTED'))`；增 `expired/total` 两列便于断言 | `workflow/expired-must-escalate` |
| **NC-04** | 已关闭 | 6.2 建实例代码块（整块替换） | `openCountersign(cmd)` / `openSequential(cmd)`；`expectedFromNodes()` 按 `nodes.mode` 推导；`flowCode/nodeCode/depts` 全部取 `cmd`；查重（`findInFlight`）与插入同源 | 一单两派工两张 AP-7 均通过 |
| **NC-05** | 已关闭 | 6.2 `decide` 驳回分支 | `taskMapper.voidPendingOf(instanceId)`（不再 `voidAllOf`）；`department_task` 仍全量作废 | `workflow/rebuild-twice` 断言 `APPROVED` 任务仍在 |
| **NC-06** | 已关闭 | 3.5 `department_task` 表内唯一键行、6.2 `uq_dept_task_natural` | 3.5 行改为"唯一索引只此一份，定义见 6.2"；6.2 注释标注"全库只此一份" | `SchemaGuard` 断言索引数量=1 |
| **NC-07** | 已关闭 | 3.5 唯一键行、6.2 索引与 upsert SQL | `COALESCE(assignment_id, '000…0'::uuid)`；upsert 的 `WHERE` 同步用 `COALESCE` | `workflow/rebuild-twice`（订单级任务不重复生成） |
| **NC-08** | 已关闭 | 5.3 `DataScopeInterceptor`（整块替换） | `ScopeFragment{sql, params}`，片段内 `#{scope.deptCode}`；`SqlRewriter.cloneWithWhere(ms, f)` 产出新 `MappedStatement`；`ParamMaps.merge` 绑定参数 | 并发 20 用户不同部门并发查询不串味（集成用例） |
| **NC-09** | 已关闭 | 5.3 新增「⑥ 写路径的 scope 强制」 | `@Signature(method="update")`；`ScopedRepository.update/delete` 断言 `affected==1` 否则 403；ArchUnit 禁 `updateById` | 越权 `PUT /orders/{id}` → 403 + `audit_log(DENIED)` |
| NC-12 | 已关闭 | 11.1 A-15、3.7 `total` 行 | 删"支持 0 元 Invoice"；`CHECK (total > 0)` | 建 0 元票被 `23514` 拒 |
| NC-13 | 已关闭 | 0.4 未决事项、13 第 6 条两行、19 首行 | 三处改为"`requirements.md` v1.2 已含 T17a/AC-25，已同步" | 文档比对 |
| NC-14 | 已关闭 | 16.1 M-07 行、M-10 行 | 改为"可空 + CHECK + 快照"、"对象维度唯一键" | 文档比对 |
| NS-11 | 已关闭 | 3.5 M-07 注首句 | "buffer 是派工时点快照，非真源" | 文档比对 |
| NS-12 | 已关闭 | 3.5 `seq_no` 行 | 去 `DEFAULT`，服务端 `max(seq_no)+1`，客户端不得传 | 接力段两次派工 `seq_no=1/2` |
| NS-13 | 已关闭 | 3.7 `credit_note` | `CHECK (amount > 0)` + `amount <= total - allocated - credited` | 超额 CN 被拒 |
| NS-14 | 已关闭 | 3.7 `invoice_no` 行 | 全表 UNIQUE，作废保留原号 | 作废后无法复用同号 |
| NS-15 | 已关闭 | 3.8 B-11 规则 2 | 去掉 `created_at > now()-24h`；7 天孤儿清理 | 离线 3 天后补传成功 |
| NS-16 | 已关闭 | 3.4 `maintenance_order` | `CHECK (status<>'OPEN' OR (planned_start IS NOT NULL AND planned_end IS NOT NULL))` | 无时间建单被拒 |

### 20.1 v1.5 签字包（按 `signoff-v1.4.md`）

| 编号 | 级别 | 处置 | 位置 |
|---|---|---|---|
| **R-6** | 阻断 | 会签 `expected = cmd.depts().size()`，与 `TaskPlan.perDept` 同源；`department_task` 仅执行记录不计票；`open()` 构造期断言 `plan.size() == expected` | 6.2 |
| **R-7** | 阻断 | `openSequential` 按 `role` 解析审批人建 1 条 task，不读 `depts`；解析不到 → `BIZ_422_NO_APPROVER_RESOLVED` | 6.2 |
| **R-2** | 重要 | `findInFlight` = `PENDING ∪ ESCALATED`；`reopen` 捕 `23505` → `BIZ_409_INSTANCE_ALREADY_OPEN` | 6.2 |
| **R-4** | 重要 | `Executor.update` 按 `SqlCommandType` 分流：INSERT/SELECT 放行，仅 UPDATE/DELETE 注入，且 `alreadyScoped` 跳过重复 | 5.3 |
| **R-1** | 建议 | §3.8 `EXPIRED` 出口改为调用 `resumeFromEscalated()`（实例回 PENDING + 重派） | 3.8 |
| **R-3** | 建议 | 恢复路由统一 `/resume`，`/reassign` 仅别名；§17 同步 | 3.8、6.2、17 |
| **R-5** | 建议 | 四个片段方法补 `ScopeContext ctx` 形参 | 5.3 |
| NC-14 | 文档 | §16.1 M-07/M-10 改现行做法；§6.1 注 2 改"需求 v1.2 已含 T17a"；§13 两条"第 6 项"合并 | 6.1、13、16.1 |

**本轮未处理（不在 §4 点名范围，留待 M3 开工前）**：NC-10（升级入口改为 outbox + 定时扫描，当前仅 Controller 触发）、NC-11（审批已提交却返回 409，建议改 200/202 + `instanceStatus`）、NC-15（`SET LOCAL` 改 `set_config(..., true)`）、NC-16（`downstreamWhere` 对非 ORDER 资源的别名映射，当前已返回 `1=0` 不会报错）。
