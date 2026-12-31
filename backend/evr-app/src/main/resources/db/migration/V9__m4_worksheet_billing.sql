-- =====================================================================
-- V9：M4 施工單 / 计价 / 报价 / 财务销售订单 / Invoice（tech-design-v1.5 §3.6/§3.7/§7.5）
--   1) 材料主数据与客户协议价（协议价命中置偏差标记，不静默覆盖）；
--   2) 计价规则（标准台班 8h、加班 1.5 倍、最低计费工时、拖车/駁喉/夜间附加），
--      同一 code 时间段互斥（EXCLUDE），新增生效规则自动关闭上一条；
--   3) 附件（一次性绑定 + 魔法数校验 + 去 EXIF 标记），文件存本地磁盘适配器；
--   4) 施工單（一单一机一张，三步 DRAFT→绑照片→PENDING，AP-7 单审，审核后锁定）；
--   5) 报价 / 财务销售订单 / Invoice 三层单据（逐行快照，行级差异恒为 0）；
--   6) Invoice 取号连续（number_sequence，作废留号）、签名绑定版本、金额 > 0。
-- 口径：所有金额列 numeric(14,2)；快照列 NOT NULL（开单后重算不覆盖历史）。
-- =====================================================================

-- ---------- 1. 材料主数据 ----------
CREATE TABLE material (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code           text          NOT NULL,
    name           text          NOT NULL,
    unit           text          NOT NULL DEFAULT 'UNIT',
    default_price  numeric(14,2) NOT NULL,
    effective_from date          NOT NULL DEFAULT date '2026-01-01',
    effective_to   date,
    is_active      boolean       NOT NULL DEFAULT true,
    created_at     timestamptz   NOT NULL DEFAULT now(),
    created_by     uuid,
    updated_at     timestamptz   NOT NULL DEFAULT now(),
    updated_by     uuid,
    version        int           NOT NULL DEFAULT 0,
    CONSTRAINT uq_material_code UNIQUE (code),
    CONSTRAINT ck_material_price CHECK (default_price >= 0),
    CONSTRAINT ck_material_effective CHECK (effective_to IS NULL OR effective_to >= effective_from)
);

-- ---------- 2. 客户协议价（按客户 × 项目类型 × 型号/材料） ----------
CREATE TABLE customer_price_agreement (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id    uuid          NOT NULL REFERENCES customer (id),
    item_type      text          NOT NULL,
    pump_model_id  uuid          REFERENCES pump_model (id),
    material_id    uuid          REFERENCES material (id),
    unit_price     numeric(14,2) NOT NULL,
    currency       char(3)       NOT NULL DEFAULT 'HKD',
    effective_from date          NOT NULL,
    effective_to   date,
    created_at     timestamptz   NOT NULL DEFAULT now(),
    created_by     uuid,
    updated_at     timestamptz   NOT NULL DEFAULT now(),
    updated_by     uuid,
    version        int           NOT NULL DEFAULT 0,
    CONSTRAINT ck_cpa_item_type CHECK (
        item_type IN ('PUMP_HOUR', 'OVERTIME', 'MATERIAL', 'TOWING', 'HOSE', 'NIGHT')),
    CONSTRAINT ck_cpa_price CHECK (unit_price >= 0),
    CONSTRAINT ck_cpa_effective CHECK (effective_to IS NULL OR effective_to >= effective_from)
);
CREATE INDEX idx_cpa_lookup ON customer_price_agreement (customer_id, item_type, effective_from DESC);

