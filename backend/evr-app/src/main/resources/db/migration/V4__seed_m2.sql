-- =====================================================================
-- V4 seed：M2 派工派车基线数据（型号 / 泵車 / 機手 / 客户 / 地盤 / 黑名单 / 字典 / 角色权限）
-- 与 docs/test-cases.md §1.3 基线数据一致，供集成测试与本地演示共用。
-- 演示口令仍为 Evr@2026!（argon2id，与 V2 同一哈希）。
-- =====================================================================

-- ---------- 泵車型号 ----------
INSERT INTO pump_model (id, code, name, size_class, boom_length, footprint_l, footprint_w, chassis_height, tare_weight, is_active) VALUES
    ('c0000000-0000-4000-8000-000000000046', 'PM-46', '46米泵車', 'BIG',   46, 11.5, 4.8, 3.0, 32000, true),
    ('c0000000-0000-4000-8000-000000000052', 'PM-52', '52米泵車', 'BIG',   52, 12.0, 5.0, 3.1, 36000, true),
    ('c0000000-0000-4000-8000-000000000036', 'PM-36', '36米泵車', 'SMALL', 36,  9.5, 4.2, 2.8, 26000, true);

-- ---------- 泵車（WH 部门持有） ----------
INSERT INTO pump (id, pump_no, model_id, plate_no, owner_type, admin_status, chassis_height,
                  inspection_expiry, insurance_expiry, dept_id) VALUES
    ('e0000000-0000-4000-8000-000000000101', 'P-101', 'c0000000-0000-4000-8000-000000000046', 'HK-101', 'SELF',
     'ACTIVE',           3.0, date '2027-06-30', date '2027-06-30', 'd0000000-0000-4000-8000-000000000006'),
    ('e0000000-0000-4000-8000-000000000102', 'P-102', 'c0000000-0000-4000-8000-000000000046', 'HK-102', 'SELF',
     'ACTIVE',           3.0, date '2026-12-01', date '2027-06-30', 'd0000000-0000-4000-8000-000000000006'),
    ('e0000000-0000-4000-8000-000000000103', 'P-103', 'c0000000-0000-4000-8000-000000000052', 'HK-103', 'SELF',
     'MAINTENANCE_LOCK', 3.1, date '2027-06-30', date '2027-06-30', 'd0000000-0000-4000-8000-000000000006'),
    ('e0000000-0000-4000-8000-000000000104', 'P-104', 'c0000000-0000-4000-8000-000000000036', 'HK-104', 'SELF',
     'ACTIVE',           2.8, date '2027-06-30', date '2027-06-30', 'd0000000-0000-4000-8000-000000000006'),
    ('e0000000-0000-4000-8000-000000000105', 'P-105', 'c0000000-0000-4000-8000-000000000046', 'HK-105', 'SELF',
     'ACTIVE',           3.5, date '2027-06-30', date '2027-06-30', 'd0000000-0000-4000-8000-000000000006');

INSERT INTO pump_document (id, pump_id, doc_type, doc_no, valid_from, valid_to, verified_at, created_by) VALUES
    (gen_random_uuid(), 'e0000000-0000-4000-8000-000000000101', 'INSPECTION', 'INS-101', date '2026-07-01', date '2027-06-30', now(), 'b0000000-0000-4000-8000-000000000001'),
    (gen_random_uuid(), 'e0000000-0000-4000-8000-000000000102', 'INSPECTION', 'INS-102', date '2025-12-01', date '2026-12-01', now(), 'b0000000-0000-4000-8000-000000000001');

