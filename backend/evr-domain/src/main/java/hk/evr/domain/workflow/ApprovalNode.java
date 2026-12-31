package hk.evr.domain.workflow;

import java.util.List;

/**
 * 审批节点定义（tech-design-v1.5 §3.8 的 nodes / §6.2）。
 *
 * <p>M3 只落 M2/M3 业务链路上的两个节点：AP-2（Operation 负责人审派工，串签）与
 * AP-3~6（四部门并行会签）。节点配置随流程定义发布（P1 再做 approval_flow 配置界面），
 * 这里用枚举固化「应有审批数/模式/SLA/驳回目标状态」，避免建实例时散落魔法值。
 *
 * <p>关键口径：{@link #expectedTaskCount()} 必须与引擎实际建的任务数同源（R-6），
 * 因此会签节点的应有数=部门数，串签节点恒为 1。
 *
 * <p>SLA 只是**默认值**：运行期取 {@code evr.approval.sla.*} 配置（见 ApprovalSlaProperties），
 * 枚举里的 {@link #defaultSlaHours()} 仅作缺省回退，不允许再散落魔法数字。
 */
public enum ApprovalNode {

    /** AP-2：Operation 负责人确认派工（S5 → S6），驳回回 S4。 */
    AP_2("AP-2", ApprovalMode.SEQUENTIAL, ApprovalQuorum.ALL, 4, "DEPT_HEAD",
            List.of("OPS"), "S4"),

    /** AP-3~6：拖车/大楼/散喉/仓库维修四部门并行会签（S6 → S7），任一驳回回 S5。 */
    AP_3_6("AP-3~6", ApprovalMode.COUNTERSIGN, ApprovalQuorum.ALL, 2, "DEPT_HEAD",
            List.of("TOW", "BLD", "HOSE", "WH"), "S5"),

    /** AP-7：Operation 负责人审核施工單（PENDING → APPROVED，驳回回 DRAFT 供补录）。 */
    AP_7("AP-7", ApprovalMode.SEQUENTIAL, ApprovalQuorum.ALL, 8, "DEPT_HEAD",
            List.of("OPS"), "DRAFT"),

    /** AP-8：销售负责人审核报价单（PENDING → APPROVED，驳回回 DRAFT）。 */
    AP_8("AP-8", ApprovalMode.SEQUENTIAL, ApprovalQuorum.ALL, 8, "DEPT_HEAD",
            List.of("SALES"), "DRAFT"),

    /** AP-9：财务负责人审核销售订单（金额差异必须为 0 才可过审）。 */
    AP_9("AP-9", ApprovalMode.SEQUENTIAL, ApprovalQuorum.ALL, 8, "DEPT_HEAD",
            List.of("FIN"), "DRAFT"),

    /** AP-10：财务负责人审核 Invoice（通过时取号并置 ISSUED）。 */
    AP_10("AP-10", ApprovalMode.SEQUENTIAL, ApprovalQuorum.ALL, 8, "DEPT_HEAD",
            List.of("FIN"), "DRAFT");

    private final String code;
    private final ApprovalMode mode;
    private final ApprovalQuorum quorum;
    private final int slaHours;
    private final String role;
    private final List<String> deptCodes;
    private final String onRejectStatus;

    ApprovalNode(String code, ApprovalMode mode, ApprovalQuorum quorum, int slaHours, String role,
                 List<String> deptCodes, String onRejectStatus) {
        this.code = code;
        this.mode = mode;
        this.quorum = quorum;
        this.slaHours = slaHours;
        this.role = role;
        this.deptCodes = deptCodes;
        this.onRejectStatus = onRejectStatus;
    }

    public String code() {
        return code;
    }

    public ApprovalMode mode() {
        return mode;
    }

    public ApprovalQuorum quorum() {
        return quorum;
    }

    public int defaultSlaHours() {
        return slaHours;
    }

    public String role() {
        return role;
    }

    public List<String> deptCodes() {
        return deptCodes;
    }

    public String onRejectStatus() {
        return onRejectStatus;
    }

    /** 会签节点的应有票数＝部门数；串签恒 1（R-6：与实建任务同源）。 */
    public int expectedTaskCount() {
        return mode == ApprovalMode.COUNTERSIGN ? deptCodes.size() : 1;
    }

    public static ApprovalNode byCode(String code) {
        for (ApprovalNode node : values()) {
            if (node.code.equals(code)) {
                return node;
            }
        }
        throw new IllegalArgumentException("未知審批節點：" + code);
    }
}