-- ---------- 3. 计价规则 ----------
CREATE TABLE pricing_rule (
    id                     uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code                   text          NOT NULL,
    standard_hours         numeric(4,1)  NOT NULL DEFAULT 8.0,
    overtime_multiplier    numeric(4,2)  NOT NULL DEFAULT 1.5,
    min_charge_hours       numeric(4,1)  NOT NULL DEFAULT 8.0,
    base_hour_rate         numeric(14,2) NOT NULL DEFAULT 2800.00,
    night_surcharge_pct    numeric(5,2)  NOT NULL DEFAULT 0,
    holiday_surcharge_pct  numeric(5,2)  NOT NULL DEFAULT 0,
    towing_fee             numeric(14,2) NOT NULL DEFAULT 800.00,
    hose_fee_per_person    numeric(14,2) NOT NULL DEFAULT 300.00,
    currency               char(3)       NOT NULL DEFAULT 'HKD',
    effective_from         date          NOT NULL,
    effective_to           date,
    created_at             timestamptz   NOT NULL DEFAULT now(),
    created_by             uuid,
    updated_at             timestamptz   NOT NULL DEFAULT now(),
    updated_by             uuid,
    version                int           NOT NULL DEFAULT 0,
    CONSTRAINT ck_pricing_rule_hours CHECK (standard_hours > 0 AND min_charge_hours >= 0),
    CONSTRAINT ck_pricing_rule_multiplier CHECK (overtime_multiplier >= 1),
    CONSTRAINT ck_pricing_rule_pct CHECK (night_surcharge_pct >= 0 AND holiday_surcharge_pct >= 0),
    CONSTRAINT ck_pricing_rule_effective CHECK (effective_to IS NULL OR effective_to >= effective_from),
    -- 同一规则代码时间段不得重叠（并发下由数据库兜底，不靠应用层先查后写）
    CONSTRAINT ex_pricing_rule_no_overlap EXCLUDE USING gist (
        code WITH =,
        daterange(effective_from, COALESCE(effective_to, date 'infinity'), '[]') WITH &&)
);

-- 新规则生效即关闭上一条未关闭记录（SECURITY DEFINER 避免被 RLS/权限细节影响）
CREATE OR REPLACE FUNCTION trg_pricing_rule_close_prev() RETURNS trigger
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, public AS $$
BEGIN
    IF NEW.effective_to IS NULL THEN
        UPDATE pricing_rule
           SET effective_to = NEW.effective_from - 1,
               updated_at = now()
         WHERE code = NEW.code
           AND effective_to IS NULL
           AND id <> NEW.id
           AND effective_from < NEW.effective_from;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_pricing_rule_close_prev
    BEFORE INSERT ON pricing_rule
    FOR EACH ROW EXECUTE FUNCTION trg_pricing_rule_close_prev();

-- ---------- 4. 附件（移动端拍照上传；一次性绑定） ----------
CREATE TABLE attachment (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    file_key       text        NOT NULL,
    mime           text        NOT NULL,
    size           bigint      NOT NULL,
    sha256         text,
    storage_path   text,
    uploaded_by    uuid        NOT NULL REFERENCES app_user (id),
    owner_type     text,
    owner_id       uuid,
    owner_dept_id  uuid        REFERENCES department (id),
    bound_at       timestamptz,
    exif_stripped  boolean     NOT NULL DEFAULT false,
    magic_ok       boolean     NOT NULL DEFAULT false,
    created_at     timestamptz NOT NULL DEFAULT now(),
    created_by     uuid,
    updated_at     timestamptz NOT NULL DEFAULT now(),
    updated_by     uuid,
    version        int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_attachment_file_key UNIQUE (file_key),
    CONSTRAINT ck_attachment_owner_type CHECK (
        owner_type IS NULL OR owner_type IN ('WORKSHEET', 'INVOICE', 'ORDER')),
    -- 归属要么整体为空（未绑定），要么整体非空（已绑定），杜绝半绑定
    CONSTRAINT ck_attachment_owner CHECK (
        (owner_type IS NULL AND owner_id IS NULL)
        OR (owner_type IS NOT NULL AND owner_id IS NOT NULL)),
    CONSTRAINT ck_attachment_mime CHECK (mime IN ('image/jpeg', 'image/png')),
    CONSTRAINT ck_attachment_size CHECK (size > 0 AND size <= 10485760)
);
CREATE INDEX idx_attachment_owner ON attachment (owner_type, owner_id);
CREATE INDEX idx_attachment_uploader ON attachment (uploaded_by, created_at DESC);

