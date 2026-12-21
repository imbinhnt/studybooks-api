package studybooks.rating;

import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studybooks.common.ApiException;

/** Đánh giá đối tác sau giao dịch hoàn tất, mỗi người một lần cho mỗi đơn. */
@Service
@Transactional
public class RatingService {

    public record RatingView(long id, long orderId, long raterId, long rateeId,
                             int stars, String comment, Instant createdAt) {}

    private record OrderParties(long buyerId, long sellerId, String status) {}

    private final JdbcClient jdbc;

    public RatingService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public RatingView rate(long raterId, long orderId, Integer stars, String comment) {
        if (stars == null || stars < 1 || stars > 5) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STARS", "Số sao phải là số nguyên từ 1 đến 5");
        }
        String trimmed = comment == null ? null : comment.strip();
        if (trimmed != null && trimmed.length() > 500) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_COMMENT", "Nhận xét tối đa 500 ký tự");
        }
        OrderParties order = jdbc.sql("SELECT buyer_id, seller_id, status FROM orders WHERE id = ?")
                .param(orderId).query(OrderParties.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Không tìm thấy đơn"));
        if (raterId != order.buyerId() && raterId != order.sellerId()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ORDER_PARTICIPANT",
                    "Chỉ người tham gia đơn mới đánh giá được");
        }
        if (!"COMPLETED".equals(order.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_COMPLETED",
                    "Chỉ đánh giá được khi giao dịch đã hoàn tất");
        }
        long rateeId = raterId == order.buyerId() ? order.sellerId() : order.buyerId();
        // Ràng buộc duy nhất (order_id, rater_id) của V11 chặn lần đánh giá thứ hai.
        var inserted = jdbc.sql("""
                INSERT INTO ratings (order_id, rater_id, ratee_id, stars, comment)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (order_id, rater_id) DO NOTHING
                RETURNING id, order_id, rater_id, ratee_id, stars, comment, created_at
                """).params(orderId, raterId, rateeId, stars,
                        trimmed == null || trimmed.isEmpty() ? null : trimmed)
                .query(RatingView.class).optional();
        return inserted.orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "ALREADY_RATED",
                "Bạn đã đánh giá giao dịch này rồi"));
    }

    public List<RatingView> mine(long raterId) {
        return jdbc.sql("""
                SELECT id, order_id, rater_id, ratee_id, stars, comment, created_at
                FROM ratings WHERE rater_id = ? ORDER BY created_at DESC, id DESC
                """).param(raterId).query(RatingView.class).list();
    }
}
