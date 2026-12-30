-- =====================================================================
-- V1 基线：组织 / 权限 / 字典 / 审计 / outbox（M0 地基）
-- 口径以 tech-design-v1.5 §3.0 通用约定 + §3.2 组织与权限（6 张）+ §3.8 平台表为准。
-- 约定：uuid 主键由应用层 UUIDv7 生成；timestamptz 存 UTC；全表带审计列。
-- =====================================================================

-- ---------- 部门 ----------
CREATE TABLE department (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code          text        NOT NULL,
    name          text        NOT NULL,
    name_en       text,
    parent_id     uuid REFERENCES department (id),
    sort          int         NOT NULL DEFAULT 0,
    is_active     boolean     NOT NULL DEFAULT true,
    created_at    timestamptz NOT NULL DEFAULT now(),
    created_by    uuid,
    updated_at    timestamptz NOT NULL DEFAULT now(),
    updated_by    uuid,
    version       int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_department_code UNIQUE (code),
    CONSTRAINT ck_department_code CHECK (code ~ '^[A-Z][A-Z0-9_]{1,31}$'),
    CONSTRAINT ck_department_no_self_parent CHECK (parent_id IS NULL OR parent_id <> id)
);

CREATE INDEX idx_department_parent ON department (parent_id);

-- ---------- 用户 ----------
CREATE TABLE app_user (
    id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    employee_no        text        NOT NULL,
    name               text        NOT NULL,
    phone              text        NOT NULL,
    email              text,
    password_hash      text,
    dept_id            uuid        NOT NULL REFERENCES department (id),
    position           text,
    level              text        NOT NULL DEFAULT 'MEMBER',
    operator_id        uuid,
    is_external        boolean     NOT NULL DEFAULT false,
    status             text        NOT NULL DEFAULT 'ACTIVE',
    failed_login_count int         NOT NULL DEFAULT 0,
    locked_until       timestamptz,
    last_login_at      timestamptz,
    created_at         timestamptz NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_at         timestamptz NOT NULL DEFAULT now(),
    updated_by         uuid,
    version            int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_app_user_employee_no UNIQUE (employee_no),
    CONSTRAINT uq_app_user_phone UNIQUE (phone),
    CONSTRAINT ck_app_user_level CHECK (level IN ('MEMBER', 'DEPT_HEAD', 'ADMIN')),
    CONSTRAINT ck_app_user_status CHECK (status IN ('ACTIVE', 'DISABLED', 'LOCKED'))
);

-- B-01：登录账号 ↔ 機手档案唯一绑定（operator 表在 M2 落地，届时补 FK）
CREATE UNIQUE INDEX uq_app_user_operator ON app_user (operator_id) WHERE operator_id IS NOT NULL;
CREATE INDEX idx_app_user_dept ON app_user (dept_id);
CREATE INDEX idx_app_user_dept_level ON app_user (dept_id, level);

-- ---------- 角色 ----------
CREATE TABLE role (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code       text        NOT NULL,
    name       text        NOT NULL,
    dept_code  text REFERENCES department (code),
    is_system  boolean     NOT NULL DEFAULT false,
    created_at timestamptz NOT NULL DEFAULT now(),
    created_by uuid,
    updated_at timestamptz NOT NULL DEFAULT now(),
    updated_by uuid,
    version    int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_role_code UNIQUE (code)
);

-- ---------- 角色权限（功能码 + 数据范围 + 字段策略） ----------
CREATE TABLE role_permission (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    role_id      uuid        NOT NULL REFERENCES role (id) ON DELETE CASCADE,
    perm_code    text        NOT NULL,
    scope        text        NOT NULL,
    field_policy jsonb       NOT NULL DEFAULT '{}'::jsonb,
    created_at   timestamptz NOT NULL DEFAULT now(),
    created_by   uuid,
    updated_at   timestamptz NOT NULL DEFAULT now(),
    updated_by   uuid,
    version      int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_role_permission UNIQUE (role_id, perm_code),
    CONSTRAINT ck_role_permission_scope CHECK (scope IN ('SELF_OPERATOR', 'SELF_CREATED', 'DEPT',
                                                         'DEPT_DOWNSTREAM', 'DEPT_CUSTOMER', 'ALL'))
);

