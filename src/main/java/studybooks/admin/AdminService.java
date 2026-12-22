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
    private final studybooks.listing.WantService wants;

    public AdminService(JdbcClient jdbc, AuditService audit,
                        studybooks.listing.WantService wants) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.wants = wants;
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


    public record DisputeView(long id, long listingId, String title, String type,
                              Long offeredListingId, String offeredTitle,
                              long priceVnd, long topUpVnd, String paymentMethod,
                              String paymentStatus, Long paymentAmountVnd,
                              long buyerId, String buyerName, long sellerId, String sellerName,
                              String status, Instant createdAt, Instant disputedAt,
                              String disputeReason, boolean buyerHandoverConfirmed,
                              boolean sellerHandoverConfirmed) {}

    public record TimelineView(String status, String label, String at, String reason) {}

    public record DisputeDetail(DisputeView dispute, List<TimelineView> timeline,
                                List<String> listingImageUrls,
                                List<Long> handoverImageIds) {}

    public record ResolveResult(long id, String status) {}

    private static final String DISPUTE_SELECT = """
            SELECT o.id, o.listing_id, coalesce(l.title, b.title) AS title, l.type,
                   o.offered_listing_id, coalesce(offered.title, ob.title) AS offered_title,
                   o.price_vnd, o.top_up_vnd, o.payment_method,
                   p.status AS payment_status, p.amount_vnd AS payment_amount_vnd,
                   o.buyer_id, buyer.display_name AS buyer_name,
                   o.seller_id, seller.display_name AS seller_name,
                   o.status, o.created_at,
                   d.created_at AS disputed_at, d.reason AS dispute_reason,
                   (h.requester_confirmed_at IS NOT NULL) AS buyer_handover_confirmed,
                   (h.seller_confirmed_at IS NOT NULL) AS seller_handover_confirmed
            FROM orders o
            JOIN users buyer ON buyer.id = o.buyer_id
            JOIN users seller ON seller.id = o.seller_id
            JOIN listings l ON l.id = o.listing_id
            LEFT JOIN books b ON b.id = l.book_id
            LEFT JOIN listings offered ON offered.id = o.offered_listing_id
            LEFT JOIN books ob ON ob.id = offered.book_id
            LEFT JOIN payments p ON p.order_id = o.id
            LEFT JOIN handovers h ON h.order_id = o.id
            LEFT JOIN LATERAL (
                SELECT created_at, reason FROM audit_log
                WHERE entity_type = 'ORDER' AND entity_id = o.id AND to_status = 'DISPUTED'
                ORDER BY created_at DESC, id DESC LIMIT 1
            ) d ON TRUE
            """;

    public List<DisputeView> disputes(long actorId) {
        var rows = jdbc.sql(DISPUTE_SELECT
                        + " WHERE o.status = 'DISPUTED' ORDER BY d.created_at, o.id")
                .query(DisputeView.class).list();
        audit.record("ADMIN_DISPUTES", actorId, null, null, actorId, "Xem danh sách tranh chấp");
        return rows;
    }

    public DisputeDetail disputeDetail(long actorId, long orderId) {
        DisputeView dispute = jdbc.sql(DISPUTE_SELECT + " WHERE o.id = ?")
                .param(orderId).query(DisputeView.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                        "Không tìm thấy đơn"));
        List<TimelineView> timeline = jdbc.sql(
                        "SELECT entity_type, to_status, actor_id, created_at, reason FROM audit_log "
                                + "WHERE entity_type IN ('ORDER', 'ORDER_HANDOVER') AND entity_id = ? "
                                + "AND to_status IS NOT NULL ORDER BY created_at, id")
                .param(orderId)
                .query((rs, row) -> {
                    String at = rs.getTimestamp(4).toInstant().toString();
                    if ("ORDER_HANDOVER".equals(rs.getString(1))) {
                        boolean bySeller = dispute.sellerId() == rs.getLong(3);
                        return new TimelineView(
                                bySeller ? "SELLER_HANDOVER_CONFIRMED" : "BUYER_HANDOVER_CONFIRMED",
                                bySeller ? "Người bán đã xác nhận giao sách"
                                        : "Người mua đã xác nhận nhận sách", at, null);
                    }
                    return new TimelineView(rs.getString(2), rs.getString(2), at, rs.getString(5));
                }).list();
        List<String> listingImages = jdbc.sql(
                        "SELECT path FROM listing_images WHERE listing_id = ? ORDER BY sort_order, id")
                .param(dispute.listingId()).query(String.class).list().stream()
                .map(path -> "/api/v1/images/listings/" + path).toList();
        List<Long> handoverImages = jdbc.sql(
                        "SELECT id FROM handover_images WHERE order_id = ? ORDER BY side, sort_order, id")
                .param(orderId).query(Long.class).list();
        audit.record("ADMIN_DISPUTE", actorId, null, dispute.status(), actorId,
                "Xem chi tiết tranh chấp đơn " + orderId);
        return new DisputeDetail(dispute, timeline, listingImages, handoverImages);
    }

    /**
     * Ket luan tranh chap nguyen tu: chi don DISPUTED moi doi trang thai,
     * hai quan tri bam cung luc chi mot ket luan thang.
     */
    public ResolveResult resolveDispute(long actorId, long orderId, String outcome, String reason) {
        if (!"COMPLETED".equals(outcome) && !"CANCELLED".equals(outcome)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OUTCOME",
                    "Kết luận chỉ có hoàn tất hoặc hủy");
        }
        if (reason == null || reason.isBlank() || reason.length() > 500 || reason.indexOf('\0') >= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REASON",
                    "Vui lòng nhập lý do kết luận từ 1 đến 500 ký tự");
        }
        var order = jdbc.sql(
                        "SELECT listing_id, offered_listing_id, buyer_id, seller_id, status "
                                + "FROM orders WHERE id = ? FOR UPDATE")
                .param(orderId).query().singleRow();
        if (!"DISPUTED".equals(order.get("status"))) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_DISPUTED",
                    "Đơn không ở trạng thái tranh chấp nên không kết luận được");
        }
        int updated = jdbc.sql(
                        "UPDATE orders SET status = ?, cancel_reason = ? WHERE id = ? AND status = 'DISPUTED'")
                .params(outcome, "CANCELLED".equals(outcome) ? reason.strip() : null, orderId)
                .update();
        if (updated == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_DISPUTED",
                    "Đơn đã được kết luận trước đó");
        }
        long listingId = ((Number) order.get("listing_id")).longValue();
        Long offeredId = order.get("offered_listing_id") == null ? null
                : ((Number) order.get("offered_listing_id")).longValue();
        long buyerId = ((Number) order.get("buyer_id")).longValue();
        long sellerId = ((Number) order.get("seller_id")).longValue();
        String title = jdbc.sql("SELECT coalesce(l.title, b.title) FROM listings l "
                        + "LEFT JOIN books b ON b.id = l.book_id WHERE l.id = ?")
                .param(listingId).query(String.class).single();
        if ("COMPLETED".equals(outcome)) {
            jdbc.sql("UPDATE listings SET status = 'COMPLETED', updated_at = now() "
                    + "WHERE id = ? AND status = 'IN_TRANSACTION'").param(listingId).update();
            if (offeredId != null) {
                jdbc.sql("UPDATE listings SET status = 'COMPLETED', updated_at = now() "
                        + "WHERE id = ? AND status = 'IN_TRANSACTION'").param(offeredId).update();
            }
        } else {
            jdbc.sql("UPDATE listings SET status = 'AVAILABLE', updated_at = now() "
                    + "WHERE id = ? AND status = 'IN_TRANSACTION'").param(listingId).update();
            if (offeredId != null) {
                jdbc.sql("UPDATE listings SET status = 'AVAILABLE', updated_at = now() "
                        + "WHERE id = ? AND status = 'IN_TRANSACTION'").param(offeredId).update();
                jdbc.sql("UPDATE orders SET status = 'REQUESTED', expires_at = now() + interval '48 hours' "
                        + "WHERE listing_id = ? AND status = 'SUSPENDED'")
                        .param(offeredId).update();
            }
        }
        String auditReason = "Quan tri ket luan tranh chap: " + reason.strip();
        audit.record("ORDER", orderId, "DISPUTED", outcome, actorId, auditReason);
        String message = "COMPLETED".equals(outcome)
                ? "Quản trị đã kết luận tranh chấp cho tin “" + title + "”: giao dịch hoàn tất. Lý do: "
                        + reason.strip()
                : "Quản trị đã kết luận tranh chấp cho tin “" + title + "”: giao dịch hủy. Lý do: "
                        + reason.strip();
        String type = "COMPLETED".equals(outcome) ? "ORDER_COMPLETED" : "ORDER_CANCELLED";
        for (long recipient : new long[]{buyerId, sellerId}) {
            jdbc.sql("INSERT INTO notifications(recipient_id, type, order_id, message) "
                            + "VALUES (?,?,?,?) ON CONFLICT (recipient_id, type, order_id) DO NOTHING")
                    .params(recipient, type, orderId,
                            message.length() > 500 ? message.substring(0, 500) : message)
                    .update();
        }
        if ("COMPLETED".equals(outcome)) {
            wants.onOrderCompleted(orderId);
        }
        return new ResolveResult(orderId, outcome);
    }

    private boolean hasOpenOrder(long id) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM orders
                  WHERE (listing_id = :id OR offered_listing_id = :id) AND status IN (:open))
                """).param("id", id).param("open", OPEN).query(Boolean.class).single();
    }
}
