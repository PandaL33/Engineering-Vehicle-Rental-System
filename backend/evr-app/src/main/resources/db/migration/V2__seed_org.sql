-- =====================================================================
-- V2 seed：8 部门 × 3 层级角色、演示账号、岗位字典
-- 演示口令（全部账号相同）：Evr@2026!   —— argon2id，见 README「本機啟動」
-- 注意：口令哈希为 argon2id 字符串，迁移脚本已关闭 Flyway 占位符替换（placeholder-replacement=false）。
-- =====================================================================

-- ---------- 部门（需求 §1.2 八个业务角色） ----------
INSERT INTO department (id, code, name, name_en, sort, is_active) VALUES
    ('d0000000-0000-4000-8000-000000000001', 'SALES', '營業部',     'Sales',          10, true),
    ('d0000000-0000-4000-8000-000000000002', 'OPS',   '營運部',     'Operations',     20, true),
    ('d0000000-0000-4000-8000-000000000003', 'TOW',   '拖車部',     'Towing',         30, true),
    ('d0000000-0000-4000-8000-000000000004', 'BLD',   '大樓部',     'Building',       40, true),
    ('d0000000-0000-4000-8000-000000000005', 'HOSE',  '散喉部',     'Hose',           50, true),
    ('d0000000-0000-4000-8000-000000000006', 'WH',    '倉庫維修部', 'Warehouse',      60, true),
    ('d0000000-0000-4000-8000-000000000007', 'FIN',   '財務會計部', 'Finance',        70, true),
    ('d0000000-0000-4000-8000-000000000008', 'MGMT',  '管理層',     'Management',     80, true);

-- ---------- 角色：7 部门 × 2 层级 + ADMIN + 移动端轻角色 ----------
INSERT INTO role (id, code, name, dept_code, is_system) VALUES
    ('a0000000-0000-4000-8000-000000000001', 'SALES_MEMBER', '營業部-成員',   'SALES', true),
    ('a0000000-0000-4000-8000-000000000002', 'SALES_HEAD',   '營業部-負責人', 'SALES', true),
    ('a0000000-0000-4000-8000-000000000003', 'OPS_MEMBER',   '營運部-成員',   'OPS',   true),
    ('a0000000-0000-4000-8000-000000000004', 'OPS_HEAD',     '營運部-負責人', 'OPS',   true),
    ('a0000000-0000-4000-8000-000000000005', 'TOW_MEMBER',   '拖車部-成員',   'TOW',   true),
    ('a0000000-0000-4000-8000-000000000006', 'TOW_HEAD',     '拖車部-負責人', 'TOW',   true),
    ('a0000000-0000-4000-8000-000000000007', 'BLD_MEMBER',   '大樓部-成員',   'BLD',   true),
    ('a0000000-0000-4000-8000-000000000008', 'BLD_HEAD',     '大樓部-負責人', 'BLD',   true),
    ('a0000000-0000-4000-8000-000000000009', 'HOSE_MEMBER',  '散喉部-成員',   'HOSE',  true),
    ('a0000000-0000-4000-8000-00000000000a', 'HOSE_HEAD',    '散喉部-負責人', 'HOSE',  true),
    ('a0000000-0000-4000-8000-00000000000b', 'WH_MEMBER',    '倉庫維修部-成員',   'WH', true),
    ('a0000000-0000-4000-8000-00000000000c', 'WH_HEAD',      '倉庫維修部-負責人', 'WH', true),
    ('a0000000-0000-4000-8000-00000000000d', 'FIN_MEMBER',   '財務會計部-成員',   'FIN', true),
    ('a0000000-0000-4000-8000-00000000000e', 'FIN_HEAD',     '財務會計部-負責人', 'FIN', true),
    ('a0000000-0000-4000-8000-00000000000f', 'ADMIN',        '系統管理者',    NULL,    true),
    ('a0000000-0000-4000-8000-000000000010', 'FIELD_WORKER', '移動端輕帳號',  'OPS',   true);

-- ---------- 角色权限（M0/M1：M16 组织 + M20 审计） ----------
-- 普通成员：org:read = SELF_CREATED（查自）
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, 'org:read', 'SELF_CREATED'
FROM role r WHERE r.code IN ('SALES_MEMBER','OPS_MEMBER','TOW_MEMBER','BLD_MEMBER','HOSE_MEMBER',
                             'WH_MEMBER','FIN_MEMBER','FIELD_WORKER');

-- 部门负责人：org:read = DEPT（本部门）
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, 'org:read', 'DEPT'
FROM role r WHERE r.code IN ('SALES_HEAD','OPS_HEAD','TOW_HEAD','BLD_HEAD','HOSE_HEAD','WH_HEAD','FIN_HEAD');

-- 管理者：全流程 + 组织维护 + 审计
INSERT INTO role_permission (id, role_id, perm_code, scope)
SELECT gen_random_uuid(), r.id, p.perm_code, p.scope
FROM role r
CROSS JOIN (VALUES ('org:read', 'ALL'), ('org:manage', 'ALL'), ('audit:read', 'DEPT')) AS p(perm_code, scope)
WHERE r.code = 'ADMIN';

