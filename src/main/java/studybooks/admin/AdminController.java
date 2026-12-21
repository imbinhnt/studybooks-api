package studybooks.admin;

import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import studybooks.admin.AdminService.ListingStatus;
import studybooks.admin.AdminService.ListingView;
import studybooks.admin.AdminService.OrderView;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    public record ReasonRequest(String reason) {}

    private final AdminService admin;

    public AdminController(AdminService admin) {
        this.admin = admin;
    }

    @GetMapping("/listings")
    public Map<String, List<ListingView>> listings(@AuthenticationPrincipal Long actorId) {
        return Map.of("data", admin.listings(actorId));
    }

    @GetMapping("/orders")
    public Map<String, List<OrderView>> orders(@AuthenticationPrincipal Long actorId) {
        return Map.of("data", admin.orders(actorId));
    }

    @PostMapping("/listings/{id}/hide")
    public Map<String, ListingStatus> hide(@AuthenticationPrincipal Long actorId, @PathVariable long id,
                                           @RequestBody(required = false) ReasonRequest request) {
        return Map.of("data", admin.changeVisibility(actorId, id, true, request == null ? null : request.reason()));
    }

    @PostMapping("/listings/{id}/unhide")
    public Map<String, ListingStatus> unhide(@AuthenticationPrincipal Long actorId, @PathVariable long id,
                                             @RequestBody(required = false) ReasonRequest request) {
        return Map.of("data", admin.changeVisibility(actorId, id, false, request == null ? null : request.reason()));
    }
}
