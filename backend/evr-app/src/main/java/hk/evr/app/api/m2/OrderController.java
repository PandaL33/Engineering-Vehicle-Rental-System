package hk.evr.app.api.m2;

import hk.evr.app.api.dto.OrderDtos;
import hk.evr.app.service.OrderService;
import hk.evr.common.api.RequestContext;
import hk.evr.common.api.Result;
import hk.evr.common.rbac.PermCode;
import hk.evr.common.rbac.RequirePermission;
import hk.evr.common.scope.DataScope;
import hk.evr.common.scope.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** 订单（§4.3）：录入、确认、改期、取消与流水。 */
@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    @RequirePermission(PermCode.ORDER_READ)
    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_READ)
    public Result<List<OrderDtos.OrderView>> list(@RequestParam(name = "status", required = false) String status,
                                                  @RequestParam(name = "customerId", required = false) String customerId,
                                                  @RequestParam(name = "q", required = false) String q,
                                                  @RequestParam(name = "dateFrom", required = false)
                                                  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
                                                  @RequestParam(name = "dateTo", required = false)
                                                  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
                                                  @RequestParam(name = "page", defaultValue = "1") int page,
                                                  @RequestParam(name = "pageSize", defaultValue = "20") int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        UUID customer = customerId == null || customerId.isBlank() ? null : UUID.fromString(customerId);
        List<OrderDtos.OrderView> items = orderService.list(status, customer, q, dateFrom, dateTo, safePage, safeSize);
        return Result.page(items, safePage, safeSize,
                orderService.count(status, customer, q, dateFrom, dateTo), RequestContext.currentRequestId());
    }

    @GetMapping("/{id}")
    @RequirePermission(PermCode.ORDER_READ)
    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_READ)
    public Result<OrderDtos.OrderView> get(@PathVariable String id) {
        return Result.ok(orderService.get(UUID.fromString(id)), RequestContext.currentRequestId());
    }

    @PostMapping
    @RequirePermission(PermCode.ORDER_CREATE)
    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_CREATE)
    public Result<OrderDtos.OrderView> create(@Valid @RequestBody OrderDtos.CreateRequest req) {
        return Result.ok(orderService.create(req), RequestContext.currentRequestId());
    }

    @PatchMapping("/{id}")
    @RequirePermission(PermCode.ORDER_UPDATE)
    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_UPDATE)
    public Result<OrderDtos.OrderView> update(@PathVariable String id,
                                              @Valid @RequestBody OrderDtos.UpdateRequest req) {
        return Result.ok(orderService.update(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @PatchMapping("/{id}/requirements/{requirementId}")
    @RequirePermission(PermCode.ORDER_UPDATE)
    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_UPDATE)
    public Result<OrderDtos.OrderView> updateRequirement(@PathVariable String id,
                                                         @PathVariable String requirementId,
                                                         @Valid @RequestBody OrderDtos.RequirementUpdate req) {
        return Result.ok(orderService.updateRequirement(UUID.fromString(id), UUID.fromString(requirementId), req),
                RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/confirm-call")
    @RequirePermission(PermCode.ORDER_CONFIRM)
    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_CONFIRM)
    public Result<OrderDtos.OrderView> confirmCall(@PathVariable String id,
                                                   @RequestBody OrderDtos.ConfirmCallRequest req) {
        return Result.ok(orderService.confirmCall(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/cancel")
    @RequirePermission(PermCode.ORDER_CANCEL)
    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_CANCEL)
    public Result<OrderDtos.OrderView> cancel(@PathVariable String id,
                                              @Valid @RequestBody OrderDtos.CancelRequest req) {
        return Result.ok(orderService.cancel(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @PostMapping("/{id}/transitions")
    @RequirePermission(PermCode.ORDER_UPDATE)
    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_UPDATE)
    public Result<OrderDtos.OrderView> transition(@PathVariable String id,
                                                  @Valid @RequestBody OrderDtos.TransitionRequest req) {
        return Result.ok(orderService.transition(UUID.fromString(id), req), RequestContext.currentRequestId());
    }

    @GetMapping("/{id}/history")
    @RequirePermission(PermCode.ORDER_READ)
    @DataScope(resource = Resource.ORDER, perm = PermCode.ORDER_READ)
    public Result<List<OrderDtos.TransitionView>> history(@PathVariable String id) {
        return Result.ok(orderService.history(UUID.fromString(id)), RequestContext.currentRequestId());
    }
}
