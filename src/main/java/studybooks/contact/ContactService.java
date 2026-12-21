package studybooks.contact;

import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studybooks.audit.AuditService;
import studybooks.auth.User;
import studybooks.auth.UserRepository;
import studybooks.common.ApiException;
import studybooks.order.OrderStatus;
import studybooks.order.repository.OrderRepository;

@Service
public class ContactService {

    // Đơn tranh chấp vẫn giữ sách nhưng phải ngừng chia sẻ liên hệ.
    private static final Set<OrderStatus> CONTACT_ALLOWED = Set.of(
            OrderStatus.ACCEPTED, OrderStatus.AWAITING_PAYMENT, OrderStatus.BUYER_REPORTED_PAID,
            OrderStatus.SELLER_CONFIRMED_RECEIVED, OrderStatus.AWAITING_HANDOVER);

    private final UserRepository users;
    private final OrderRepository orders;
    private final AuditService audit;

    public ContactService(UserRepository users, OrderRepository orders, AuditService audit) {
        this.users = users;
        this.orders = orders;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public String mine(Long userId) {
        return currentUser(userId).getContactText();
    }

    @Transactional
    public String update(Long userId, String contactText) {
        User user = currentUser(userId);
        user.setContactText(contactText.isBlank() ? null : contactText.strip());
        return user.getContactText();
    }

    @Transactional
    public String partner(Long userId, Long orderId) {
        var order = orders.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Không tìm thấy đơn"));
        boolean buyer = order.getBuyer().getId().equals(userId);
        if (!buyer && !order.getSeller().getId().equals(userId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ORDER_PARTICIPANT",
                    "Chỉ hai bên trong đơn được xem liên hệ");
        }
        if (!CONTACT_ALLOWED.contains(order.getStatus())) {
            String message = switch (order.getStatus()) {
                case REQUESTED, SUSPENDED -> "Liên hệ sẽ hiện khi chủ tin duyệt đơn";
                case DISPUTED -> "Liên hệ đã ẩn vì đơn đang tranh chấp";
                default -> "Liên hệ đã ẩn vì đơn đã đóng";
            };
            throw new ApiException(HttpStatus.FORBIDDEN, "CONTACT_NOT_AVAILABLE", message);
        }
        User partner = buyer ? order.getSeller() : order.getBuyer();
        String contact = partner.getContactText();
        if (contact != null) {
            audit.record("ORDER_CONTACT", orderId, null, null, userId, "Xem liên hệ đối tác");
        }
        return contact;
    }

    private User currentUser(Long userId) {
        return users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "USER_NOT_FOUND", "Người dùng không tồn tại"));
    }
}
