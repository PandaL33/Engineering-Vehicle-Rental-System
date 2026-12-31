-- =====================================================================
-- V3：M2 派工派车基线（客户 / 地盤 / 资源 / 订单与需求行 / 占用 / 派工 / 部门任务 / 缺口）
-- 口径：tech-design-v1.5 §3.0 通用约定、§3.3 主数据、§3.4 资源、§3.5 订单与派工、
--       §3.10 排他约束（resource_booking 单一真源）、§3.11 候选、§3.12 缺口。
-- 约定：uuid 主键由应用层 UUIDv7 生成；timestamptz 存 UTC；业务表一律带 dept_id/owner_dept_id。
-- =====================================================================

-- 排他约束需要等值 + range 的重叠判定（§3.10）
CREATE EXTENSION IF NOT EXISTS btree_gist;
-- 客户名称模糊查重（F-102）
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- ---------- 泵車型号（F-1801） ----------
CREATE TABLE pump_model (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code          text        NOT NULL,
    name          text        NOT NULL,
    size_class    text        NOT NULL,
    boom_length   numeric(6,2),
    footprint_l   numeric(6,2),
    footprint_w   numeric(6,2),
    footprint_h   numeric(6,2),
    chassis_height numeric(6,2),
    tare_weight   numeric(10,2),
    is_active     boolean     NOT NULL DEFAULT true,
    remark        text,
    created_at    timestamptz NOT NULL DEFAULT now(),
    created_by    uuid,
    updated_at    timestamptz NOT NULL DEFAULT now(),
    updated_by    uuid,
    version       int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_pump_model_code UNIQUE (code),
    CONSTRAINT ck_pump_model_size CHECK (size_class IN ('BIG', 'SMALL'))
);

-- ---------- 泵車（F-601） ----------
CREATE TABLE pump (
    id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    pump_no           text        NOT NULL,
    model_id          uuid        NOT NULL REFERENCES pump_model (id),
    plate_no          text,
    owner_type        text        NOT NULL DEFAULT 'SELF',
    supplier_name     text,
    rent_cost         numeric(14,2),
    admin_status      text        NOT NULL DEFAULT 'ACTIVE',
    current_site_id   uuid,
    odometer          numeric(10,1),
    chassis_height    numeric(6,2),
    inspection_expiry date,
    insurance_expiry  date,
    dept_id           uuid        NOT NULL REFERENCES department (id),
    created_at        timestamptz NOT NULL DEFAULT now(),
    created_by        uuid,
    updated_at        timestamptz NOT NULL DEFAULT now(),
    updated_by        uuid,
    version           int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_pump_no UNIQUE (pump_no),
    CONSTRAINT ck_pump_admin_status CHECK (admin_status IN ('ACTIVE', 'DISABLED', 'MAINTENANCE_LOCK')),
    CONSTRAINT ck_pump_owner_type CHECK (owner_type IN ('SELF', 'RENTED'))
);
CREATE INDEX idx_pump_model ON pump (model_id);
CREATE INDEX idx_pump_admin_status ON pump (admin_status);

-- ---------- 機手（F-701） ----------
CREATE TABLE operator (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    operator_no    text        NOT NULL,
    name           text        NOT NULL,
    level          text        NOT NULL,
    phone          text,
    id_card_no_enc bytea,
    home_address   text,
    home_geo_lat   numeric(9,6),
    home_geo_lng   numeric(9,6),
    employment     text        NOT NULL DEFAULT 'SELF',
    vendor_name    text,
    status         text        NOT NULL DEFAULT 'AVAILABLE',
    dept_id        uuid        NOT NULL REFERENCES department (id),
    created_at     timestamptz NOT NULL DEFAULT now(),
    created_by     uuid,
    updated_at     timestamptz NOT NULL DEFAULT now(),
    updated_by     uuid,
    version        int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_operator_no UNIQUE (operator_no),
    CONSTRAINT ck_operator_level CHECK (level IN ('BIG', 'SMALL')),
    CONSTRAINT ck_operator_status CHECK (status IN ('AVAILABLE', 'LEAVE', 'DISABLED')),
    CONSTRAINT ck_operator_employment CHECK (employment IN ('SELF', 'OUTSOURCE'))
);
CREATE INDEX idx_operator_level ON operator (level);
CREATE INDEX idx_operator_status ON operator (status);

