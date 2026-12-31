-- =====================================================================
-- V10：M4 种子（材料 / 计价规则 / 客户协议价 / 销售与财务负责人 / 权限）
-- 口径：
--   * 计价规则默认值来自需求文档（标准台班 8h、加班 1.5 倍、最低计费 8h、拖车 800）；
--   * 协议价命中只覆盖单价并置偏差标记，不修改规则快照；
--   * 销售负责人（E0202）用于 AP-8 报价审批，财务负责人（E0302）用于 AP-9/AP-10。
-- =====================================================================

-- ---------- 材料主数据 ----------
INSERT INTO material (id, code, name, unit, default_price, effective_from) VALUES
    ('ab000000-0000-4000-8000-000000000001', 'CEM-01',  '水泥',        'BAG', 68.00,  date '2026-01-01'),
    ('ab000000-0000-4000-8000-000000000002', 'ADD-01',  '外加劑',      'L',   120.00, date '2026-01-01'),
    ('ab000000-0000-4000-8000-000000000003', 'PIPE-3',  '3吋泵管',     'M',   45.00,  date '2026-01-01'),
    ('ab000000-0000-4000-8000-000000000004', 'HOSE-2',  '2吋駁喉',     'M',   30.00,  date '2026-01-01');

-- ---------- 计价规则（同日多条由 EXCLUDE + 触发器保证互斥） ----------
INSERT INTO pricing_rule (id, code, standard_hours, overtime_multiplier, min_charge_hours,
                          base_hour_rate, night_surcharge_pct, holiday_surcharge_pct,
                          towing_fee, hose_fee_per_person, effective_from)
VALUES ('ab000000-0000-4000-8000-000000000101', 'STANDARD', 8.0, 1.5, 8.0,
        2800.00, 0, 0, 800.00, 300.00, date '2026-01-01');

-- ---------- 客户协议价（演示：泵送台班低于标准价 → 偏差标记） ----------
INSERT INTO customer_price_agreement (id, customer_id, item_type, pump_model_id, unit_price,
                                      currency, effective_from) VALUES
    ('ab000000-0000-4000-8000-000000000201', 'ac000000-0000-4000-8000-000000000001', 'PUMP_HOUR',
     'c0000000-0000-4000-8000-000000000046', 2600.00, 'HKD', date '2026-01-01'),
    ('ab000000-0000-4000-8000-000000000202', 'ac000000-0000-4000-8000-000000000001', 'OVERTIME',
     'c0000000-0000-4000-8000-000000000046', 3900.00, 'HKD', date '2026-01-01');

-- ---------- 销售负责人 / 财务负责人（AP-8 / AP-9 / AP-10 审批人） ----------
INSERT INTO app_user (id, employee_no, name, phone, email, password_hash, dept_id, position, level, status) VALUES
    ('b0000000-0000-4000-8000-00000000000b', 'E0202', '營業主管', '90000011', 'sales.head@evr.local',
     '$argon2id$v=19$m=4096,t=3,p=1$sLJjiTtT6FtR/w0YGmlNLw$cC6JEpX/mn+ftRmcf0quF0zAKiq2meoVagNdL1yYHNI',
     'd0000000-0000-4000-8000-000000000001', 'SALES_EXEC', 'DEPT_HEAD', 'ACTIVE'),
    ('b0000000-0000-4000-8000-00000000000c', 'E0302', '財務主管', '90000012', 'fin.head@evr.local',
     '$argon2id$v=19$m=4096,t=3,p=1$sLJjiTtT6FtR/w0YGmlNLw$cC6JEpX/mn+ftRmcf0quF0zAKiq2meoVagNdL1yYHNI',
     'd0000000-0000-4000-8000-000000000007', 'FIN_ACCOUNT', 'DEPT_HEAD', 'ACTIVE');

