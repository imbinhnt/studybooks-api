package studybooks.payment;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studybooks.audit.AuditService;
import studybooks.auth.User;
import studybooks.common.ApiException;
import studybooks.order.OrderService;
import studybooks.order.OrderStatus;
import studybooks.order.entity.Order;
import studybooks.order.repository.OrderRepository;

/**
 * Bộ mô phỏng cổng thanh toán. Số tiền luôn lấy từ đơn phía máy chủ, phản hồi
 * chỉ là tín hiệu: chống xử lý trùng theo mã giao dịch bằng chuyển trạng thái
 * nguyên tử PENDING -> kết quả, lần gửi lại trả kết quả đã ghi.
 * Thành công đi qua đúng bước người mua báo đã trả, vẫn chờ chủ tin xác nhận.
 */
@Service
public class PaymentSimulatorService {

    public record SessionView(String txnCode, long orderId, long amountVnd, String method,
                              String status, String expiresAt, boolean simulated) {}

    public record CallbackResult(String txnCode, long orderId, String result,
                                 String orderStatus, boolean duplicate) {}

    private record SessionRow(String txnCode, long orderId, long amountVnd, String method,
                              String status, Instant expiresAt) {}

    private final JdbcClient jdbc;
    private final OrderRepository orders;
    private final OrderService orderService;
    private final AuditService audit;

    public PaymentSimulatorService(JdbcClient jdbc, OrderRepository orders,
                                   OrderService orderService, AuditService audit) {
        this.jdbc = jdbc;
        this.orders = orders;
        this.orderService = orderService;
        this.audit = audit;
    }

    @Transactional
    public SessionView createSession(User buyer, Long orderId) {
        Order order = requireBuyerOrder(buyer, orderId);
        if (order.getStatus() != OrderStatus.AWAITING_PAYMENT) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_AWAITING_PAYMENT",
                    "Đơn không ở trạng thái chờ thanh toán");
        }
        // Tải lại trang không tạo phiên trùng: dùng lại phiên đang chờ chưa hết hạn.
        var pending = jdbc.sql("SELECT txn_code, order_id, amount_vnd, method, status, expires_at "
                        + "FROM payment_sessions WHERE order_id = ? AND status = 'PENDING' "
                        + "AND expires_at > now() ORDER BY id DESC LIMIT 1")
                .param(orderId).query(this::mapRow).optional();
        if (pending.isPresent()) return view(pending.get());
        String txnCode = "SIM-" + UUID.randomUUID().toString().substring(0, 13).toUpperCase();
        Instant expiresAt = Instant.now().plus(15, ChronoUnit.MINUTES);
        jdbc.sql("INSERT INTO payment_sessions (txn_code, order_id, amount_vnd, method, expires_at) "
                        + "VALUES (?, ?, ?, ?, ?)")
                .params(txnCode, orderId, order.getPriceVnd(),
                        order.getPaymentMethod() != null ? order.getPaymentMethod().name() : "TRANSFER",
                        java.sql.Timestamp.from(expiresAt))
                .update();
        audit.record("PAYMENT_SESSION", orderId, null, "PENDING", buyer.getId(),
                "Tạo phiên thanh toán mô phỏng " + txnCode + " số tiền " + order.getPriceVnd());
        return new SessionView(txnCode, orderId, order.getPriceVnd(),
                order.getPaymentMethod() != null ? order.getPaymentMethod().name() : "TRANSFER",
                "PENDING", expiresAt.toString(), true);
    }

    @Transactional
    public CallbackResult callback(User buyer, String txnCode, String result, Long amountVnd) {
        SessionRow session = jdbc.sql("SELECT txn_code, order_id, amount_vnd, method, status, expires_at "
                        + "FROM payment_sessions WHERE txn_code = ?")
                .param(txnCode).query(this::mapRow).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PAYMENT_SESSION_NOT_FOUND",
                        "Không tìm thấy phiên thanh toán mô phỏng"));
        Order order = requireBuyerOrder(buyer, session.orderId());
        if (amountVnd != null && amountVnd != session.amountVnd()) {
            audit.record("PAYMENT_SESSION", session.orderId(), session.status(), session.status(),
                    buyer.getId(), "Phản hồi mô phỏng sai số tiền cho " + txnCode
                            + ": nhận " + amountVnd + ", đúng " + session.amountVnd());
            throw new ApiException(HttpStatus.BAD_REQUEST, "AMOUNT_MISMATCH",
                    "Số tiền phản hồi không khớp số tiền của đơn");
        }
        String target = switch (result == null ? "" : result) {
            case "SUCCEEDED" -> "SUCCEEDED";
            case "FAILED" -> "FAILED";
            case "TIMED_OUT" -> "TIMED_OUT";
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAYMENT_RESULT",
                    "Kết quả mô phỏng không hợp lệ");
        };
        // Chuyển trạng thái nguyên tử: chỉ lần đầu thắng, lần trùng trả kết quả đã ghi.
        int updated = jdbc.sql("UPDATE payment_sessions SET status = ?, resolved_at = now() "
                        + "WHERE txn_code = ? AND status = 'PENDING'")
                .params(target, txnCode).update();
        if (updated == 0) {
            SessionRow recorded = jdbc.sql("SELECT txn_code, order_id, amount_vnd, method, status, expires_at "
                            + "FROM payment_sessions WHERE txn_code = ?")
                    .param(txnCode).query(this::mapRow).single();
            return new CallbackResult(txnCode, session.orderId(), recorded.status(),
                    order.getStatus().name(), true);
        }
        audit.record("PAYMENT_SESSION", session.orderId(), "PENDING", target, buyer.getId(),
                "Kết quả thanh toán mô phỏng " + txnCode + ": " + target
                        + " số tiền " + session.amountVnd());
        if ("SUCCEEDED".equals(target)) {
            // Như người mua báo đã trả; vẫn chờ chủ tin xác nhận đã thu.
            orderService.reportPaid(buyer, session.orderId());
        }
        Order after = orders.findById(session.orderId()).orElseThrow();
        return new CallbackResult(txnCode, session.orderId(), target, after.getStatus().name(), false);
    }

    private Order requireBuyerOrder(User buyer, Long orderId) {
        Order order = orders.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                        "Không tìm thấy đơn"));
        if (!order.getBuyer().getId().equals(buyer.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ORDER_BUYER",
                    "Chỉ người mua của đơn mới thanh toán được cho đơn này");
        }
        return order;
    }

    private SessionRow mapRow(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new SessionRow(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getString(4),
                rs.getString(5), rs.getTimestamp(6).toInstant());
    }

    private SessionView view(SessionRow row) {
        return new SessionView(row.txnCode(), row.orderId(), row.amountVnd(), row.method(),
                row.status(), row.expiresAt().toString(), true);
    }
}
