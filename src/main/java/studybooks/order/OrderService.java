package studybooks.order;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studybooks.audit.AuditService;
import studybooks.auth.User;
import studybooks.common.ApiException;
import studybooks.handover.entity.Payment;
import studybooks.handover.repository.PaymentRepository;
import studybooks.listing.Listing;
import studybooks.listing.ListingRepository;
import studybooks.notification.NotificationService;
import studybooks.order.entity.Order;
import studybooks.order.repository.OrderRepository;

/**
 * Luong yeu cau giao dich theo SRS 1.0 muc 4.6-4.8.
 * Moi chuyen trang thai qua OrderTransitions va ghi audit_log (NFR-LOG-01).
 */
@Service
public class OrderService {

    public static final int ACCEPT_TIMEOUT_HOURS = 48;
    public static final int PAY_REPORT_TIMEOUT_HOURS = 48;
    public static final int PAY_CONFIRM_TIMEOUT_HOURS = 48;
    public static final int HANDOVER_TIMEOUT_HOURS = 72;

    private static final List<OrderStatus> OPEN_STATUSES = List.of(
            OrderStatus.REQUESTED, OrderStatus.SUSPENDED, OrderStatus.ACCEPTED,
            OrderStatus.AWAITING_PAYMENT, OrderStatus.BUYER_REPORTED_PAID,
            OrderStatus.SELLER_CONFIRMED_RECEIVED, OrderStatus.AWAITING_HANDOVER, OrderStatus.DISPUTED);

    private final OrderRepository orders;
    private final ListingRepository listings;
    private final PaymentRepository payments;
    private final AuditService audit;
    private final NotificationService notifications;
    private final studybooks.listing.WantService wants;
    private final studybooks.auth.UserRepository users;
    private final org.springframework.jdbc.core.simple.JdbcClient jdbc;

    public OrderService(OrderRepository orders, ListingRepository listings,
                        PaymentRepository payments, AuditService audit, NotificationService notifications,
                        org.springframework.jdbc.core.simple.JdbcClient jdbc,
                        studybooks.listing.WantService wants,
                        studybooks.auth.UserRepository users) {
        this.orders = orders;
        this.listings = listings;
        this.payments = payments;
        this.audit = audit;
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.wants = wants;
        this.users = users;
    }

