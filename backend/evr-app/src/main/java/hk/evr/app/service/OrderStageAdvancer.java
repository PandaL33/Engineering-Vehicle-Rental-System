package hk.evr.app.service;

import hk.evr.common.api.RequestContext;
import hk.evr.common.errors.BizException;
import hk.evr.common.scope.ScopeContext;
import hk.evr.domain.order.OrderAction;
import hk.evr.infra.db.entity.RentalOrderRow;
import hk.evr.infra.repository.OrderRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * 订单阶段推进（T20–T24）。
 *
 * <p>幂等：目标状态已经达成时直接跳过——两张施工單并发审核时，
 * 后一个审批不能因为订单已被推进而报 409（合法的并发不应互相失败）。
 */
@Component
public class OrderStageAdvancer {

    private final OrderRepository orderRepository;

    public OrderStageAdvancer(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    public void advance(UUID orderId, String from, String to, OrderAction action, ScopeContext ctx) {
        RentalOrderRow order = orderRepository.findRaw(orderId);
        if (order == null) {
            throw new BizException(hk.evr.common.errors.ErrorCode.BIZ_404_NOT_FOUND);
        }
        if (to.equals(order.getStatus())) {
            return;
        }
        if (!from.equals(order.getStatus())) {
            return;
        }
        try {
            orderRepository.updateStatus(orderId, from, to, order.getOwnerDeptId(), ctx.userId(),
                    order.getVersion());
        } catch (BizException race) {
            RentalOrderRow latest = orderRepository.findRaw(orderId);
            if (latest != null && to.equals(latest.getStatus())) {
                return;
            }
            throw race;
        }
        orderRepository.addTransition(orderId, from, to, action.transitionCode(), ctx.userId(), ctx.deptCode(),
                null, "{}", RequestContext.currentRequestId());
    }
}
