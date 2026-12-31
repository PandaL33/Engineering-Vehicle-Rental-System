-- =====================================================================
-- V8：M3 部门会签与通用审批引擎（tech-design-v1.5 §3.8 / §5.4 / §6.2）
--   1) approval_instance 从「订单轮次」升级为「审批对象维度」：
--      object_type/object_id + flow_code + node_code 为唯一维度（M-10），order_id 仅查询冗余；
--   2) 新增 approval_task：一会签节点每部门一条（NI-12），EXPIRED 既不算通过也不算存活（B-05/NC-03）；
--   3) SLA 超时与升级：sla_due_at / escalated_at / repair_count（F-1504 / NC-01）；
--   4) 审批权限码与种子（approval:read / approval:decide / approval:resume）。
-- 口径：expected_task_count 建实例时固化，会话签判定只比这个数（B-05）。
-- =====================================================================

-- ---------- 1. approval_instance 对象维度化 ----------
ALTER TABLE approval_instance
    ADD COLUMN flow_code            text,
    ADD COLUMN flow_version         int         NOT NULL DEFAULT 1,
    ADD COLUMN object_type          text,
    ADD COLUMN object_id            uuid,
    ADD COLUMN node_code            text,
    ADD COLUMN mode                 text,
    ADD COLUMN quorum               text,
    ADD COLUMN expected_task_count  int,
    ADD COLUMN repair_count         int         NOT NULL DEFAULT 0,
    ADD COLUMN escalated_at         timestamptz;

-- 既有轮次记录（V5/V7）属于「四部门会签」实例，回填对象维度后再收紧非空
UPDATE approval_instance
   SET object_type         = 'ORDER',
       object_id           = order_id,
       flow_code           = 'ORDER_DISPATCH',
       node_code           = 'AP-3~6',
       mode                = 'COUNTERSIGN',
       quorum              = 'ALL',
       expected_task_count = 4,
       status              = CASE status WHEN 'SUBMITTED' THEN 'PENDING'
                                          WHEN 'VOIDED'    THEN 'CANCELLED'
                                          ELSE status END;

ALTER TABLE approval_instance
    ALTER COLUMN flow_code           SET NOT NULL,
    ALTER COLUMN object_type         SET NOT NULL,
    ALTER COLUMN object_id           SET NOT NULL,
    ALTER COLUMN node_code           SET NOT NULL,
    ALTER COLUMN mode                SET NOT NULL,
    ALTER COLUMN quorum              SET NOT NULL,
    ALTER COLUMN expected_task_count SET NOT NULL;

-- 旧约束与新状态机互斥，先删后加
ALTER TABLE approval_instance DROP CONSTRAINT ck_approval_status;
ALTER TABLE approval_instance ADD CONSTRAINT ck_approval_status
    CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED', 'ESCALATED'));
ALTER TABLE approval_instance ADD CONSTRAINT ck_approval_mode
    CHECK (mode IN ('SEQUENTIAL', 'COUNTERSIGN'));
ALTER TABLE approval_instance ADD CONSTRAINT ck_approval_quorum
    CHECK (quorum IN ('ALL', 'ANY'));
ALTER TABLE approval_instance ADD CONSTRAINT ck_approval_expected
    CHECK (expected_task_count > 0);
ALTER TABLE approval_instance ADD CONSTRAINT ck_approval_object_type
    CHECK (object_type IN ('ORDER', 'WORKSHEET', 'INVOICE', 'QUOTATION', 'FINANCE_SALES_ORDER', 'PAYMENT'));

-- 轮次唯一性旧口径（订单维度）会挡住 1 订单 N 施工單，改为对象维度（M-10）
ALTER TABLE approval_instance DROP CONSTRAINT uq_approval_round;
DROP INDEX uq_approval_submitted;

-- M-10：唯一性挂在审批对象维度；NULL 在唯一索引中互不相等，故用哨兵
CREATE UNIQUE INDEX uq_instance_open ON approval_instance (
    object_type, COALESCE(object_id, '00000000-0000-0000-0000-000000000000'::uuid), flow_code, node_code)
    WHERE status = 'PENDING';