CREATE TABLE operator_license (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    operator_id  uuid        NOT NULL REFERENCES operator (id) ON DELETE CASCADE,
    license_type text        NOT NULL,
    license_no   text,
    valid_from   date,
    valid_to     date,
    file_id      uuid,
    verified     boolean     NOT NULL DEFAULT false,
    created_at   timestamptz NOT NULL DEFAULT now(),
    created_by   uuid,
    updated_at   timestamptz NOT NULL DEFAULT now(),
    updated_by   uuid,
    version      int         NOT NULL DEFAULT 0
);
CREATE INDEX idx_operator_license ON operator_license (operator_id, valid_to);

CREATE TABLE operator_skill (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    operator_id   uuid        NOT NULL REFERENCES operator (id) ON DELETE CASCADE,
    pump_model_id uuid        NOT NULL REFERENCES pump_model (id),
    job_count     int         NOT NULL DEFAULT 0,
    score         numeric(3,2) NOT NULL DEFAULT 0,
    created_at    timestamptz NOT NULL DEFAULT now(),
    created_by    uuid,
    updated_at    timestamptz NOT NULL DEFAULT now(),
    updated_by    uuid,
    version       int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_operator_skill UNIQUE (operator_id, pump_model_id)
);

-- B-01：登录账号 ↔ 機手档案唯一绑定（V1 预留 uuid 列，M2 补 FK）
ALTER TABLE app_user
    ADD CONSTRAINT fk_app_user_operator FOREIGN KEY (operator_id) REFERENCES operator (id);

-- ---------- 客户（7.1） ----------
CREATE TABLE customer (
    id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_no       text        NOT NULL,
    name              text        NOT NULL,
    name_en           text,
    sap_code          text,
    contact_person    text,
    phone             text,
    billing_address   text,
    payment_term_days int         NOT NULL DEFAULT 30,
    currency          text        NOT NULL DEFAULT 'HKD',
    credit_status     text        NOT NULL DEFAULT 'NORMAL',
    status            text        NOT NULL DEFAULT 'ACTIVE',
    dept_id           uuid        NOT NULL REFERENCES department (id),
    created_at        timestamptz NOT NULL DEFAULT now(),
    created_by        uuid,
    updated_at        timestamptz NOT NULL DEFAULT now(),
    updated_by        uuid,
    version           int         NOT NULL DEFAULT 0,
    deleted_at        timestamptz,
    CONSTRAINT uq_customer_no UNIQUE (customer_no),
    CONSTRAINT ck_customer_credit CHECK (credit_status IN ('NORMAL', 'OVER_LIMIT', 'FROZEN')),
    CONSTRAINT ck_customer_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);
CREATE UNIQUE INDEX uq_customer_sap_code ON customer (sap_code) WHERE sap_code IS NOT NULL;
CREATE INDEX idx_customer_name_trgm ON customer USING gin (name gin_trgm_ops);
CREATE INDEX idx_customer_phone ON customer (phone);
CREATE INDEX idx_customer_dept ON customer (dept_id);

