-- =====================================================================
-- V7：第二轮复审整改
--   1) M-04：占用区间回到「原始作業窗口」，緩衝只做快照（assignment.buffer_*_min），
--      鄰接間距改由服務層探測，杜絕前後緩衝相加把 12:30 的合法間隔誤判為衝突。
--   2) M-07：assignment 的泵車/機手 booking 補 UNIQUE 聲明（一筆占用只能被一條派工引用）。
--   3) T17a：approval_instance.revision_sum 改為 64 位「派工指紋」，用內容而非計數判定
--      「有無實質變更」，避免加了再刪刷計數。
-- =====================================================================

ALTER TABLE approval_instance
    ALTER COLUMN revision_sum TYPE bigint;
COMMENT ON COLUMN approval_instance.revision_sum IS
    'T17a 派工指紋（64 位雜湊，覆蓋機手/泵車/時段/駁喉人數），非累加計數';

ALTER TABLE assignment
    ADD CONSTRAINT uq_assignment_pump_booking UNIQUE (pump_booking_id);
ALTER TABLE assignment
    ADD CONSTRAINT uq_assignment_operator_booking UNIQUE (operator_booking_id);

-- seq_no 是「同一需求行的第幾台車（接力/候補）」，不是每台車各自的序號：
-- 舊唯一鍵帶了 pump_id，導致同需求行兩台車可都拿 1，接力語義與並發保護同時失效。
ALTER TABLE assignment DROP CONSTRAINT uq_assignment_seq;
ALTER TABLE assignment ADD CONSTRAINT uq_assignment_seq UNIQUE (requirement_id, seq_no);