-- 同对象同节点同轮次只允许一条（重提递增 round_no，旧轮保留审计）
CREATE UNIQUE INDEX uq_instance_round ON approval_instance (
    object_type, COALESCE(object_id, '00000000-0000-0000-0000-000000000000'::uuid), flow_code, node_code,
    round_no);

COMMENT ON COLUMN approval_instance.expected_task_count IS
    'B-05：建实例时固化的应有审批数，会签判定只比这个数；department_task 不参与计数（NI-12）';
COMMENT ON COLUMN approval_instance.round_no IS '派工轮次：驳回后 +1，旧实例保留供审计';

-- ---------- 2. approval_task（一会签节点每部门一条） ----------
CREATE TABLE approval_task (
    id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id           uuid        NOT NULL REFERENCES approval_instance (id) ON DELETE CASCADE,
    node_code             text        NOT NULL,
    dept_code             text,
    assignee_id           uuid        NOT NULL REFERENCES app_user (id),
    original_assignee_id  uuid        REFERENCES app_user (id),
    status                text        NOT NULL DEFAULT 'PENDING',
    decision_note         text,
    decided_at            timestamptz,
    decided_ip            text,
    decided_device        text,
    is_proxy              boolean     NOT NULL DEFAULT false,
    proxy_reason          text,
    sla_due_at            timestamptz,
    notified_at           timestamptz,
    escalated_at          timestamptz,
    created_at            timestamptz NOT NULL DEFAULT now(),
    created_by            uuid,
    updated_at            timestamptz NOT NULL DEFAULT now(),
    updated_by            uuid,
    version               int         NOT NULL DEFAULT 0,
    CONSTRAINT ck_approval_task_status
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'VOIDED', 'EXPIRED')),
    -- 代审必须说明原因，非代审不得留原因（可审计性）
    CONSTRAINT ck_approval_task_proxy
        CHECK ((is_proxy = false AND proxy_reason IS NULL) OR (is_proxy = true AND proxy_reason IS NOT NULL))
);
CREATE INDEX idx_task_instance ON approval_task (instance_id);
CREATE INDEX idx_task_assignee ON approval_task (assignee_id, status);
CREATE INDEX idx_task_dept ON approval_task (dept_code, status);
CREATE INDEX idx_task_sla ON approval_task (status, sla_due_at);
-- 一会签节点每部门一条（作废后可重建，故排除 VOIDED）
CREATE UNIQUE INDEX uq_task_instance_dept ON approval_task (instance_id, dept_code)
    WHERE status <> 'VOIDED';

COMMENT ON TABLE approval_task IS '审批任务：会签节点每部门一条；department_task 仅作执行记录（NI-12）';
COMMENT ON COLUMN approval_task.status IS 'EXPIRED 既不算通过也不算存活，出现即落入 alive < expected 升级分支（B-05）';

-- department_task 反向指向审批任务（执行记录，不参与会签计数）
CREATE INDEX idx_dept_task_approval ON department_task (approval_task_id);
ALTER TABLE department_task
    ADD CONSTRAINT fk_dept_task_approval FOREIGN KEY (approval_task_id) REFERENCES approval_task (id);

-- ---------- 3. 审批权限码（§5.2） ----------
-- 审批人＝各部门负责人；恢复（resume）仅负责人与管理者
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, 'SELF_CREATED'
FROM role r
CROSS JOIN (VALUES ('approval:read'), ('approval:decide')) AS p (perm_code)
WHERE r.code IN ('OPS_HEAD', 'TOW_HEAD', 'BLD_HEAD', 'HOSE_HEAD', 'WH_HEAD')
ON CONFLICT (role_id, perm_code) DO NOTHING;

INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, 'approval:resume', 'DEPT'
FROM role r
WHERE r.code IN ('OPS_HEAD', 'TOW_HEAD', 'BLD_HEAD', 'HOSE_HEAD', 'WH_HEAD')
ON CONFLICT (role_id, perm_code) DO NOTHING;

INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, 'ALL'
FROM role r
CROSS JOIN (VALUES ('approval:read'), ('approval:decide'), ('approval:resume')) AS p (perm_code)
WHERE r.code = 'ADMIN'
ON CONFLICT (role_id, perm_code) DO UPDATE SET scope = 'ALL', updated_at = now();
