package studybooks.admin;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studybooks.audit.AuditService;
import studybooks.common.ApiException;
import studybooks.order.OrderStatus;

@Service
@Transactional
public class AdminService {

    private static final String AVAILABLE = "AVAILABLE";
    private static final String HIDDEN = "HIDDEN_PENDING_REVIEW";
    private static final List<String> OPEN = Arrays.stream(OrderStatus.values())
            .filter(status -> !status.isTerminal()).map(Enum::name).toList();

    public record ListingView(long id, String title, String type, long priceVnd, String originality,
                              long sellerId, String sellerName, String universityCodes, String status, Instant createdAt) {}

    public record OrderView(long id, long listingId, String title, String type, Long offeredListingId,
                            String offeredTitle, long priceVnd, long topUpVnd, long buyerId, String buyerName,
                            long sellerId, String sellerName, String status, Instant createdAt) {}

    public record ListingStatus(long id, String status) {}

    private final JdbcClient jdbc;
    private final AuditService audit;

    public AdminService(JdbcClient jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public List<ListingView> listings(long actorId) {
        // Trường theo học phần, kể cả khi người đăng thuộc trường khác.
        var rows = jdbc.sql("""
                SELECT l.id, coalesce(l.title, b.title) AS title, l.type, l.price_vnd, l.originality,
                       l.seller_id, u.display_name AS seller_name,
                       string_agg(DISTINCT uni.code, ', ' ORDER BY uni.code) AS university_codes,
                       l.status, l.created_at
                FROM listings l
                JOIN users u ON u.id = l.seller_id
                LEFT JOIN books b ON b.id = l.book_id
                LEFT JOIN listing_courses lc ON lc.listing_id = l.id
                LEFT JOIN courses c ON c.id = lc.course_id
                LEFT JOIN faculties f ON f.id = c.faculty_id
                LEFT JOIN universities uni ON uni.id = f.university_id
                GROUP BY l.id, b.title, u.display_name
                ORDER BY l.created_at DESC, l.id DESC
                """).query(ListingView.class).list();
        audit.record("ADMIN_LISTINGS", actorId, null, null, actorId, "Xem danh sách tin đăng");
        return rows;
    }

    public List<OrderView> orders(long actorId) {
        var rows = jdbc.sql("""
                SELECT o.id, o.listing_id, coalesce(l.title, b.title) AS title, l.type, o.offered_listing_id,
                       coalesce(offered.title, ob.title) AS offered_title, o.price_vnd, o.top_up_vnd,
                       o.buyer_id, buyer.display_name AS buyer_name, o.seller_id, seller.display_name AS seller_name,
                       o.status, o.created_at
                FROM orders o
                JOIN users buyer ON buyer.id = o.buyer_id
                JOIN users seller ON seller.id = o.seller_id
                JOIN listings l ON l.id = o.listing_id
                LEFT JOIN books b ON b.id = l.book_id
                LEFT JOIN listings offered ON offered.id = o.offered_listing_id
                LEFT JOIN books ob ON ob.id = offered.book_id
                ORDER BY o.created_at DESC, o.id DESC
                """).query(OrderView.class).list();
        audit.record("ADMIN_ORDERS", actorId, null, null, actorId, "Xem danh sách đơn giao dịch");
        return rows;
    }

    public ListingStatus changeVisibility(long actorId, long id, boolean hide, String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 500 || reason.indexOf('\0') >= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REASON", "Vui lòng nhập lý do từ 1 đến 500 ký tự");
        }
        // Đọc đơn sau khi đã lấy khóa, kể cả khi phải chờ một yêu cầu giao dịch vừa được tạo.
        var current = jdbc.sql("SELECT status FROM listings WHERE id = ? FOR UPDATE")
                .param(id).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND", "Không tìm thấy tin"));
        if (hide && ("IN_TRANSACTION".equals(current) || hasOpenOrder(id))) {
            throw new ApiException(HttpStatus.CONFLICT, "LISTING_HAS_OPEN_ORDER",
                    "Không thể ẩn vì tin đang liên quan đến một đơn chưa kết thúc");
        }
        if (!(hide ? AVAILABLE : HIDDEN).equals(current)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_LISTING_STATUS",
                    hide ? "Chỉ có thể ẩn tin đang trống" : "Chỉ có thể gỡ ẩn tin đang tạm ẩn");
        }
        String next = hide ? HIDDEN : AVAILABLE;
        jdbc.sql("UPDATE listings SET status = ?, updated_at = now() WHERE id = ?").params(next, id).update();
        audit.record("LISTING", id, current, next, actorId, reason.strip());
        return new ListingStatus(id, next);
    }

    private boolean hasOpenOrder(long id) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM orders
                  WHERE (listing_id = :id OR offered_listing_id = :id) AND status IN (:open))
                """).param("id", id).param("open", OPEN).query(Boolean.class).single();
    }
}