    @Transactional
    public Order create(User buyer, Long listingId, PaymentMethod paymentMethod,
                        Long offeredListingId, long topUpVnd, String idempotencyKey) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var replay = orders.findByBuyerAndIdempotencyKey(buyer, idempotencyKey);
            if (replay.isPresent()) return replay.get();
        }
        listings.lockForRequest(listingId, offeredListingId);
        Listing listing = listings.findById(listingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND", "Không tìm thấy tin"));
        if (listing.getSeller().getId().equals(buyer.getId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SELF_PURCHASE_NOT_ALLOWED", "Bạn không thể gửi yêu cầu cho tin của chính mình");
        }
        if (!"AVAILABLE".equals(listing.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "LISTING_NOT_AVAILABLE", "Tin không còn trống");
        }
        if (orders.existsByBuyerAndListingAndStatusIn(buyer, listing, OPEN_STATUSES)) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_REQUEST", "Bạn đã có một yêu cầu đang mở cho tin này");
        }
        if (offeredListingId != null && !"EXCHANGE".equals(listing.getType())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNEXPECTED_OFFERED_LISTING", "Chỉ tin đổi mới nhận sách đem đổi");
        }
        long amount = validateAndAmount(listing, buyer, paymentMethod, offeredListingId, topUpVnd);
        Order order = new Order(listing, buyer, amount,
                Instant.now().plus(ACCEPT_TIMEOUT_HOURS, ChronoUnit.HOURS), idempotencyKey);
        order.setPaymentMethod(paymentMethod);
        order.setTopUpVnd(Math.max(0, topUpVnd));
        if (offeredListingId != null) {
            order.setOfferedListing(listings.findById(offeredListingId).orElseThrow(
                    () -> new ApiException(HttpStatus.NOT_FOUND, "OFFERED_LISTING_NOT_FOUND", "Không tìm thấy tin đem đổi")));
        }
        Order saved = orders.save(order);
        audit.record("ORDER", saved.getId(), null, OrderStatus.REQUESTED.name(), buyer.getId(), "Gui yeu cau");
        notifications.notify(listing.getSeller().getId(), "ORDER_REQUESTED", saved,
                buyer.getDisplayName() + " đã gửi yêu cầu giao dịch cho tin “" + listing.getTitle() + "”");
        return saved;
    }

    private long validateAndAmount(Listing listing, User buyer, PaymentMethod method, Long offeredListingId, long topUpVnd) {
        switch (listing.getType()) {
            case "GIFT" -> {
                if (method != null) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "GIFT_HAS_NO_PAYMENT", "Tin tặng không có thanh toán");
                }
                return 0;
            }
            case "EXCHANGE" -> {
                if (offeredListingId == null) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "OFFERED_LISTING_REQUIRED", "Yêu cầu đổi phải chọn một tin của bạn");
                }
                Listing offered = listings.findById(offeredListingId).orElseThrow(
                        () -> new ApiException(HttpStatus.NOT_FOUND, "OFFERED_LISTING_NOT_FOUND", "Không tìm thấy tin đem đổi"));
                if (!offered.getSeller().getId().equals(buyer.getId())) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "OFFERED_LISTING_NOT_OWNED", "Tin đem đổi phải là tin của chính bạn");
                }
                if (!"AVAILABLE".equals(offered.getStatus()) || "GIFT".equals(offered.getType())) {
                    throw new ApiException(HttpStatus.CONFLICT, "OFFERED_LISTING_NOT_AVAILABLE", "Tin đem đổi phải đang trống và không phải tin tặng");
                }
                if (topUpVnd < 0) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TOP_UP", "Khoản bù không được âm");
                }
                if (topUpVnd > 0) requireMethodAllowed(listing, method);
                return Math.max(0, topUpVnd);
            }
            default -> {
                requireMethodAllowed(listing, method);
                return listing.getPriceVnd();
            }
        }
    }

    private void requireMethodAllowed(Listing listing, PaymentMethod method) {
        if (method == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PAYMENT_METHOD_REQUIRED", "Hãy chọn phương thức thanh toán");
        }
        boolean allowed = method == PaymentMethod.CASH ? listing.isAcceptCash() : listing.isAcceptTransfer();
        if (!allowed) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PAYMENT_METHOD_NOT_ACCEPTED", "Người bán không chấp nhận phương thức này");
        }
    }

    /**
     * De xuat dao chieu: chu tin de xuat sach cho mot nhu cau dang mo.
     * Don o trang thai REQUESTED, chua giu sach, chua mo lien he;
     * nguoi tim sach duyet moi giu sach nhu luong thuong.
     */
    @Transactional
    public Order createProposal(User seller, Long wantId, Long listingId) {
        listings.lockForRequest(listingId, null);
        Listing listing = listings.findById(listingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LISTING_NOT_FOUND",
                        "Không tìm thấy tin"));
        if (!listing.getSeller().getId().equals(seller.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "LISTING_NOT_OWNED",
                    "Chỉ đề xuất bằng tin của chính bạn");
        }
        if (!"AVAILABLE".equals(listing.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "LISTING_NOT_AVAILABLE",
                    "Tin không còn trống");
        }
        if ("EXCHANGE".equals(listing.getType())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PROPOSAL_EXCHANGE_UNSUPPORTED",
                    "Đề xuất đảo chiều hiện áp dụng cho tin bán hoặc tặng; tin đổi dùng luồng yêu cầu thường");
        }
        var want = jdbc.sql("""
                        SELECT w.user_id, w.status FROM book_wants w
                        JOIN listings l ON l.id = ?
                        WHERE w.id = ? AND w.status = 'OPEN' AND w.expires_at > now()
                          AND EXISTS (SELECT 1 FROM listing_courses lc
                                       WHERE lc.listing_id = l.id AND lc.course_id = w.course_id)
                          AND (w.wanted_type = 'ANY' OR l.type = w.wanted_type)
                          AND (w.max_price_vnd IS NULL OR l.type <> 'SELL'
                               OR l.price_vnd <= w.max_price_vnd)
                        """).params(listingId, wantId)
                .query((rs, row) -> rs.getLong("user_id")).optional();
        if (want.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "WANT_NOT_MATCHING",
                    "Nhu cầu không còn mở hoặc tin không khớp nhu cầu");
        }
        long wanterId = want.get();
        if (wanterId == seller.getId()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SELF_PROPOSAL_NOT_ALLOWED",
                    "Bạn không thể đề xuất cho nhu cầu của chính mình");
        }
        User buyer = users.findById(wanterId).orElseThrow(
                () -> new ApiException(HttpStatus.NOT_FOUND, "WANTER_NOT_FOUND",
                        "Không tìm thấy người tìm sách"));
        if (orders.existsByBuyerAndListingAndStatusIn(buyer, listing, OPEN_STATUSES)) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_REQUEST",
                    "Đã có một yêu cầu hoặc đề xuất đang mở cho tin này");
        }
        PaymentMethod method = "GIFT".equals(listing.getType()) ? null
                : listing.isAcceptCash() ? PaymentMethod.CASH : PaymentMethod.BANK_TRANSFER;
        Order order = new Order(listing, buyer,
                "GIFT".equals(listing.getType()) ? 0 : listing.getPriceVnd(),
                Instant.now().plus(ACCEPT_TIMEOUT_HOURS, ChronoUnit.HOURS), null);
        order.setPaymentMethod(method);
        order.setWantId(wantId);
        order.setProposal(true);
        Order saved = orders.save(order);
        audit.record("ORDER", saved.getId(), null, OrderStatus.REQUESTED.name(), seller.getId(),
                "Chu tin de xuat sach cho nhu cau tim sach");
        notifications.notify(buyer.getId(), "WANT_PROPOSAL", saved,
                "Có người đề xuất sách “" + listing.getTitle()
                        + "” cho nhu cầu tìm sách của bạn. Duyệt đề xuất để giữ sách và mở liên hệ.");
        return saved;
    }

    @Transactional
    public Order accept(User seller, Long orderId, String handoverPoint) {
        Order order = requireOrder(orderId);
        if (order.isProposal()) {
            requireBuyer(order, seller);
        } else {
            requireSeller(order, seller);
        }
        transition(order, OrderStatus.ACCEPTED, seller, "Nguoi ban chap nhan");
        if (listings.claimForOrder(order.getListing().getId()) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "LISTING_NOT_AVAILABLE", "Tin không còn trống");
        }
        if (order.getOfferedListing() != null) {
            if (listings.claimForOrder(order.getOfferedListing().getId()) == 0) {
                throw new ApiException(HttpStatus.CONFLICT, "OFFERED_LISTING_NOT_AVAILABLE", "Tin đem đổi không còn trống");
            }
            orders.suspendRequestsOnListing(order.getOfferedListing().getId(), order.getId());
        }
        var autoRejected = orders.findByListingAndStatusIn(order.getListing(), List.of(OrderStatus.REQUESTED))
                .stream().filter(other -> !other.getId().equals(orderId)).toList();
        orders.rejectOtherRequests(order.getListing().getId(), order.getId());
        if ("SELL".equals(order.getListing().getType())) {
            order.setPriceVnd(order.getListing().getPriceVnd());
        }
        order.setHandoverPoint(handoverPoint);
        boolean transfer = order.getPaymentMethod() != null
                && order.getPaymentMethod().requiresTwoPartyConfirmation() && order.getPriceVnd() > 0;
        if (transfer) {
            transition(order, OrderStatus.AWAITING_PAYMENT, seller, "Cho thanh toan chuyen khoan");
            order.setExpiresAt(Instant.now().plus(PAY_REPORT_TIMEOUT_HOURS, ChronoUnit.HOURS));
            payments.save(new Payment(order, order.getPaymentMethod().name(), order.getPriceVnd()));
        } else {
            transition(order, OrderStatus.AWAITING_HANDOVER, seller, "Cho giao nhan");
            order.setExpiresAt(Instant.now().plus(HANDOVER_TIMEOUT_HOURS, ChronoUnit.HOURS));
        }
        long acceptedRecipient = order.isProposal()
                ? order.getSeller().getId() : order.getBuyer().getId();
        notifications.notify(acceptedRecipient, "ORDER_ACCEPTED", order,
                "Yêu cầu cho tin “" + order.getListing().getTitle() + "” đã được duyệt");
        autoRejected.forEach(other -> notifications.notify(other.getBuyer().getId(), "ORDER_REJECTED", other,
                "Yêu cầu của bạn cho tin “" + other.getListing().getTitle() + "” đã bị từ chối"));
        return order;
    }

    @Transactional
    public Order reject(User seller, Long orderId) {
        Order order = requireOrder(orderId);
        if (order.isProposal()) {
            requireBuyer(order, seller);
        } else {
            requireSeller(order, seller);
        }
        transition(order, OrderStatus.REJECTED, seller, "Tu choi yeu cau");
        long recipient = order.isProposal() ? order.getSeller().getId() : order.getBuyer().getId();
        notifications.notify(recipient, "ORDER_REJECTED", order,
                "Yêu cầu cho tin “" + order.getListing().getTitle() + "” đã bị từ chối");
        return order;
    }

    @Transactional
    public Order withdraw(User buyer, Long orderId) {
        Order order = requireOrder(orderId);
        if (order.isProposal()) {
            requireSeller(order, buyer);
        } else {
            requireBuyer(order, buyer);
        }
        requireNoHandoverConfirmation(orderId);
        // Rut yeu cau chi dung khi yeu cau chua duoc duyet; da duyet thi dung huy don.
        if (order.getStatus() != OrderStatus.REQUESTED && order.getStatus() != OrderStatus.SUSPENDED) {
            throw new ApiException(HttpStatus.CONFLICT, "WITHDRAW_ONLY_BEFORE_ACCEPTANCE",
                    "Chỉ rút được yêu cầu khi chủ tin chưa duyệt. Đơn đã duyệt hãy dùng hủy đơn.");
        }
        boolean held = order.getStatus().holdsListing();
        transition(order, OrderStatus.CANCELLED, buyer, "Nguoi yeu cau rut yeu cau");
        if (held) releaseListings(order);
        return order;
    }

    @Transactional
    public Order cancel(User user, Long orderId, String reason) {
        Order order = requireOrder(orderId);
        requireParticipant(order, user);
        requireNoHandoverConfirmation(orderId);
        boolean held = order.getStatus().holdsListing();
        transition(order, OrderStatus.CANCELLED, user, reason);
        order.setCancelReason(reason);
        if (held) releaseListings(order);
        return order;
    }

    @Transactional
    public Order reportPaid(User buyer, Long orderId) {
        Order order = requireOrder(orderId);
        requireBuyer(order, buyer);
        transition(order, OrderStatus.BUYER_REPORTED_PAID, buyer, "Nguoi mua bao da tra");
        payments.findByOrder(order).ifPresent(Payment::reportPaidByBuyer);
        order.setExpiresAt(Instant.now().plus(PAY_CONFIRM_TIMEOUT_HOURS, ChronoUnit.HOURS));
        return order;
    }

    @Transactional
    public Order confirmReceived(User seller, Long orderId) {
        Order order = requireOrder(orderId);
        requireSeller(order, seller);
        transition(order, OrderStatus.SELLER_CONFIRMED_RECEIVED, seller, "Nguoi ban xac nhan da nhan tien");
        payments.findByOrder(order).ifPresent(Payment::confirmBySeller);
        transition(order, OrderStatus.AWAITING_HANDOVER, seller, "Cho giao nhan");
        order.setExpiresAt(Instant.now().plus(HANDOVER_TIMEOUT_HOURS, ChronoUnit.HOURS));
        return order;
    }

    @Transactional
    public Order reportProblem(User user, Long orderId, String reason) {
        Order order = requireOrder(orderId);
        requireParticipant(order, user);
        transition(order, OrderStatus.DISPUTED, user, reason);
        return order;
    }

    /** Hoan tat tu luong ban giao: AWAITING_HANDOVER -> COMPLETED, nguyen tu dung mot lan. */
    @Transactional
    public Order completeFromHandover(Long orderId, User actor) {
        Order order = requireOrder(orderId);
        OrderTransitions.requireTransition(order.getStatus(), OrderStatus.COMPLETED, context(order));
        if (orders.completeOrder(orderId) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_ALREADY_COMPLETED", "Đơn đã hoàn tất trước đó");
        }
        listings.markCompleted(order.getListing().getId());
        if (order.getOfferedListing() != null) {
            listings.markCompleted(order.getOfferedListing().getId());
        }
        audit.record("ORDER", orderId, OrderStatus.AWAITING_HANDOVER.name(), OrderStatus.COMPLETED.name(),
                actor != null ? actor.getId() : null, "Ban giao hoan tat");
        order.setStatus(OrderStatus.COMPLETED);
        String done = "Giao dịch cho tin “" + order.getListing().getTitle() + "” đã hoàn tất";
        notifications.notify(order.getBuyer().getId(), "ORDER_COMPLETED", order, done);
        notifications.notify(order.getSeller().getId(), "ORDER_COMPLETED", order, done);
        wants.onOrderCompleted(orderId);
        return order;
    }

    @Transactional
    public int expireDue(Instant now) {
        int changed = 0;
        List<Order> due = orders.findByStatusInAndExpiresAtBefore(List.of(
                OrderStatus.REQUESTED, OrderStatus.SUSPENDED, OrderStatus.ACCEPTED,
                OrderStatus.AWAITING_PAYMENT, OrderStatus.AWAITING_HANDOVER), now);
        for (Order order : due) {
            // Đã thu tiền mà quá hạn bàn giao: vào DISPUTED để người xử lý,
            // không tự hết hạn mở lại sách bán cho người khác.
            boolean paidConfirmed = order.getStatus() == OrderStatus.AWAITING_HANDOVER
                    && payments.findByOrder(order)
                            .map(payment -> "CONFIRMED_BY_SELLER".equals(payment.getStatus()))
                            .orElse(false);
            if (paidConfirmed) {
                transition(order, OrderStatus.DISPUTED, null, "Da thu tien nhung qua han ban giao");
            } else {
                boolean held = order.getStatus().holdsListing();
                transition(order, OrderStatus.EXPIRED, null, "Het han buoc cho");
                if (held) releaseListings(order);
            }
            changed++;
        }
        List<Order> paidDue = orders.findByStatusInAndExpiresAtBefore(
                List.of(OrderStatus.BUYER_REPORTED_PAID), now);
        for (Order order : paidDue) {
            transition(order, OrderStatus.DISPUTED, null, "Nguoi ban khong xac nhan nhan tien trong thoi han");
            changed++;
        }
        return changed;
    }

    public List<Order> myPurchases(User buyer) {
        return orders.findByBuyerOrderByCreatedAtDesc(buyer);
    }

    public List<Order> mySales(User seller) {
        return orders.findBySellerOrderByCreatedAtDesc(seller);
    }


    /** Mot phia da xac nhan ban giao thi khong huy/rut don phuong duoc nua. */
    private void requireNoHandoverConfirmation(Long orderId) {
        Long confirmed = jdbc.sql("SELECT COUNT(*) FROM handovers WHERE order_id = ? "
                        + "AND (requester_confirmed_at IS NOT NULL OR seller_confirmed_at IS NOT NULL)")
                .param(orderId).query(Long.class).single();
        if (confirmed > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "CANCEL_BLOCKED_AFTER_HANDOVER_CONFIRMATION",
                    "Đã có một phía xác nhận bàn giao nên không thể hủy đơn. "
                            + "Phía còn lại hãy xác nhận để hoàn tất, hoặc báo vấn đề nếu có tranh chấp.");
        }
    }

    private void releaseListings(Order order) {
        listings.releaseFromOrder(order.getListing().getId());
        if (order.getOfferedListing() != null) {
            listings.releaseFromOrder(order.getOfferedListing().getId());
            orders.unsuspendRequestsOnListing(order.getOfferedListing().getId(),
                    Instant.now().plus(ACCEPT_TIMEOUT_HOURS, ChronoUnit.HOURS));
        }
    }

    private OrderTransitions.Context context(Order order) {
        return new OrderTransitions.Context(order.getPaymentMethod(), order.getPriceVnd());
    }

    public record TimelineEntry(String status, String label, String at, String reason) {}

    /** Dòng thời gian đơn từ audit_log; chỉ hai bên trong đơn xem được. */
    public java.util.List<TimelineEntry> timeline(User user, Long orderId) {
        Order order = orders.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                        "Không tìm thấy đơn"));
        if (!order.getBuyer().getId().equals(user.getId())
                && !order.getSeller().getId().equals(user.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ORDER_PARTICIPANT",
                    "Chỉ hai bên trong giao dịch mới xem được dòng thời gian");
        }
        return jdbc.sql("SELECT entity_type, to_status, actor_id, created_at, reason FROM audit_log "
                        + "WHERE entity_type IN ('ORDER', 'ORDER_HANDOVER') AND entity_id = ? "
                        + "AND to_status IS NOT NULL ORDER BY created_at, id")
                .param(orderId)
                .query((rs, row) -> {
                    String at = rs.getTimestamp(4).toInstant().toString();
                    if ("ORDER_HANDOVER".equals(rs.getString(1))) {
                        boolean bySeller = order.getSeller().getId().equals(rs.getObject(3, Long.class));
                        return bySeller
                                ? new TimelineEntry("SELLER_HANDOVER_CONFIRMED",
                                        "Người bán đã xác nhận giao sách", at, null)
                                : new TimelineEntry("BUYER_HANDOVER_CONFIRMED",
                                        "Người mua đã xác nhận nhận sách", at, null);
                    }
                    String reason = rs.getString(5);
                    boolean resolution = reason != null
                            && reason.startsWith("Quan tri ket luan tranh chap: ");
                    String label = resolution
                            ? ("COMPLETED".equals(rs.getString(2))
                                    ? "Quản trị kết luận: hoàn tất giao dịch"
                                    : "Quản trị kết luận: hủy giao dịch")
                            : timelineLabel(rs.getString(2));
                    return new TimelineEntry(rs.getString(2), label, at,
                            resolution ? reason.substring("Quan tri ket luan tranh chap: ".length()) : null);
                })
                .list();
    }

    private String timelineLabel(String status) {
        return switch (status) {
            case "REQUESTED" -> "Đã gửi yêu cầu";
            case "SUSPENDED" -> "Yêu cầu tạm treo";
            case "ACCEPTED" -> "Chủ tin đã duyệt";
            case "AWAITING_PAYMENT" -> "Chờ thanh toán";
            case "BUYER_REPORTED_PAID" -> "Người mua báo đã trả";
            case "SELLER_CONFIRMED_RECEIVED" -> "Chủ tin xác nhận đã thu tiền";
            case "AWAITING_HANDOVER" -> "Chờ bàn giao";
            case "COMPLETED" -> "Hoàn tất giao dịch";
            case "REJECTED" -> "Yêu cầu bị từ chối";
            case "CANCELLED" -> "Đã hủy";
            case "EXPIRED" -> "Đã hết hạn chờ";
            case "DISPUTED" -> "Đang tranh chấp, chờ xử lý";
            default -> status;
        };
    }

    private void transition(Order order, OrderStatus to, User actor, String reason) {
        OrderStatus from = order.getStatus();
        if (!OrderTransitions.canTransition(from, to, context(order))) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_ORDER_STATE",
                    "Đơn không ở trạng thái thực hiện được thao tác này");
        }
        order.setStatus(to);
        audit.record("ORDER", order.getId(), from.name(), to.name(),
                actor != null ? actor.getId() : null, reason);
    }

    private Order requireOrder(Long orderId) {
        return orders.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Không tìm thấy đơn"));
    }

    private void requireSeller(Order order, User user) {
        if (!order.getSeller().getId().equals(user.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ORDER_SELLER", "Chỉ người bán mới thực hiện được");
        }
    }

    private void requireBuyer(Order order, User user) {
        if (!order.getBuyer().getId().equals(user.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ORDER_BUYER", "Chỉ người mua mới thực hiện được");
        }
    }

    private void requireParticipant(Order order, User user) {
        if (!order.getBuyer().getId().equals(user.getId()) && !order.getSeller().getId().equals(user.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ORDER_PARTICIPANT", "Bạn không thuộc đơn này");
        }
    }
}
