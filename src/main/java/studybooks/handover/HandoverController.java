package studybooks.handover;

import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import studybooks.auth.User;
import studybooks.auth.UserRepository;
import studybooks.common.ApiException;
import studybooks.handover.dto.HandoverDtos.PaymentView;
import studybooks.handover.dto.HandoverDtos.RecordPaymentRequest;
import studybooks.handover.entity.Payment;
import studybooks.order.dto.OrderDtos.OrderView;
import studybooks.order.entity.Order;

@RestController
@RequestMapping("/api/v1")
public class HandoverController {

    private final HandoverService handoverService;
    private final UserRepository users;

    public HandoverController(HandoverService handoverService, UserRepository users) {
        this.handoverService = handoverService;
        this.users = users;
    }

    @PostMapping("/orders/{id}/payment")
    public Map<String, Object> recordPayment(Authentication authentication, @PathVariable Long id,
                                             @Valid @RequestBody RecordPaymentRequest req) {
        Payment payment = handoverService.recordPayment(currentUser(authentication), id, req.method());
        return Map.of("data", new PaymentView(payment.getId(), payment.getMethod(),
                payment.getAmountVnd(), payment.getStatus()));
    }

    @PostMapping("/orders/{id}/confirm-handover")
    public Map<String, Object> confirmHandover(Authentication authentication, @PathVariable Long id) {
        HandoverService.HandoverState state = handoverService.confirmHandover(currentUser(authentication), id);
        return Map.of("data", state);
    }

    private User currentUser(Authentication authentication) {
        Long userId = (Long) authentication.getPrincipal();
        return users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "Người dùng không tồn tại"));
    }
}