-- ---------- 岗位字典（A-11：财务/会计同部门两岗位） ----------
INSERT INTO dict_item (id, type, code, label_zh_hant, sort) VALUES
    (gen_random_uuid(), 'POSITION', 'SALES_EXEC',   '營業代表',   10),
    (gen_random_uuid(), 'POSITION', 'OPS_DISPATCH', '調度員',     20),
    (gen_random_uuid(), 'POSITION', 'OPS_CREW',     '營運人員',   30),
    (gen_random_uuid(), 'POSITION', 'TOW_DRIVER',   '拖車司機',   40),
    (gen_random_uuid(), 'POSITION', 'BLD_PIPE',     '泵管工',     50),
    (gen_random_uuid(), 'POSITION', 'HOSE_LEAD',    '駁喉管工',   60),
    (gen_random_uuid(), 'POSITION', 'WH_KEEPER',    '倉庫管理員', 70),
    (gen_random_uuid(), 'POSITION', 'FIN_ORDER',    '財務開單',   80),
    (gen_random_uuid(), 'POSITION', 'FIN_ACCOUNT',  '會計開票',   90),
    (gen_random_uuid(), 'POSITION', 'MGMT_GM',      '總經理',    100);

-- ---------- 演示账号（口令均为 Evr@2026!） ----------
INSERT INTO app_user (id, employee_no, name, phone, email, password_hash, dept_id, position, level, status) VALUES
    ('b0000000-0000-4000-8000-000000000001', 'E0001', '系統管理員', '90000001', 'admin@evr.local',
     '$argon2id$v=19$m=4096,t=3,p=1$sLJjiTtT6FtR/w0YGmlNLw$cC6JEpX/mn+ftRmcf0quF0zAKiq2meoVagNdL1yYHNI',
     'd0000000-0000-4000-8000-000000000008', 'MGMT_GM',      'ADMIN',     'ACTIVE'),
    ('b0000000-0000-4000-8000-000000000002', 'E0101', '營運主管',   '90000002', 'ops.head@evr.local',
     '$argon2id$v=19$m=4096,t=3,p=1$sLJjiTtT6FtR/w0YGmlNLw$cC6JEpX/mn+ftRmcf0quF0zAKiq2meoVagNdL1yYHNI',
     'd0000000-0000-4000-8000-000000000002', 'OPS_DISPATCH', 'DEPT_HEAD', 'ACTIVE'),
    ('b0000000-0000-4000-8000-000000000003', 'E0102', '營運調度',   '90000003', 'ops.member@evr.local',
     '$argon2id$v=19$m=4096,t=3,p=1$sLJjiTtT6FtR/w0YGmlNLw$cC6JEpX/mn+ftRmcf0quF0zAKiq2meoVagNdL1yYHNI',
     'd0000000-0000-4000-8000-000000000002', 'OPS_CREW',     'MEMBER',    'ACTIVE'),
    ('b0000000-0000-4000-8000-000000000004', 'E0201', '營業代表',   '90000004', 'sales.member@evr.local',
     '$argon2id$v=19$m=4096,t=3,p=1$sLJjiTtT6FtR/w0YGmlNLw$cC6JEpX/mn+ftRmcf0quF0zAKiq2meoVagNdL1yYHNI',
     'd0000000-0000-4000-8000-000000000001', 'SALES_EXEC',   'MEMBER',    'ACTIVE'),
    ('b0000000-0000-4000-8000-000000000005', 'E0301', '財務開單',   '90000005', 'fin.member@evr.local',
     '$argon2id$v=19$m=4096,t=3,p=1$sLJjiTtT6FtR/w0YGmlNLw$cC6JEpX/mn+ftRmcf0quF0zAKiq2meoVagNdL1yYHNI',
     'd0000000-0000-4000-8000-000000000007', 'FIN_ORDER',    'MEMBER',    'ACTIVE'),
    ('b0000000-0000-4000-8000-000000000006', 'E0401', '拖車司機',   '90000006', 'tow.member@evr.local',
     '$argon2id$v=19$m=4096,t=3,p=1$sLJjiTtT6FtR/w0YGmlNLw$cC6JEpX/mn+ftRmcf0quF0zAKiq2meoVagNdL1yYHNI',
     'd0000000-0000-4000-8000-000000000003', 'TOW_DRIVER',   'MEMBER',    'ACTIVE');

-- ---------- 用户角色 ----------
INSERT INTO user_role (user_id, role_id) VALUES
    ('b0000000-0000-4000-8000-000000000001', 'a0000000-0000-4000-8000-00000000000f'),
    ('b0000000-0000-4000-8000-000000000002', 'a0000000-0000-4000-8000-000000000004'),
    ('b0000000-0000-4000-8000-000000000003', 'a0000000-0000-4000-8000-000000000003'),
    ('b0000000-0000-4000-8000-000000000004', 'a0000000-0000-4000-8000-000000000001'),
    ('b0000000-0000-4000-8000-000000000005', 'a0000000-0000-4000-8000-00000000000d'),
    ('b0000000-0000-4000-8000-000000000006', 'a0000000-0000-4000-8000-000000000005');