INSERT INTO user_role (user_id, role_id) VALUES
    ('b0000000-0000-4000-8000-00000000000b', 'a0000000-0000-4000-8000-000000000002'),
    ('b0000000-0000-4000-8000-00000000000c', 'a0000000-0000-4000-8000-00000000000e');

-- ---------- M4 权限码（§5.2） ----------
-- Operation：施工單录入、提交与审核（AP-7）
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, 'DEPT'
FROM role r
CROSS JOIN (VALUES ('worksheet:read'), ('worksheet:create'), ('worksheet:update'),
                   ('worksheet:submit'), ('material:read'),
                   ('attachment:read'), ('attachment:upload'))
    AS p (perm_code)
WHERE r.code IN ('OPS_MEMBER', 'OPS_HEAD')
ON CONFLICT (role_id, perm_code) DO NOTHING;

INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, 'worksheet:approve', 'DEPT'
FROM role r WHERE r.code = 'OPS_HEAD'
ON CONFLICT (role_id, perm_code) DO NOTHING;

-- 销售：报价录入与（负责人）审批；销售需对全量 Invoice 签名
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, 'DEPT'
FROM role r
CROSS JOIN (VALUES ('quotation:read'), ('quotation:create'), ('quotation:update'), ('material:read'))
    AS p (perm_code)
WHERE r.code IN ('SALES_MEMBER', 'SALES_HEAD')
ON CONFLICT (role_id, perm_code) DO NOTHING;

INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, 'quotation:approve', 'DEPT'
FROM role r WHERE r.code = 'SALES_HEAD'
ON CONFLICT (role_id, perm_code) DO NOTHING;

INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, 'ALL'
FROM role r
CROSS JOIN (VALUES ('invoice:read'), ('invoice:sign'), ('attachment:read')) AS p (perm_code)
WHERE r.code IN ('SALES_MEMBER', 'SALES_HEAD')
ON CONFLICT (role_id, perm_code) DO UPDATE SET scope = 'ALL', updated_at = now();

-- 财务：报价全量只读、销售订单与发票录入；负责人审批
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, p.scope
FROM role r
CROSS JOIN (VALUES ('quotation:read', 'ALL'), ('order:read', 'ALL'), ('material:read', 'DEPT'),
                   ('finso:read', 'DEPT'), ('finso:create', 'DEPT'),
                   ('invoice:read', 'DEPT'), ('invoice:create', 'DEPT'),
                   ('invoice:send', 'DEPT'), ('invoice:void', 'DEPT'),
                   ('attachment:read', 'ALL'))
    AS p (perm_code, scope)
WHERE r.code IN ('FIN_MEMBER', 'FIN_HEAD')
ON CONFLICT (role_id, perm_code) DO UPDATE SET scope = EXCLUDED.scope, updated_at = now();

INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, 'DEPT'
FROM role r
CROSS JOIN (VALUES ('finso:approve'), ('invoice:approve')) AS p (perm_code)
WHERE r.code = 'FIN_HEAD'
ON CONFLICT (role_id, perm_code) DO NOTHING;

-- 管理者：M4 全量
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, 'ALL'
FROM role r
CROSS JOIN (VALUES
    ('worksheet:read'), ('worksheet:create'), ('worksheet:update'), ('worksheet:submit'),
    ('worksheet:approve'), ('worksheet:reopen'),
    ('quotation:read'), ('quotation:create'), ('quotation:update'), ('quotation:approve'),
    ('finso:read'), ('finso:create'), ('finso:approve'),
    ('invoice:read'), ('invoice:create'), ('invoice:sign'), ('invoice:approve'),
    ('invoice:send'), ('invoice:void'),
    ('material:read'), ('attachment:read'), ('attachment:upload'),
    ('payment:read'), ('payment:create'), ('creditnote:create')
) AS p (perm_code)
WHERE r.code = 'ADMIN'
ON CONFLICT (role_id, perm_code) DO UPDATE SET scope = 'ALL', updated_at = now();