-- ---------- 地盤（F-801/F-802） ----------
CREATE TABLE site (
    id                      uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    site_no                 text        NOT NULL,
    name                    text        NOT NULL,
    customer_id             uuid        NOT NULL REFERENCES customer (id),
    address                 text,
    geo_lat                 numeric(9,6),
    geo_lng                 numeric(9,6),
    supervisor_name         text,
    supervisor_phone        text,
    access_from             time,
    access_to               time,
    requires_inspection     boolean     NOT NULL DEFAULT false,
    specified_pump_model_id uuid        REFERENCES pump_model (id),
    max_footprint_l         numeric(6,2),
    max_footprint_w         numeric(6,2),
    max_chassis_height      numeric(6,2),
    default_hose_workers    int         NOT NULL DEFAULT 0,
    zone                    text,
    dept_id                 uuid        NOT NULL REFERENCES department (id),
    created_at              timestamptz NOT NULL DEFAULT now(),
    created_by              uuid,
    updated_at              timestamptz NOT NULL DEFAULT now(),
    updated_by              uuid,
    version                 int         NOT NULL DEFAULT 0,
    deleted_at              timestamptz,
    CONSTRAINT uq_site_no UNIQUE (site_no)
);
CREATE INDEX idx_site_customer ON site (customer_id);
CREATE INDEX idx_site_name ON site (name);

CREATE TABLE site_operator_blacklist (
    id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    site_id               uuid        NOT NULL REFERENCES site (id) ON DELETE CASCADE,
    operator_id           uuid        NOT NULL REFERENCES operator (id),
    resource_type         text        NOT NULL DEFAULT 'OPERATOR',
    reason                text,
    added_by              uuid,
    added_at              timestamptz NOT NULL DEFAULT now(),
    released_at           timestamptz,
    release_approved_by   uuid,
    created_at            timestamptz NOT NULL DEFAULT now(),
    created_by            uuid,
    updated_at            timestamptz NOT NULL DEFAULT now(),
    updated_by            uuid,
    version               int         NOT NULL DEFAULT 0,
    CONSTRAINT ck_site_blacklist_resource CHECK (resource_type IN ('OPERATOR', 'PUMP', 'VENDOR'))
);
CREATE UNIQUE INDEX uq_site_operator_blacklist ON site_operator_blacklist (site_id, operator_id)
    WHERE released_at IS NULL;

-- ---------- 泵車状态流水 / 证件 / 维修工单 ----------
CREATE TABLE pump_status_log (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    pump_id     uuid        NOT NULL REFERENCES pump (id),
    from_status text,
    to_status   text        NOT NULL,
    event_type  text        NOT NULL DEFAULT 'ADMIN',
    reason      text,
    ref_type    text,
    ref_id      uuid,
    changed_by  uuid,
    changed_at  timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_pump_status_log_event CHECK (event_type IN ('ADMIN', 'DERIVED', 'GUARD')),
    CONSTRAINT ck_pump_status_log_ref CHECK (ref_type IS NULL OR ref_type IN ('MAINTENANCE', 'ASSIGNMENT', 'MANUAL'))
);
CREATE INDEX idx_pump_status_log ON pump_status_log (pump_id, changed_at DESC);

CREATE TABLE pump_document (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    pump_id     uuid        NOT NULL REFERENCES pump (id) ON DELETE CASCADE,
    doc_type    text        NOT NULL,
    doc_no      text,
    valid_from  date,
    valid_to    date,
    file_id     uuid,
    verified_by uuid,
    verified_at timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now(),
    created_by  uuid,
    updated_at  timestamptz NOT NULL DEFAULT now(),
    updated_by  uuid,
    version     int         NOT NULL DEFAULT 0,
    CONSTRAINT ck_pump_document_type CHECK (doc_type IN ('INSPECTION', 'INSURANCE', 'REG'))
);
CREATE INDEX idx_pump_document ON pump_document (pump_id, doc_type, valid_to);