-- ---------- 機手（OPS 部门） ----------
INSERT INTO operator (id, operator_no, name, level, phone, home_address, home_geo_lat, home_geo_lng,
                      employment, status, dept_id) VALUES
    ('f0000000-0000-4000-8000-000000000001', 'OP-001', '陳大文', 'BIG',   '91000001', '九龍啟德', 22.3300, 114.1900, 'SELF', 'AVAILABLE', 'd0000000-0000-4000-8000-000000000002'),
    ('f0000000-0000-4000-8000-000000000002', 'OP-002', '李小明', 'SMALL', '91000002', '荃灣',     22.3700, 114.1100, 'SELF', 'AVAILABLE', 'd0000000-0000-4000-8000-000000000002'),
    ('f0000000-0000-4000-8000-000000000003', 'OP-003', '黃志強', 'BIG',   '91000003', '沙田',     22.3800, 114.1900, 'SELF', 'AVAILABLE', 'd0000000-0000-4000-8000-000000000002'),
    ('f0000000-0000-4000-8000-000000000004', 'OP-004', '張國榮', 'BIG',   '91000004', '觀塘',     22.3200, 114.2200, 'SELF', 'AVAILABLE', 'd0000000-0000-4000-8000-000000000002');

INSERT INTO operator_license (operator_id, license_type, license_no, valid_from, valid_to, verified, created_by) VALUES
    ('f0000000-0000-4000-8000-000000000001', 'LICENSE_TYPE', 'LIC-001', date '2025-01-01', date '2027-12-31', true, 'b0000000-0000-4000-8000-000000000001'),
    ('f0000000-0000-4000-8000-000000000002', 'LICENSE_TYPE', 'LIC-002', date '2025-01-01', date '2027-12-31', true, 'b0000000-0000-4000-8000-000000000001'),
    ('f0000000-0000-4000-8000-000000000003', 'LICENSE_TYPE', 'LIC-003', date '2024-01-01', date '2026-11-30', true, 'b0000000-0000-4000-8000-000000000001'),
    ('f0000000-0000-4000-8000-000000000004', 'LICENSE_TYPE', 'LIC-004', date '2025-01-01', date '2027-12-31', true, 'b0000000-0000-4000-8000-000000000001');

INSERT INTO operator_skill (operator_id, pump_model_id, job_count, score) VALUES
    ('f0000000-0000-4000-8000-000000000001', 'c0000000-0000-4000-8000-000000000046', 120, 0.92),
    ('f0000000-0000-4000-8000-000000000002', 'c0000000-0000-4000-8000-000000000036',  60, 0.80),
    ('f0000000-0000-4000-8000-000000000003', 'c0000000-0000-4000-8000-000000000046',  90, 0.75),
    ('f0000000-0000-4000-8000-000000000004', 'c0000000-0000-4000-8000-000000000046',  70, 0.70);

-- ---------- 客户与地盤 ----------
INSERT INTO customer (id, customer_no, name, name_en, sap_code, contact_person, phone, billing_address,
                      payment_term_days, currency, credit_status, status, dept_id, created_by) VALUES
    ('ac000000-0000-4000-8000-000000000001', 'CUS-000001', '恒基工程', 'Henderson Engineering', '100234',
     '陳生', '91234567', '香港中環', 30, 'HKD', 'NORMAL', 'ACTIVE', 'd0000000-0000-4000-8000-000000000001',
     'b0000000-0000-4000-8000-000000000004');

INSERT INTO site (id, site_no, name, customer_id, address, geo_lat, geo_lng, supervisor_name, supervisor_phone,
                  access_from, access_to, requires_inspection, specified_pump_model_id, max_footprint_l,
                  max_footprint_w, max_chassis_height, default_hose_workers, zone, dept_id, created_by) VALUES
    ('ad000000-0000-4000-8000-000000000001', 'ST-01', '啟德天璽', 'ac000000-0000-4000-8000-000000000001',
     '九龍啟德', 22.3300, 114.2000, '陳生', '91234567', time '08:00', time '18:00', true,
     'c0000000-0000-4000-8000-000000000046', 12.0, 5.0, 3.2, 2, 'KOWLOON',
     'd0000000-0000-4000-8000-000000000001', 'b0000000-0000-4000-8000-000000000004'),
    ('ad000000-0000-4000-8000-000000000002', 'ST-02', '荃灣工地', 'ac000000-0000-4000-8000-000000000001',
     '新界荃灣', 22.3700, 114.1100, '李生', '92345678', time '08:00', time '18:00', false,
     NULL, NULL, NULL, NULL, 0, 'NEW_TERRITORIES',
     'd0000000-0000-4000-8000-000000000001', 'b0000000-0000-4000-8000-000000000004');