-- 一次性绑定：已绑定后禁止改绑（重复绑定到同一单据由服务层幂等放行）
CREATE OR REPLACE FUNCTION trg_attachment_bind_once() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.owner_type IS NOT NULL
        AND (NEW.owner_type IS DISTINCT FROM OLD.owner_type
          OR NEW.owner_id IS DISTINCT FROM OLD.owner_id) THEN
        RAISE EXCEPTION '附件已綁定（%/%），禁止改綁', OLD.owner_type, OLD.owner_id
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_attachment_bind_once
    BEFORE UPDATE ON attachment
    FOR EACH ROW EXECUTE FUNCTION trg_attachment_bind_once();

-- ---------- 5. 施工單（一式三份：白/蓝/黄） ----------
CREATE TABLE worksheet (
    id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    sheet_no          text          NOT NULL,
    order_id          uuid          NOT NULL REFERENCES rental_order (id),
    assignment_id     uuid          NOT NULL REFERENCES assignment (id),
    pump_model_actual text          NOT NULL,
    check_in_at       timestamptz,
    check_out_at      timestamptz,
    work_hours        numeric(6,2)  NOT NULL DEFAULT 0,
    overtime_hours    numeric(6,2)  NOT NULL DEFAULT 0,
    is_adjusted       boolean       NOT NULL DEFAULT false,
    adjust_reason     text,
    source            text          NOT NULL DEFAULT 'MOBILE',
    review_status     text          NOT NULL DEFAULT 'DRAFT',
    review_by         uuid          REFERENCES app_user (id),
    review_at         timestamptz,
    reject_reason     text,
    submitted_by      uuid          REFERENCES app_user (id),
    submitted_at      timestamptz,
    dept_id           uuid          NOT NULL REFERENCES department (id),
    owner_dept_id     uuid          NOT NULL REFERENCES department (id),
    client_request_id uuid,
    created_at        timestamptz   NOT NULL DEFAULT now(),
    created_by        uuid,
    updated_at        timestamptz   NOT NULL DEFAULT now(),
    updated_by        uuid,
    version           int           NOT NULL DEFAULT 0,
    CONSTRAINT uq_worksheet_no UNIQUE (sheet_no),
    -- 一单一机一张；重开只递增同一条记录的版本，审批实例保留历史
    CONSTRAINT uq_worksheet_assignment UNIQUE (assignment_id),
    CONSTRAINT uq_worksheet_client_request UNIQUE (client_request_id),
    CONSTRAINT ck_worksheet_status CHECK (review_status IN ('DRAFT', 'PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT ck_worksheet_source CHECK (source IN ('MOBILE', 'PAPER')),
    CONSTRAINT ck_worksheet_hours CHECK (work_hours >= 0 AND overtime_hours >= 0),
    -- 人工修正必须留痕，自动计算结果不得带原因（可审计性）
    CONSTRAINT ck_worksheet_adjust CHECK (is_adjusted = false OR adjust_reason IS NOT NULL)
);
CREATE INDEX idx_worksheet_status ON worksheet (review_status, submitted_at DESC);
CREATE INDEX idx_worksheet_order ON worksheet (order_id);

CREATE TABLE worksheet_material (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    worksheet_id        uuid          NOT NULL REFERENCES worksheet (id) ON DELETE CASCADE,
    material_id         uuid          NOT NULL REFERENCES material (id),
    qty                 numeric(10,2) NOT NULL,
    unit                text          NOT NULL,
    unit_price_snapshot numeric(14,2) NOT NULL,
    amount              numeric(14,2) NOT NULL,
    created_at          timestamptz   NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_at          timestamptz   NOT NULL DEFAULT now(),
    updated_by          uuid,
    version             int           NOT NULL DEFAULT 0,
    CONSTRAINT uq_ws_material UNIQUE (worksheet_id, material_id),
    CONSTRAINT ck_ws_material_qty CHECK (qty > 0),
    CONSTRAINT ck_ws_material_amount CHECK (unit_price_snapshot >= 0 AND amount >= 0)
);

CREATE TABLE worksheet_copy (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    worksheet_id uuid        NOT NULL REFERENCES worksheet (id) ON DELETE CASCADE,
    copy_color   text        NOT NULL,
    file_id      uuid        REFERENCES attachment (id),
    handed_to    text,
    handed_at    timestamptz,
    created_at   timestamptz NOT NULL DEFAULT now(),
    created_by   uuid,
    updated_at   timestamptz NOT NULL DEFAULT now(),
    updated_by   uuid,
    version      int         NOT NULL DEFAULT 0,
    CONSTRAINT uq_ws_copy UNIQUE (worksheet_id, copy_color),
    CONSTRAINT ck_ws_copy_color CHECK (copy_color IN ('WHITE', 'BLUE', 'YELLOW'))
);

-- ---------- 6. 报价単 ----------
CREATE TABLE quotation (
    id                     uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    quote_no               text          NOT NULL,
    order_id               uuid          NOT NULL REFERENCES rental_order (id),
    sap_quote_no           text,
    sap_quote_amount       numeric(14,2),
    currency               char(3)       NOT NULL DEFAULT 'HKD',
    subtotal               numeric(14,2) NOT NULL DEFAULT 0,
    discount_amount        numeric(14,2) NOT NULL DEFAULT 0,
    total                  numeric(14,2) NOT NULL DEFAULT 0,
    status                 text          NOT NULL DEFAULT 'DRAFT',
    prepared_by            uuid          REFERENCES app_user (id),
    approved_by            uuid          REFERENCES app_user (id),
    approved_at            timestamptz,
    price_rule_snapshot_id uuid          REFERENCES pricing_rule (id),
    dept_id                uuid          NOT NULL REFERENCES department (id),
    owner_dept_id          uuid          NOT NULL REFERENCES department (id),
    created_at             timestamptz   NOT NULL DEFAULT now(),
    created_by             uuid,
    updated_at             timestamptz   NOT NULL DEFAULT now(),
    updated_by             uuid,
    version                int           NOT NULL DEFAULT 0,
    CONSTRAINT uq_quotation_no UNIQUE (quote_no),
    CONSTRAINT ck_quotation_status CHECK (
        status IN ('DRAFT', 'PENDING', 'APPROVED', 'REJECTED', 'VOID')),
    CONSTRAINT ck_quotation_amounts CHECK (
        subtotal >= 0 AND discount_amount >= 0 AND total >= 0)
);
CREATE INDEX idx_quotation_order ON quotation (order_id, status);

CREATE TABLE quotation_line (
    id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    quotation_id          uuid          NOT NULL REFERENCES quotation (id) ON DELETE CASCADE,
    line_no               int           NOT NULL,
    item_type             text          NOT NULL,
    description           text          NOT NULL,
    qty                   numeric(10,2) NOT NULL,
    unit                  text          NOT NULL,
    unit_price_snapshot   numeric(14,2) NOT NULL,
    rule_snapshot         jsonb         NOT NULL,
    discount_amount       numeric(14,2) NOT NULL DEFAULT 0,
    amount                numeric(14,2) NOT NULL,
    source_type           text          NOT NULL,
    source_id             uuid,
    price_deviation_flag  boolean       NOT NULL DEFAULT false,
    created_at            timestamptz   NOT NULL DEFAULT now(),
    created_by            uuid,
    updated_at            timestamptz   NOT NULL DEFAULT now(),
    updated_by            uuid,
    version               int           NOT NULL DEFAULT 0,
    CONSTRAINT uq_quotation_line UNIQUE (quotation_id, line_no),
    CONSTRAINT ck_quotation_line_type CHECK (item_type IN (
        'PUMP_HOUR', 'OVERTIME', 'MATERIAL', 'TOWING', 'HOSE', 'NIGHT_SURCHARGE', 'OTHER')),
    CONSTRAINT ck_quotation_line_source CHECK (source_type IN ('WORKSHEET', 'MATERIAL', 'MANUAL')),
    CONSTRAINT ck_quotation_line_amounts CHECK (
        qty > 0 AND unit_price_snapshot >= 0 AND discount_amount >= 0 AND amount >= 0)
);

-- ---------- 7. 财务销售订单（报价 → SO 深拷贝） ----------
CREATE TABLE finance_sales_order (
    id                     uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    so_no                  text          NOT NULL,
    order_id               uuid          NOT NULL REFERENCES rental_order (id),
    quotation_id           uuid          NOT NULL REFERENCES quotation (id),
    currency               char(3)       NOT NULL DEFAULT 'HKD',
    subtotal               numeric(14,2) NOT NULL DEFAULT 0,
    discount_amount        numeric(14,2) NOT NULL DEFAULT 0,
    total                  numeric(14,2) NOT NULL DEFAULT 0,
    status                 text          NOT NULL DEFAULT 'DRAFT',
    prepared_by            uuid          REFERENCES app_user (id),
    approved_by            uuid          REFERENCES app_user (id),
    approved_at            timestamptz,
    price_rule_snapshot_id uuid          REFERENCES pricing_rule (id),
    dept_id                uuid          NOT NULL REFERENCES department (id),
    owner_dept_id          uuid          NOT NULL REFERENCES department (id),
    created_at             timestamptz   NOT NULL DEFAULT now(),
    created_by             uuid,
    updated_at             timestamptz   NOT NULL DEFAULT now(),
    updated_by             uuid,
    version                int           NOT NULL DEFAULT 0,
    CONSTRAINT uq_finance_so_no UNIQUE (so_no),
    CONSTRAINT ck_finance_so_status CHECK (
        status IN ('DRAFT', 'PENDING', 'APPROVED', 'REJECTED', 'VOID')),
    CONSTRAINT ck_finance_so_amounts CHECK (
        subtotal >= 0 AND discount_amount >= 0 AND total >= 0)
);
CREATE INDEX idx_finance_so_order ON finance_sales_order (order_id, status);
CREATE INDEX idx_finance_so_quotation ON finance_sales_order (quotation_id);

CREATE TABLE finance_sales_order_line (
    id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    finance_so_id         uuid          NOT NULL REFERENCES finance_sales_order (id) ON DELETE CASCADE,
    quotation_line_id     uuid          NOT NULL REFERENCES quotation_line (id),
    line_no               int           NOT NULL,
    item_type             text          NOT NULL,
    description           text          NOT NULL,
    qty                   numeric(10,2) NOT NULL,
    unit                  text          NOT NULL,
    unit_price_snapshot   numeric(14,2) NOT NULL,
    rule_snapshot         jsonb         NOT NULL,
    discount_amount       numeric(14,2) NOT NULL DEFAULT 0,
    amount                numeric(14,2) NOT NULL,
    source_type           text          NOT NULL,
    source_id             uuid,
    price_deviation_flag  boolean       NOT NULL DEFAULT false,
    created_at            timestamptz   NOT NULL DEFAULT now(),
    created_by            uuid,
    updated_at            timestamptz   NOT NULL DEFAULT now(),
    updated_by            uuid,
    version               int           NOT NULL DEFAULT 0,
    CONSTRAINT uq_finance_so_line UNIQUE (finance_so_id, line_no),
    CONSTRAINT uq_finance_so_line_source UNIQUE (finance_so_id, quotation_line_id),
    CONSTRAINT ck_finance_so_line_type CHECK (item_type IN (
        'PUMP_HOUR', 'OVERTIME', 'MATERIAL', 'TOWING', 'HOSE', 'NIGHT_SURCHARGE', 'OTHER')),
    CONSTRAINT ck_finance_so_line_amounts CHECK (
        qty > 0 AND unit_price_snapshot >= 0 AND discount_amount >= 0 AND amount >= 0)
);

-- ---------- 8. Invoice（一键开票，逐行深拷贝） ----------
CREATE TABLE invoice (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    invoice_no       text          UNIQUE,
    invoice_seq      int           UNIQUE,
    finance_so_id    uuid          NOT NULL REFERENCES finance_sales_order (id),
    order_id         uuid          NOT NULL REFERENCES rental_order (id),
    customer_id      uuid          NOT NULL REFERENCES customer (id),
    billing_name     text          NOT NULL,
    billing_address  text,
    currency         char(3)       NOT NULL DEFAULT 'HKD',
    subtotal         numeric(14,2) NOT NULL,
    discount_amount  numeric(14,2) NOT NULL DEFAULT 0,
    tax_amount       numeric(14,2) NOT NULL DEFAULT 0,
    total            numeric(14,2) NOT NULL,
    due_date         date,
    status           text          NOT NULL DEFAULT 'DRAFT',
    allocated_amount numeric(14,2) NOT NULL DEFAULT 0,
    credited_amount  numeric(14,2) NOT NULL DEFAULT 0,
    issued_at        timestamptz,
    void_reason      text,
    dept_id          uuid          NOT NULL REFERENCES department (id),
    owner_dept_id    uuid          NOT NULL REFERENCES department (id),
    created_at       timestamptz   NOT NULL DEFAULT now(),
    created_by       uuid,
    updated_at       timestamptz   NOT NULL DEFAULT now(),
    updated_by       uuid,
    version          int           NOT NULL DEFAULT 0,
    CONSTRAINT ck_invoice_status CHECK (status IN ('DRAFT', 'PENDING_REVIEW', 'ISSUED', 'VOID')),
    -- 不支持 0 元（或负数）发票：金额必须为正
    CONSTRAINT ck_invoice_total CHECK (total > 0 AND subtotal >= 0 AND tax_amount >= 0
        AND discount_amount >= 0),
    -- 三层金额恒等：小计 − 单头折扣 + 税额 = 合计（深拷贝后差异必须为 0）
    CONSTRAINT ck_invoice_balance CHECK (total = subtotal - discount_amount + tax_amount),
    CONSTRAINT ck_invoice_allocated CHECK (
        allocated_amount >= 0 AND credited_amount >= 0 AND allocated_amount + credited_amount <= total)
);
CREATE INDEX idx_invoice_order ON invoice (order_id);
CREATE INDEX idx_invoice_status ON invoice (status, created_at DESC);
CREATE INDEX idx_invoice_so ON invoice (finance_so_id);

CREATE TABLE invoice_line (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    invoice_id          uuid          NOT NULL REFERENCES invoice (id) ON DELETE CASCADE,
    line_no             int           NOT NULL,
    item_type           text          NOT NULL,
    description         text          NOT NULL,
    qty                 numeric(10,2) NOT NULL,
    unit                text          NOT NULL,
    unit_price_snapshot numeric(14,2) NOT NULL,
    rule_snapshot       jsonb         NOT NULL,
    discount_amount     numeric(14,2) NOT NULL DEFAULT 0,
    amount              numeric(14,2) NOT NULL,
    source_so_line_id   uuid          NOT NULL REFERENCES finance_sales_order_line (id),
    created_at          timestamptz   NOT NULL DEFAULT now(),
    created_by          uuid,
    updated_at          timestamptz   NOT NULL DEFAULT now(),
    updated_by          uuid,
    version             int           NOT NULL DEFAULT 0,
    CONSTRAINT uq_invoice_line UNIQUE (invoice_id, line_no),
    CONSTRAINT uq_invoice_line_source UNIQUE (invoice_id, source_so_line_id),
    CONSTRAINT ck_invoice_line_type CHECK (item_type IN (
        'PUMP_HOUR', 'OVERTIME', 'MATERIAL', 'TOWING', 'HOSE', 'NIGHT_SURCHARGE', 'OTHER')),
    CONSTRAINT ck_invoice_line_amounts CHECK (
        qty > 0 AND unit_price_snapshot >= 0 AND discount_amount >= 0 AND amount >= 0)
);

CREATE TABLE invoice_signature (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    invoice_id      uuid        NOT NULL REFERENCES invoice (id) ON DELETE CASCADE,
    invoice_version int         NOT NULL,
    signer_id       uuid        NOT NULL REFERENCES app_user (id),
    file_id         uuid        NOT NULL REFERENCES attachment (id),
    sign_hash       text        NOT NULL,
    signed_at       timestamptz NOT NULL DEFAULT now(),
    -- 签名绑定单据版本：版本任一变更都必须重新签名
    CONSTRAINT uq_invoice_signature UNIQUE (invoice_id, invoice_version)
);

COMMENT ON TABLE worksheet IS '施工單：一单一机一张；审核通过后锁定，重开需管理者并递增版本';
COMMENT ON COLUMN worksheet.client_request_id IS '移动端幂等键：离线队列重放命中即返回既有单据，不重复建单';
COMMENT ON COLUMN invoice.invoice_no IS '开票审批通过时取号；作废保留号码（VOID），保证序列连续不跳号';
COMMENT ON COLUMN quotation_line.rule_snapshot IS '行级计价快照：开单后切换 pricing_rule 亦不改变历史金额';
