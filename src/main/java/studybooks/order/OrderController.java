package studybooks.order;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import studybooks.auth.User;
import studybooks.auth.UserRepository;
import studybooks.common.ApiException;
import studybooks.handover.entity.Handover;
import studybooks.handover.repository.HandoverRepository;
import studybooks.order.dto.OrderDtos.AcceptOrderRequest;
import studybooks.order.dto.OrderDtos.CreateOrderRequest;
import studybooks.order.dto.OrderDtos.OrderView;
import studybooks.order.dto.OrderDtos.ReasonRequest;
import studybooks.order.entity.Order;

@RestController
@RequestMapping("/api/v1")
public class OrderController {

    private final OrderService orderService;
    private final UserRepository users;
    private final HandoverRepository handovers;

    public OrderController(OrderService orderService, UserRepository users,
                           HandoverRepository handovers) {
        this.orderService = orderService;
        this.users = users;
        this.handovers = handovers;
    }

    @PostMapping("/orders")
    public ResponseEntity<Map<String, Object>> create(Authentication authentication,
                                                      @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                      @Valid @RequestBody CreateOrderRequest req) {
        Order order = orderService.create(currentUser(authentication), req.listingId(), req.paymentMethod(),
                req.offeredListingId(), req.topUpVnd() != null ? req.topUpVnd() : 0, idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("data", view(order)));
    }

    @GetMapping("/orders/{id}/timeline")
    public Map<String, Object> timeline(Authentication authentication, @PathVariable Long id) {
        return Map.of("data", orderService.timeline(currentUser(authentication), id));
    }

    @PostMapping("/orders/{id}/accept")
    public Map<String, Object> accept(Authentication authentication, @PathVariable Long id,
                                      @RequestBody(required = false) AcceptOrderRequest req) {
        return Map.of("data", view(orderService.accept(currentUser(authentication), id,
                req != null ? req.handoverPoint() : null)));
    }

    /** Tuong thich nguoc voi frontend cu: confirm = accept. */
    @PostMapping("/orders/{id}/confirm")
    public Map<String, Object> confirm(Authentication authentication, @PathVariable Long id) {
        return Map.of("data", view(orderService.accept(currentUser(authentication), id, null)));
    }

    @PostMapping("/orders/{id}/reject")
    public Map<String, Object> reject(Authentication authentication, @PathVariable Long id) {
        return Map.of("data", view(orderService.reject(currentUser(authentication), id)));
    }

    @PostMapping("/orders/{id}/withdraw")
    public Map<String, Object> withdraw(Authentication authentication, @PathVariable Long id) {
        return Map.of("data", view(orderService.withdraw(currentUser(authentication), id)));
    }

    @PostMapping("/orders/{id}/cancel")
    public Map<String, Object> cancel(Authentication authentication, @PathVariable Long id,
                                      @RequestBody(required = false) ReasonRequest req) {
        return Map.of("data", view(orderService.cancel(currentUser(authentication), id,
                req != null ? req.reason() : null)));
    }

    @PostMapping("/orders/{id}/report-paid")
    public Map<String, Object> reportPaid(Authentication authentication, @PathVariable Long id) {
        return Map.of("data", view(orderService.reportPaid(currentUser(authentication), id)));
    }

    @PostMapping("/orders/{id}/confirm-received")
    public Map<String, Object> confirmReceived(Authentication authentication, @PathVariable Long id) {
        return Map.of("data", view(orderService.confirmReceived(currentUser(authentication), id)));
    }

    @PostMapping("/orders/{id}/report-problem")
    public Map<String, Object> reportProblem(Authentication authentication, @PathVariable Long id,
                                             @RequestBody(required = false) ReasonRequest req) {
        return Map.of("data", view(orderService.reportProblem(currentUser(authentication), id,
                req != null ? req.reason() : null)));
    }

    @GetMapping("/me/orders")
    public Map<String, Object> myPurchases(Authentication authentication) {
        return Map.of("data", views(orderService.myPurchases(currentUser(authentication))));
    }

    @GetMapping("/me/sales")
    public Map<String, Object> mySales(Authentication authentication) {
        return Map.of("data", views(orderService.mySales(currentUser(authentication))));
    }

    private User currentUser(Authentication authentication) {
        Long userId = (Long) authentication.getPrincipal();
        return users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "Người dùng không tồn tại"));
    }

    private List<OrderView> views(List<Order> orderList) {
        Map<Long, Handover> byOrderId = handovers
                .findByOrder_IdIn(orderList.stream().map(Order::getId).toList()).stream()
                .collect(Collectors.toMap(h -> h.getOrder().getId(), Function.identity()));
        return orderList.stream().map(order -> view(order, byOrderId.get(order.getId()))).toList();
    }

    private OrderView view(Order order) {
        return view(order, handovers.findByOrder(order).orElse(null));
    }

    private OrderView view(Order order, Handover handover) {
        return new OrderView(order.getId(), order.getListing().getId(), order.getListing().getTitle(),
                order.getListing().getType(), order.getPriceVnd(), order.getTopUpVnd(),
                order.getPaymentMethod() != null ? order.getPaymentMethod().name() : null,
                order.getStatus().name(), order.getBuyer().getDisplayName(),
                order.getSeller().getDisplayName(), order.getExpiresAt().toString(),
                order.getCreatedAt().toString(),
                handover != null && handover.getRequesterConfirmedAt() != null,
                handover != null && handover.getSellerConfirmedAt() != null);
    }
}