INSERT INTO site_operator_blacklist (site_id, operator_id, reason, added_by) VALUES
    ('ad000000-0000-4000-8000-000000000001', 'f0000000-0000-4000-8000-000000000004', '客戶指定不接受', 'b0000000-0000-4000-8000-000000000004');

-- ---------- 系统配置字典（M-04：默认时段与缓冲不再硬编码） ----------
INSERT INTO dict_item (id, type, code, label_zh_hant, sort, remark) VALUES
    (gen_random_uuid(), 'DEFAULT_BUFFER',  '30',          '默認轉場緩衝（分鐘）', 10, '派工时段前后单向取大'),
    (gen_random_uuid(), 'DEFAULT_WINDOW',  '08:00-18:00', '默認作業時段',        20, '地盤未配置進場窗時使用'),
    (gen_random_uuid(), 'DRAFT_TTL_HOURS', '24',          '派工草稿有效期（小時）', 30, '超時未提交提醒');

-- ---------- 部门负责人演示账号（TOW/BLD/HOSE/WH，供四部门会签与 M2 测试） ----------
INSERT INTO app_user (id, employee_no, name, phone, email, password_hash, dept_id, position, level, status) VALUES
    ('b0000000-0000-4000-8000-000000000007', 'E0402', '拖車主管', '90000007', 'tow.head@evr.local',
     '$argon2id$v=19$m=4096,t=3,p=1$sLJjiTtT6FtR/w0YGmlNLw$cC6JEpX/mn+ftRmcf0quF0zAKiq2meoVagNdL1yYHNI',
     'd0000000-0000-4000-8000-000000000003', 'TOW_DRIVER',   'DEPT_HEAD', 'ACTIVE'),
    ('b0000000-0000-4000-8000-000000000008', 'E0501', '大樓主管', '90000008', 'bld.head@evr.local',
     '$argon2id$v=19$m=4096,t=3,p=1$sLJjiTtT6FtR/w0YGmlNLw$cC6JEpX/mn+ftRmcf0quF0zAKiq2meoVagNdL1yYHNI',
     'd0000000-0000-4000-8000-000000000004', 'BLD_PIPE',     'DEPT_HEAD', 'ACTIVE'),
    ('b0000000-0000-4000-8000-000000000009', 'E0601', '散喉主管', '90000009', 'hose.head@evr.local',
     '$argon2id$v=19$m=4096,t=3,p=1$sLJjiTtT6FtR/w0YGmlNLw$cC6JEpX/mn+ftRmcf0quF0zAKiq2meoVagNdL1yYHNI',
     'd0000000-0000-4000-8000-000000000005', 'HOSE_LEAD',    'DEPT_HEAD', 'ACTIVE'),
    ('b0000000-0000-4000-8000-00000000000a', 'E0701', '倉庫主管', '90000010', 'wh.head@evr.local',
     '$argon2id$v=19$m=4096,t=3,p=1$sLJjiTtT6FtR/w0YGmlNLw$cC6JEpX/mn+ftRmcf0quF0zAKiq2meoVagNdL1yYHNI',
     'd0000000-0000-4000-8000-000000000006', 'WH_KEEPER',    'DEPT_HEAD', 'ACTIVE');

INSERT INTO user_role (user_id, role_id) VALUES
    ('b0000000-0000-4000-8000-000000000007', 'a0000000-0000-4000-8000-000000000006'),
    ('b0000000-0000-4000-8000-000000000008', 'a0000000-0000-4000-8000-000000000008'),
    ('b0000000-0000-4000-8000-000000000009', 'a0000000-0000-4000-8000-00000000000a'),
    ('b0000000-0000-4000-8000-00000000000a', 'a0000000-0000-4000-8000-00000000000c');

