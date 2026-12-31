package hk.evr.app.config;

import hk.evr.domain.workflow.ApprovalNode;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 审批 SLA 配置（IC-3 复审建议）：节点枚举只保留默认值，运行期以配置为准。
 *
 * <p>示例（application.yml）：
 * <pre>
 * evr:
 *   approval:
 *     sla:
 *       ap2-hours: 4
 *       countersign-hours: 2
 * </pre>
 */
@ConfigurationProperties(prefix = "evr.approval.sla")
public class ApprovalSlaProperties {

    /** AP-2 单审节点时长（小时），默认 4。 */
    private int ap2Hours = 4;
    /** 四部门并行会签时长（小时），默认 2。 */
    private int countersignHours = 2;
    /** 单据单审（AP-7～AP-10）时长（小时），默认 8。 */
    private int documentHours = 8;

    /** 节点对应的 SLA 时长；非正数视为未配置，回退节点默认值。 */
    public int hoursFor(ApprovalNode node) {
        int configured;
        if (node == ApprovalNode.AP_2) {
            configured = ap2Hours;
        } else if (node.mode() == hk.evr.domain.workflow.ApprovalMode.COUNTERSIGN) {
            configured = countersignHours;
        } else {
            configured = documentHours;
        }
        return configured > 0 ? configured : node.defaultSlaHours();
    }

    public int getAp2Hours() {
        return ap2Hours;
    }

    public void setAp2Hours(int ap2Hours) {
        this.ap2Hours = ap2Hours;
    }

    public int getCountersignHours() {
        return countersignHours;
    }

    public void setCountersignHours(int countersignHours) {
        this.countersignHours = countersignHours;
    }

    public int getDocumentHours() {
        return documentHours;
    }

    public void setDocumentHours(int documentHours) {
        this.documentHours = documentHours;
    }
}
