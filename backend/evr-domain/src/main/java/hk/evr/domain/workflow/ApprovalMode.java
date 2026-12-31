package hk.evr.domain.workflow;

/** 审批实例模式（§3.8：SEQUENTIAL 单审 / COUNTERSIGN 并行会签）。 */
public enum ApprovalMode {
    SEQUENTIAL,
    COUNTERSIGN
}
