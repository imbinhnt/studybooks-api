package studybooks.payment;

import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import studybooks.auth.User;
import studybooks.auth.UserRepository;
import studybooks.common.ApiException;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/v1")
public class PaymentSimulatorController {

    public record CallbackRequest(String txnCode, String result, Long amountVnd) {}

    private final PaymentSimulatorService simulator;
    private final UserRepository users;

    public PaymentSimulatorController(PaymentSimulatorService simulator, UserRepository users) {
        this.simulator = simulator;
        this.users = users;
    }

    @PostMapping("/orders/{id}/payment-session")
    public Map<String, Object> createSession(Authentication authentication, @PathVariable Long id) {
        return Map.of("data", simulator.createSession(currentUser(authentication), id));
    }

    @PostMapping("/payments/simulator/callback")
    public Map<String, Object> callback(Authentication authentication,
                                        @RequestBody CallbackRequest req) {
        return Map.of("data", simulator.callback(currentUser(authentication),
                req.txnCode(), req.result(), req.amountVnd()));
    }

    private User currentUser(Authentication authentication) {
        Long userId = (Long) authentication.getPrincipal();
        return users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND",
                        "Người dùng không tồn tại"));
    }
}