CREATE TABLE maintenance_order (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    mo_no         text        NOT NULL,
    pump_id       uuid        NOT NULL REFERENCES pump (id),
    type          text        NOT NULL,
    fault_desc    text,
    planned_start timestamptz,
    planned_end   timestamptz,
    actual_start  timestamptz,
    actual_end    timestamptz,
    status        text        NOT NULL DEFAULT 'OPEN',
    vendor        text,
    cost          numeric(14,2),
    dept_id       uuid        NOT NULL REFERENCES department (id),
    created_at    timestamptz NOT NULL DEFAULT now(),
    created_by    uuid,
    updated_at    timestamptz NOT NULL DEFAULT now(),
    updated_by    uuid,
    version       int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_maintenance_order_no UNIQUE (mo_no),
    CONSTRAINT ck_maintenance_type CHECK (type IN ('REPAIR', 'MAINTENANCE')),
    CONSTRAINT ck_maintenance_status CHECK (status IN ('OPEN', 'IN_PROGRESS', 'DONE', 'CANCELLED')),
    -- NS-16：没有计划时间就建不出 MAINTENANCE booking → 必然漏判，故 OPEN 必填
    CONSTRAINT ck_maintenance_planned CHECK (status <> 'OPEN'
        OR (planned_start IS NOT NULL AND planned_end IS NOT NULL AND planned_end > planned_start))
);
CREATE INDEX idx_maintenance_pump ON maintenance_order (pump_id, planned_start);

-- ---------- 资源占用（§3.10 单一真源） ----------
CREATE TABLE resource_booking (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    resource_type text        NOT NULL,
    resource_id   uuid        NOT NULL,
    occupied      tstzrange   NOT NULL,
    source_type   text        NOT NULL,
    source_id     uuid,
    status        text        NOT NULL DEFAULT 'CONFIRMED',
    created_by    uuid        NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_booking_resource_type CHECK (resource_type IN ('PUMP', 'OPERATOR')),
    CONSTRAINT ck_booking_source_type CHECK (source_type IN ('ASSIGNMENT', 'MAINTENANCE', 'ABSENCE', 'MANUAL')),
    CONSTRAINT ck_booking_status CHECK (status IN ('HOLD', 'CONFIRMED', 'RELEASED')),
    CONSTRAINT ck_booking_not_empty CHECK (NOT isempty(occupied))
);

-- 同一资源未释放的时段不得重叠：唯一在并发下无竞态的实现（X-01/X-02/X-08）
ALTER TABLE resource_booking
    ADD CONSTRAINT ex_booking_no_overlap
    EXCLUDE USING gist (resource_type WITH =, resource_id WITH =, occupied WITH &&)
    WHERE (status <> 'RELEASED');

CREATE INDEX idx_booking_resource ON resource_booking (resource_type, resource_id, occupied);
CREATE INDEX idx_booking_source ON resource_booking (source_type, source_id);

-- ---------- 订单（聚合根） ----------
CREATE TABLE rental_order (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_no         text        NOT NULL,
    customer_id      uuid        NOT NULL REFERENCES customer (id),
    site_id          uuid        NOT NULL REFERENCES site (id),
    supervisor_name  text,
    supervisor_phone text,
    source           text        NOT NULL DEFAULT 'PHONE',
    status           text        NOT NULL DEFAULT 'NEW',
    is_urgent        boolean     NOT NULL DEFAULT false,
    remark           text,
    raw_message      text,
    cancel_reason    text,
    cancel_by        text,
    cancelled_at     timestamptz,
    hold_prev_status text,
    reroute_count    int         NOT NULL DEFAULT 0,
    dept_id          uuid        NOT NULL REFERENCES department (id),
    owner_dept_id    uuid        REFERENCES department (id),
    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by       uuid,
    updated_at       timestamptz NOT NULL DEFAULT now(),
    updated_by       uuid,
    version          int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_rental_order_no UNIQUE (order_no),
    CONSTRAINT ck_rental_order_source CHECK (source IN ('WHATSAPP', 'PHONE', 'REFERRAL', 'INTERNAL')),
    CONSTRAINT ck_rental_order_status CHECK (status IN (
        'NEW', 'CUST_PENDING', 'OP_CONFIRMING', 'OP_CONFIRMED', 'ASSIGNED', 'DISPATCHED', 'READY',
        'IN_PROGRESS', 'WS_SUBMITTED', 'WS_APPROVED', 'QUOTE_DONE', 'SO_DONE', 'INVOICE_ISSUED',
        'AR_SENT', 'PARTIAL_PAID', 'CLOSED', 'CANCELLED', 'TERMINATED', 'ON_HOLD', 'VOID'))
);
CREATE INDEX idx_order_status_created ON rental_order (status, created_at DESC);
CREATE INDEX idx_order_dept ON rental_order (owner_dept_id, status);
CREATE INDEX idx_order_created_by ON rental_order (created_by);

