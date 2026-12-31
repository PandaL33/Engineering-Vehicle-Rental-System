-- =====================================================================
-- V5：复审整改
--  1) 审批轮次（AC-25：T17a 重提轮次递增、作废旧轮）
--  2) 派工实质变更计数（重提必须有变更，禁止 S5 原样提交）
--  3) 地盤转场矩阵（M-04：缓冲单向取大，服务端计算，客户端不得传入）
--  4) 散喉部需要 operator:read 才能实派駁喉工
-- =====================================================================

-- ---------- 审批轮次 ----------
CREATE TABLE approval_instance (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id       uuid        NOT NULL REFERENCES rental_order (id),
    round_no       int         NOT NULL,
    status         text        NOT NULL DEFAULT 'SUBMITTED',
    revision_sum   int         NOT NULL DEFAULT 0,
    submitted_by   uuid,
    submitted_at   timestamptz NOT NULL DEFAULT now(),
    completed_by   uuid,
    completed_at   timestamptz,
    reject_reason  text,
    change_summary text,
    CONSTRAINT uq_approval_round UNIQUE (order_id, round_no),
    CONSTRAINT ck_approval_status CHECK (status IN ('SUBMITTED', 'APPROVED', 'REJECTED', 'VOIDED'))
);
CREATE INDEX idx_approval_order ON approval_instance (order_id, round_no DESC);
CREATE UNIQUE INDEX uq_approval_submitted ON approval_instance (order_id) WHERE status = 'SUBMITTED';

ALTER TABLE department_task ADD COLUMN round_no int NOT NULL DEFAULT 1;

-- 旧轮任务作废后仍需保留历史 → 自然键加入轮次
DROP INDEX uq_dept_task_natural;
CREATE UNIQUE INDEX uq_dept_task_natural ON department_task (
    order_id, dept_code, task_type,
    COALESCE(assignment_id, '00000000-0000-0000-0000-000000000000'::uuid), round_no);

-- ---------- 派工实质变更计数 ----------
ALTER TABLE assignment ADD COLUMN revision int NOT NULL DEFAULT 1;
-- 已有派工视为已提交版本
UPDATE assignment SET revision = 1;

-- ---------- 地盤转场矩阵 ----------
CREATE TABLE site_transfer_matrix (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    from_site_id uuid        NOT NULL REFERENCES site (id) ON DELETE CASCADE,
    to_site_id   uuid        NOT NULL REFERENCES site (id) ON DELETE CASCADE,
    minutes      int         NOT NULL,
    created_at   timestamptz NOT NULL DEFAULT now(),
    updated_at   timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_transfer_matrix UNIQUE (from_site_id, to_site_id),
    CONSTRAINT ck_transfer_minutes CHECK (minutes >= 0 AND minutes <= 480)
);

INSERT INTO site_transfer_matrix (from_site_id, to_site_id, minutes) VALUES
    ('ad000000-0000-4000-8000-000000000001', 'ad000000-0000-4000-8000-000000000002', 45),
    ('ad000000-0000-4000-8000-000000000002', 'ad000000-0000-4000-8000-000000000001', 45);

-- ---------- 权限补齐：散喉部需可读機手（实派駁喉工） ----------
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, 'operator:read', 'ALL'
FROM role r WHERE r.code IN ('HOSE_MEMBER', 'HOSE_HEAD')
ON CONFLICT (role_id, perm_code) DO NOTHING;

-- 派工需读取地盤约束（指定型号/占地/底盘/验机要求），Operation 必须全量可读
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, 'site:read', 'ALL'
FROM role r WHERE r.code IN ('OPS_MEMBER', 'OPS_HEAD')
ON CONFLICT (role_id, perm_code) DO UPDATE SET scope = 'ALL', updated_at = now();