-- ---------- M2 角色权限（§5.2 权限码 × 数据范围） ----------
-- 销售部：客户/地盤/订单本部门读写
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, p.scope
FROM role r
CROSS JOIN (VALUES
    ('customer:read', 'DEPT'), ('customer:create', 'DEPT'), ('customer:update', 'DEPT'),
    ('site:read', 'DEPT'), ('site:update', 'DEPT'),
    ('order:read', 'DEPT'), ('order:create', 'DEPT'), ('order:update', 'DEPT'),
    ('dispatch:read', 'ALL')
) AS p (perm_code, scope)
WHERE r.code IN ('SALES_MEMBER', 'SALES_HEAD');

-- Operation：派工派车核心（泵車/機手可读全量，派工限本部门订单）
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, p.scope
FROM role r
CROSS JOIN (VALUES
    ('customer:read', 'ALL'), ('customer:create', 'DEPT'), ('customer:update', 'DEPT'),
    ('site:read', 'ALL'), ('site:update', 'DEPT'), ('site:blacklist', 'DEPT'),
    ('order:read', 'ALL'), ('order:create', 'DEPT'), ('order:update', 'ALL'),
    ('order:confirm', 'ALL'), ('order:cancel', 'ALL'),
    ('dispatch:read', 'DEPT'), ('dispatch:assign', 'DEPT'),
    ('pump:read', 'ALL'), ('operator:read', 'ALL'), ('operator:update', 'DEPT'),
    ('task:read', 'DEPT'), ('alert:read', 'ALL')
) AS p (perm_code, scope)
WHERE r.code IN ('OPS_MEMBER', 'OPS_HEAD');

-- Operation 负责人可审派工（T10/T11）
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, 'dispatch:approve', 'DEPT'
FROM role r WHERE r.code = 'OPS_HEAD';

-- 四部门：订单按「已下发且涉及本部门任务」可见，任务本部门读写，负责人可审
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, p.scope
FROM role r
CROSS JOIN (VALUES ('order:read', 'DEPT_DOWNSTREAM'), ('task:read', 'DEPT'), ('task:update', 'DEPT'))
    AS p (perm_code, scope)
WHERE r.code IN ('TOW_MEMBER', 'TOW_HEAD', 'BLD_MEMBER', 'BLD_HEAD', 'HOSE_MEMBER', 'HOSE_HEAD',
                 'WH_MEMBER', 'WH_HEAD');

INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, 'task:approve', 'DEPT'
FROM role r WHERE r.code IN ('TOW_HEAD', 'BLD_HEAD', 'HOSE_HEAD', 'WH_HEAD');

-- 散喉部：实派駁喉工
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, 'hose:assign', 'DEPT'
FROM role r WHERE r.code IN ('HOSE_MEMBER', 'HOSE_HEAD');

-- 倉庫維修部：泵車台账、状态与维修
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, p.scope
FROM role r
CROSS JOIN (VALUES ('pump:read', 'DEPT'), ('pump:update', 'DEPT'), ('pump:status', 'DEPT'),
                   ('pump:maintenance', 'DEPT'))
    AS p (perm_code, scope)
WHERE r.code IN ('WH_MEMBER', 'WH_HEAD');

-- 财务：只读订单（M2 阶段）
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, 'order:read', 'DEPT'
FROM role r WHERE r.code IN ('FIN_MEMBER', 'FIN_HEAD');

-- 管理者：M2 全量
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, 'ALL'
FROM role r
CROSS JOIN (VALUES
    ('customer:read'), ('customer:create'), ('customer:update'),
    ('site:read'), ('site:update'), ('site:blacklist'),
    ('order:read'), ('order:create'), ('order:update'), ('order:confirm'), ('order:cancel'),
    ('dispatch:read'), ('dispatch:assign'), ('dispatch:approve'),
    ('pump:read'), ('pump:update'), ('pump:status'), ('pump:maintenance'),
    ('operator:read'), ('operator:update'),
    ('task:read'), ('task:update'), ('task:approve'), ('hose:assign'), ('alert:read')
) AS p (perm_code)
WHERE r.code = 'ADMIN';