-- ---------- 需求行（多日/多车型） ----------
CREATE TABLE order_requirement (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id         uuid        NOT NULL REFERENCES rental_order (id) ON DELETE RESTRICT,
    line_no          int         NOT NULL,
    work_date        date        NOT NULL,
    time_from        time        NOT NULL,
    time_to          time        NOT NULL,
    window_start_at  timestamptz NOT NULL,
    window_end_at    timestamptz NOT NULL,
    pump_model_id    uuid        NOT NULL REFERENCES pump_model (id),
    size_class       text        NOT NULL,
    pump_qty         int         NOT NULL,
    hose_worker_qty  int         NOT NULL DEFAULT 0,
    need_inspection  boolean     NOT NULL DEFAULT false,
    status           text        NOT NULL DEFAULT 'PENDING',
    remark           text,
    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by       uuid,
    updated_at       timestamptz NOT NULL DEFAULT now(),
    updated_by       uuid,
    version          int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_requirement_line UNIQUE (order_id, line_no),
    CONSTRAINT ck_requirement_qty CHECK (pump_qty > 0),
    CONSTRAINT ck_requirement_hose CHECK (hose_worker_qty >= 0),
    CONSTRAINT ck_requirement_status CHECK (status IN ('PENDING', 'ASSIGNED', 'DONE', 'CANCELLED')),
    -- B-07：work_date 必须等于权威时段下界的香港日期，禁止各处自行拼接
    CONSTRAINT ck_requirement_work_date CHECK (
        work_date = ((window_start_at AT TIME ZONE 'Asia/Hong_Kong')::date))
);
CREATE INDEX idx_req_order ON order_requirement (order_id);
CREATE INDEX idx_req_date_model ON order_requirement (work_date, pump_model_id);

