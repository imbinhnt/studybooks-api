package studybooks.notification;

import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studybooks.common.ApiException;
import studybooks.order.entity.Order;

/** Thông báo trên website cho bốn sự kiện giao dịch; không chứa thông tin liên hệ. */
@Service
@Transactional
public class NotificationService {

    public record NotificationView(long id, String type, long orderId, long listingId, String title,
                                   String message, boolean read, Instant createdAt) {}

    private final JdbcClient jdbc;

    public NotificationService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Ràng buộc duy nhất (người nhận, loại, đơn) chặn thông báo trùng khi thao tác bị gọi lại. */
    public void notify(long recipientId, String type, Order order, String message) {
        jdbc.sql("""
                INSERT INTO notifications (recipient_id, type, order_id, message)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (recipient_id, type, order_id) DO NOTHING
                """).params(recipientId, type, order.getId(), truncate(message)).update();
    }

    public List<NotificationView> list(long userId) {
        return jdbc.sql("""
                SELECT n.id, n.type, coalesce(n.order_id, 0) AS order_id,
                       coalesce(n.listing_id, o.listing_id, 0) AS listing_id,
                       coalesce(l.title, b.title, '') AS title, n.message, n.is_read AS read, n.created_at
                FROM notifications n
                LEFT JOIN orders o ON o.id = n.order_id
                LEFT JOIN listings l ON l.id = coalesce(n.listing_id, o.listing_id)
                LEFT JOIN books b ON b.id = l.book_id
                WHERE n.recipient_id = ?
                ORDER BY n.created_at DESC, n.id DESC
                LIMIT 100
                """).param(userId).query(NotificationView.class).list();
    }

    public long unreadCount(long userId) {
        return jdbc.sql("SELECT count(*) FROM notifications WHERE recipient_id = ? AND NOT is_read")
                .param(userId).query(Long.class).single();
    }

    public void markRead(long userId, long notificationId) {
        int updated = jdbc.sql("UPDATE notifications SET is_read = TRUE WHERE id = ? AND recipient_id = ?")
                .params(notificationId, userId).update();
        if (updated == 0) {
            // 404 thay vì 403 để không lộ thông báo của người khác có tồn tại hay không.
            throw new ApiException(HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND", "Không tìm thấy thông báo");
        }
    }

    public void markAllRead(long userId) {
        jdbc.sql("UPDATE notifications SET is_read = TRUE WHERE recipient_id = ? AND NOT is_read")
                .param(userId).update();
    }

    private String truncate(String message) {
        return message.length() <= 500 ? message : message.substring(0, 497) + "...";
    }
}
