-- =====================================================================
-- V6：M-07 一致性兜底补强
--  复审问题：trg_assignment_booking_guard 只校验了 booking 的 resource_type / source_id /
--  status / occupied 非空，没有校验 booking.resource_id 是否等于 assignment.pump_id /
--  operator_id，也没有校验 source_type = 'ASSIGNMENT'，更没有显式要求 occupied 非 NULL。
--  这样"拿别人的泵車占用挂到本派工"或"挂维修占用"都能绕过兜底。
-- =====================================================================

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
        IF pb.id IS NULL
            OR pb.resource_type <> 'PUMP'
            OR pb.source_type <> 'ASSIGNMENT'
            OR pb.resource_id IS DISTINCT FROM NEW.pump_id          -- M-07：必须是本派工的那台車
            OR pb.source_id IS DISTINCT FROM NEW.id
            OR pb.status = 'RELEASED'
            OR pb.occupied IS NULL
            OR isempty(pb.occupied) THEN
            RAISE EXCEPTION '泵車占用 booking 不合法（M-07）' USING ERRCODE = '23514';
        END IF;
        SELECT * INTO ob FROM resource_booking WHERE id = NEW.operator_booking_id;
        IF ob.id IS NULL
            OR ob.resource_type <> 'OPERATOR'
            OR ob.source_type <> 'ASSIGNMENT'
            OR ob.resource_id IS DISTINCT FROM NEW.operator_id      -- M-07：必须是本派工的那位機手
            OR ob.source_id IS DISTINCT FROM NEW.id
            OR ob.status = 'RELEASED'
            OR ob.occupied IS NULL
            OR isempty(ob.occupied) THEN
            RAISE EXCEPTION '機手占用 booking 不合法（M-07）' USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END $$;

-- 换車/换人同样要复核 booking 与资源的对应关系
DROP TRIGGER IF EXISTS trg_assignment_booking_guard ON assignment;
CREATE TRIGGER trg_assignment_booking_guard
    BEFORE INSERT OR UPDATE OF pump_id, operator_id, pump_booking_id, operator_booking_id,
        status, work_date, requirement_id, order_id
    ON assignment
    FOR EACH ROW EXECUTE FUNCTION trg_assignment_booking_guard();

COMMENT ON FUNCTION trg_assignment_booking_guard() IS
    'M-07：booking 与派工双向一致（资源、来源、状态、非空区间），挂错资源即拒写';