-- ---------- 订单状态迁移流水（append-only） ----------
CREATE TABLE order_state_transition (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id    uuid        NOT NULL REFERENCES rental_order (id),
    from_status text,
    to_status   text        NOT NULL,
    action_code text        NOT NULL,
    actor_id    uuid,
    actor_dept  text,
    reason      text,
    payload     jsonb       NOT NULL DEFAULT '{}'::jsonb,
    request_id  text,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_transition_order ON order_state_transition (order_id, created_at);

-- ---------- 派工（1 泵車 + 1 機手） ----------
CREATE TABLE assignment (
    id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id             uuid        NOT NULL REFERENCES rental_order (id),
    requirement_id       uuid        NOT NULL REFERENCES order_requirement (id),
    operator_id          uuid        NOT NULL REFERENCES operator (id),
    pump_id              uuid        NOT NULL REFERENCES pump (id),
    pump_booking_id      uuid        REFERENCES resource_booking (id),
    operator_booking_id  uuid        REFERENCES resource_booking (id),
    buffer_before_min    int         NOT NULL DEFAULT 0,
    buffer_after_min     int         NOT NULL DEFAULT 0,
    work_date            date        NOT NULL,
    status               text        NOT NULL DEFAULT 'PENDING_REVIEW',
    override_flags       jsonb       NOT NULL DEFAULT '[]'::jsonb,
    override_reason      text,
    assigned_by          uuid,
    dept_id              uuid        NOT NULL REFERENCES department (id),
    owner_dept_id        uuid        REFERENCES department (id),
    seq_no               int         NOT NULL,
    is_relay             boolean     NOT NULL DEFAULT false,
    created_at           timestamptz NOT NULL DEFAULT now(),
    created_by           uuid,
    updated_at           timestamptz NOT NULL DEFAULT now(),
    updated_by           uuid,
    version              int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_assignment_seq UNIQUE (requirement_id, pump_id, seq_no),
    CONSTRAINT ck_assignment_status CHECK (status IN (
        'DRAFT', 'PENDING_REVIEW', 'APPROVED', 'DISPATCHED', 'DEPT_CONFIRMED', 'ACTIVE',
        'DONE', 'RELEASED', 'CANCELLED')),
    -- NB-03：草稿可为空（试排不占车）；一旦进入流程必须两条 booking 齐备
    CONSTRAINT ck_assignment_booking_required CHECK (
        status = 'DRAFT' OR (pump_booking_id IS NOT NULL AND operator_booking_id IS NOT NULL)),
    CONSTRAINT ck_assignment_relay CHECK (is_relay = (seq_no > 1))
);
CREATE INDEX idx_assignment_order ON assignment (order_id);
CREATE INDEX idx_assignment_requirement ON assignment (requirement_id);
CREATE INDEX idx_assignment_operator ON assignment (operator_id, work_date);
CREATE INDEX idx_assignment_pump ON assignment (pump_id, work_date);
CREATE INDEX idx_assignment_date ON assignment (work_date, status);

CREATE TABLE assignment_hose_worker (
    id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    assignment_id      uuid        NOT NULL REFERENCES assignment (id) ON DELETE CASCADE,
    worker_operator_id uuid        NOT NULL REFERENCES operator (id),
    work_hours         numeric(6,2),
    confirmed_by       uuid,
    confirmed_at       timestamptz,
    created_at         timestamptz NOT NULL DEFAULT now(),
    created_by         uuid,
    updated_at         timestamptz NOT NULL DEFAULT now(),
    updated_by         uuid,
    version            int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_assignment_hose_worker UNIQUE (assignment_id, worker_operator_id)
);

-- ---------- 部门任务（四部门协同） ----------
CREATE TABLE department_task (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id         uuid        NOT NULL REFERENCES rental_order (id),
    assignment_id    uuid        REFERENCES assignment (id),
    dept_code        text        NOT NULL,
    task_type        text        NOT NULL,
    status           text        NOT NULL DEFAULT 'PENDING',
    planned_at       timestamptz,
    payload          jsonb       NOT NULL DEFAULT '{}'::jsonb,
    approval_task_id uuid,
    confirmed_by     uuid,
    confirmed_at     timestamptz,
    reject_reason    text,
    dept_id          uuid        NOT NULL REFERENCES department (id),
    owner_dept_id    uuid        NOT NULL REFERENCES department (id),
    created_at       timestamptz NOT NULL DEFAULT now(),
    created_by     uuid,
    updated_at       timestamptz NOT NULL DEFAULT now(),
    updated_by       uuid,
    version          int         NOT NULL DEFAULT 0,
    CONSTRAINT ck_dept_task_dept CHECK (dept_code IN ('TOW', 'BLD', 'HOSE', 'WH')),
    CONSTRAINT ck_dept_task_type CHECK (task_type IN ('TOWING', 'PIPE_INSTALL', 'PIPE_REMOVE', 'HOSE',
                                                      'WAREHOUSE_PREP')),
    CONSTRAINT ck_dept_task_status CHECK (status IN ('PENDING', 'CONFIRMED', 'REJECTED', 'CANCELLED', 'VOIDED'))
);

-- NC-07：assignment_id 可空，NULL 互不相等 → 用哨兵保证订单级任务不重复生成
CREATE UNIQUE INDEX uq_dept_task_natural ON department_task (
    order_id, dept_code, task_type, COALESCE(assignment_id, '00000000-0000-0000-0000-000000000000'::uuid));
CREATE INDEX idx_dept_task_dept ON department_task (dept_code, status);
CREATE INDEX idx_dept_task_order ON department_task (order_id);

-- ---------- 编号序列（F-203/A-17） ----------
CREATE TABLE number_sequence (
    scope    text        NOT NULL,
    period   text        NOT NULL,
    prefix   text        NOT NULL,
    next_val int         NOT NULL,
    PRIMARY KEY (scope, period)
);

-- ---------- 泵車短缺告警（F-1701/3.12） ----------
CREATE TABLE shortage_alert (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    work_date     date        NOT NULL,
    pump_model_id uuid        REFERENCES pump_model (id),
    demand_qty    int         NOT NULL,
    avail_qty     int         NOT NULL,
    gap           int         NOT NULL,
    order_nos     text[]      NOT NULL DEFAULT '{}',
    level         text        NOT NULL DEFAULT 'NORMAL',
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_shortage_day_model UNIQUE (work_date, pump_model_id),
    CONSTRAINT ck_shortage_level CHECK (level IN ('HIGH', 'NORMAL'))
);

-- ---------- 触发器：派工 ↔ 占用一致性（M-07 兜底） ----------
CREATE OR REPLACE FUNCTION trg_assignment_booking_guard() RETURNS trigger
    LANGUAGE plpgsql AS $$
DECLARE
    pb          resource_booking;
    ob          resource_booking;
    req_date    date;
    req_order   uuid;
BEGIN
    SELECT r.work_date, r.order_id INTO req_date, req_order
      FROM order_requirement r WHERE r.id = NEW.requirement_id;
    IF req_date IS NULL THEN
        RAISE EXCEPTION 'assignment.requirement_id 不存在：%', NEW.requirement_id
            USING ERRCODE = '23503';
    END IF;
    IF NEW.work_date <> req_date THEN
        RAISE EXCEPTION 'assignment.work_date(%) 必须等于需求行 work_date(%)', NEW.work_date, req_date
            USING ERRCODE = '23514';
    END IF;
    IF NEW.order_id <> req_order THEN
        RAISE EXCEPTION 'assignment.order_id 与需求行所属订单不一致' USING ERRCODE = '23514';
    END IF;

    IF NEW.status <> 'DRAFT' THEN
        SELECT * INTO pb FROM resource_booking WHERE id = NEW.pump_booking_id;
        SELECT * INTO ob FROM resource_booking WHERE id = NEW.operator_booking_id;
        IF pb.id IS NULL OR pb.resource_type <> 'PUMP' OR pb.status = 'RELEASED'
            OR pb.source_id IS DISTINCT FROM NEW.id OR isempty(pb.occupied) THEN
            RAISE EXCEPTION '泵車占用 booking 不合法（M-07）' USING ERRCODE = '23514';
        END IF;
        IF ob.id IS NULL OR ob.resource_type <> 'OPERATOR' OR ob.status = 'RELEASED'
            OR ob.source_id IS DISTINCT FROM NEW.id OR isempty(ob.occupied) THEN
            RAISE EXCEPTION '機手占用 booking 不合法（M-07）' USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_assignment_booking_guard
    BEFORE INSERT OR UPDATE OF pump_booking_id, operator_booking_id, status, work_date, requirement_id, order_id
    ON assignment
    FOR EACH ROW EXECUTE FUNCTION trg_assignment_booking_guard();

-- 未被释放的占用不允许物理删除（保留占用历史供追溯，§3.10 第 4 点）
CREATE OR REPLACE FUNCTION trg_booking_no_hard_delete() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.status <> 'RELEASED' THEN
        RAISE EXCEPTION '未釋放的占用不允許刪除（請改為 status=RELEASED）' USING ERRCODE = '23514';
    END IF;
    RETURN OLD;
END $$;

CREATE TRIGGER trg_booking_no_hard_delete
    BEFORE DELETE ON resource_booking
    FOR EACH ROW EXECUTE FUNCTION trg_booking_no_hard_delete();

COMMENT ON TABLE resource_booking IS '资源占用单一真源（方案 §3.10）：派工/维修/休假共用，排他约束保证并发安全';
COMMENT ON COLUMN pump.admin_status IS 'NI-07：唯一可写人工状态位；空闲/作业由 v_pump_live_status 派生，不在此表';