-- ---------- 用户角色 ----------
CREATE TABLE user_role (
    user_id    uuid        NOT NULL REFERENCES app_user (id) ON DELETE CASCADE,
    role_id    uuid        NOT NULL REFERENCES role (id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL DEFAULT now(),
    created_by uuid,
    PRIMARY KEY (user_id, role_id)
);

-- ---------- 审批代理（F-1501） ----------
CREATE TABLE approval_delegate (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    principal_id uuid        NOT NULL REFERENCES app_user (id),
    delegate_id  uuid        NOT NULL REFERENCES app_user (id),
    start_at     timestamptz NOT NULL,
    end_at       timestamptz NOT NULL,
    reason       text,
    created_at   timestamptz NOT NULL DEFAULT now(),
    created_by   uuid,
    updated_at   timestamptz NOT NULL DEFAULT now(),
    updated_by   uuid,
    version      int         NOT NULL DEFAULT 0,
    CONSTRAINT ck_approval_delegate_range CHECK (end_at > start_at),
    CONSTRAINT ck_approval_delegate_not_self CHECK (principal_id <> delegate_id)
);

CREATE INDEX idx_approval_delegate_principal ON approval_delegate (principal_id, start_at, end_at);

-- ---------- 字典（F-1804） ----------
CREATE TABLE dict_item (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    type          text        NOT NULL,
    code          text        NOT NULL,
    label_zh_hant text        NOT NULL,
    sort          int         NOT NULL DEFAULT 0,
    is_active     boolean     NOT NULL DEFAULT true,
    remark        text,
    created_at    timestamptz NOT NULL DEFAULT now(),
    created_by    uuid,
    updated_at    timestamptz NOT NULL DEFAULT now(),
    updated_by    uuid,
    version       int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_dict_item_type_code UNIQUE (type, code)
);

-- ---------- 审计日志（按月分区，append-only） ----------
-- NI-10：分区表主键必须含分区键
CREATE TABLE audit_log (
    id          uuid        NOT NULL DEFAULT gen_random_uuid(),
    created_at  timestamptz NOT NULL DEFAULT now(),
    actor_id    uuid,
    actor_dept  text,
    action      text        NOT NULL,
    object_type text,
    object_id   uuid,
    result      text        NOT NULL,
    request_id  text,
    ip          text,
    device      text,
    ua          text,
    extra       jsonb       NOT NULL DEFAULT '{}'::jsonb,
    PRIMARY KEY (id, created_at),
    CONSTRAINT ck_audit_log_result CHECK (result IN ('OK', 'DENIED'))
) PARTITION BY RANGE (created_at);

DO $$
DECLARE
    m date := date '2026-01-01';
BEGIN
    WHILE m < date '2028-01-01' LOOP
        EXECUTE format(
            'CREATE TABLE audit_log_%s PARTITION OF audit_log FOR VALUES FROM (%L) TO (%L)',
            to_char(m, 'YYYYMM'), m, m + interval '1 month');
        m := m + interval '1 month';
    END LOOP;
END $$;

-- 兜底分区：分区维护任务（PartitionMaintenanceJob）未覆盖时不让写入失败
CREATE TABLE audit_log_default PARTITION OF audit_log DEFAULT;

CREATE INDEX idx_audit_log_actor ON audit_log (actor_id, created_at);
CREATE INDEX idx_audit_log_object ON audit_log (object_type, object_id);

-- ---------- Outbox（跨模块副作用，M0 只建表，poller 随 M2 起启用） ----------
CREATE TABLE outbox_event (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_type text        NOT NULL,
    aggregate_id   uuid,
    event_type     text        NOT NULL,
    payload        jsonb       NOT NULL DEFAULT '{}'::jsonb,
    status         text        NOT NULL DEFAULT 'NEW',
    retry_count    int         NOT NULL DEFAULT 0,
    created_at     timestamptz NOT NULL DEFAULT now(),
    published_at   timestamptz,
    CONSTRAINT ck_outbox_event_status CHECK (status IN ('NEW', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX idx_outbox_status ON outbox_event (status, created_at);

COMMENT ON TABLE app_user IS '登录账号；operator_id 为機手绑定（M2 补 FK），B-01 三条硬约束见方案 §3.2';
COMMENT ON COLUMN role_permission.scope IS 'SELF_OPERATOR/SELF_CREATED/DEPT/DEPT_DOWNSTREAM/DEPT_CUSTOMER/ALL（§5.1）';
COMMENT ON TABLE audit_log IS 'append-only，应用账号仅 INSERT（§9.4）；按 created_at 月分区';
