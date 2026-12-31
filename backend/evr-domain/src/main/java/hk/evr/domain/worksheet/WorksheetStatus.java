package hk.evr.domain.worksheet;

import java.util.Arrays;
import java.util.List;

/**
 * 施工單状态机（§3.6 / AC-20）。
 *
 * <pre>
 * DRAFT ──提交(≥1照片)──▶ PENDING ──AP-7通過──▶ APPROVED（鎖定）
 *   ▲                        │
 *   └──────駁回（可補錄）──────┘
 * APPROVED ──管理者重開──▶ DRAFT（version+1，舊審批實例保留）
 * </pre>
 *
 * <p>只有 DRAFT/REJECTED 可编辑；APPROVED 后任何业务字段不得变更（审核锁定）。
 */
public final class WorksheetStatus {

    public static final String DRAFT = "DRAFT";
    public static final String PENDING = "PENDING";
    public static final String APPROVED = "APPROVED";
    public static final String REJECTED = "REJECTED";

    /** 一式三份：白（客户）/蓝（公司）/黄（工人）。 */
    public static final String COPY_WHITE = "WHITE";
    public static final String COPY_BLUE = "BLUE";
    public static final String COPY_YELLOW = "YELLOW";

    public static final List<String> COPY_COLORS = Arrays.asList(COPY_WHITE, COPY_BLUE, COPY_YELLOW);

    private WorksheetStatus() {
    }

    public static boolean editable(String status) {
        return DRAFT.equals(status) || REJECTED.equals(status);
    }

    public static boolean submitted(String status) {
        return PENDING.equals(status) || APPROVED.equals(status);
    }
}
