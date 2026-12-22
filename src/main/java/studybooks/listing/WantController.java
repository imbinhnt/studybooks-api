package studybooks.listing;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import studybooks.auth.User;
import studybooks.auth.UserRepository;
import studybooks.common.ApiException;

@RestController
@RequestMapping("/api/v1")
public class WantController {

    public record CreateWantRequest(String universityCode, String courseCode, String wantedType,
                                    Long maxPriceVnd, String minCondition, String note,
                                    Long bookId, String bookTitle) {}

    private final WantService wants;
    private final UserRepository users;
    private final studybooks.order.OrderService orders;

    public WantController(WantService wants, UserRepository users,
                          studybooks.order.OrderService orders) {
        this.wants = wants;
        this.users = users;
        this.orders = orders;
    }

    public record ProposalRequest(Long listingId) {}

    @PostMapping("/me/wants")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(Authentication authentication,
                                      @RequestBody CreateWantRequest req) {
        var want = wants.create(currentUser(authentication), req.universityCode(),
                req.courseCode(), req.wantedType(), req.maxPriceVnd(), req.minCondition(),
                req.note(), req.bookId(), req.bookTitle());
        return Map.of("data", want, "matches",
                wants.matches(currentUser(authentication), want.id()));
    }

    @GetMapping("/me/wants")
    public Map<String, Object> mine(Authentication authentication) {
        return Map.of("data", wants.myWants(currentUser(authentication)));
    }

    @PostMapping("/me/wants/{id}/withdraw")
    public Map<String, Object> withdraw(Authentication authentication, @PathVariable long id) {
        return Map.of("data", wants.withdraw(currentUser(authentication), id));
    }

    @PostMapping("/me/wants/{id}/renew")
    public Map<String, Object> renew(Authentication authentication, @PathVariable long id) {
        return Map.of("data", wants.renew(currentUser(authentication), id));
    }

    @GetMapping("/me/wants/{id}/matches")
    public Map<String, Object> matches(Authentication authentication, @PathVariable long id) {
        return Map.of("data", wants.matches(currentUser(authentication), id));
    }

    /** Chu tin de xuat sach cho nhu cau; nguoi tim sach duyet moi giu sach. */
    @PostMapping("/me/wants/{id}/proposals")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> propose(Authentication authentication, @PathVariable long id,
                                       @RequestBody ProposalRequest req) {
        var order = orders.createProposal(currentUser(authentication), id, req.listingId());
        return Map.of("data", Map.of("orderId", order.getId(), "status",
                order.getStatus().name(), "proposal", true));
    }

    /** Nhu cau khop tin cua toi, khong lo danh tinh nguoi tim. */
    @GetMapping("/me/listings/{id}/want-matches")
    public Map<String, Object> wantMatches(Authentication authentication, @PathVariable long id) {
        return Map.of("data", wants.wantsForListing(currentUser(authentication), id));
    }

    /** Bang nhu cau an danh theo mon, nguong toi thieu 3 nguoi. */
    @GetMapping("/demand")
    public Map<String, Object> demand(
            @org.springframework.web.bind.annotation.RequestParam(required = false)
            String faculty) {
        return Map.of("data", wants.demandBoard(faculty),
                "meta", Map.of("threshold", WantService.DEMAND_THRESHOLD));
    }

    /** Ba so lieu dau trang Cong dong. */
    @GetMapping("/community/stats")
    public Map<String, Object> communityStats() {
        return Map.of("data", wants.communityStats());
    }

    /** The nhu cau ca nhan an danh: chi sinh vien dang nhap email truong. */
    @GetMapping("/wants")
    public Map<String, Object> publicWants(Authentication authentication,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String course,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String q) {
        return Map.of("data", wants.publicWants(currentUser(authentication), course, q));
    }

    private User currentUser(Authentication authentication) {
        Long userId = (Long) authentication.getPrincipal();
        return users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND",
                        "Người dùng không tồn tại"));
    }
}
