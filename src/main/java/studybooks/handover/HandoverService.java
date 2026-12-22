package studybooks.handover;

import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import studybooks.audit.AuditService;
import studybooks.auth.User;
import studybooks.common.ApiException;
import studybooks.handover.entity.Handover;
import studybooks.handover.entity.Payment;
import studybooks.handover.repository.HandoverRepository;
import studybooks.handover.repository.PaymentRepository;
import studybooks.order.OrderService;
import studybooks.order.OrderStatus;
import studybooks.order.entity.Order;
import studybooks.order.repository.OrderRepository;

/**
 * Ban giao mot cham theo FR-HAND-06: moi ben bam mot nut xac nhan duy nhat;
 * don chi COMPLETED khi du xac nhan cua hai ben. Voi tien mat, xac nhan cua
 * nguoi ban dong thoi ghi nhan da nhan tien.
 */
@Service
public class HandoverService {

    private final HandoverRepository handovers;
    private final PaymentRepository payments;
    private final OrderRepository orders;
    private final OrderService orderService;
    private final AuditService audit;

    public HandoverService(HandoverRepository handovers, PaymentRepository payments,
                           OrderRepository orders, OrderService orderService, AuditService audit) {
        this.handovers = handovers;
        this.payments = payments;
        this.orders = orders;
        this.orderService = orderService;
        this.audit = audit;
    }

    public record HandoverState(Long orderId, boolean requesterConfirmed, boolean sellerConfirmed, String orderStatus) {}

    /**
     * Ghi nhan thanh toan theo D3: nhanh chuyen khoan di qua reportPaid cua OrderService;
     * tien mat ghi nhan tai diem hen khi don da o AWAITING_HANDOVER.
     */
    @Transactional
    public Payment recordPayment(User buyer, Long orderId, String method) {
        Order order = requireOrder(orderId);
        requireBuyer(order, buyer);
        if (!Set.of("CASH", "BANK_TRANSFER", "EWALLET").contains(method)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAYMENT_METHOD", "Phương thức thanh toán không hợp lệ");
        }
        if (order.getStatus() == OrderStatus.AWAITING_PAYMENT) {
            orderService.reportPaid(buyer, orderId);
            return payments.findByOrder(order).orElseThrow(
                    () -> new ApiException(HttpStatus.CONFLICT, "PAYMENT_NOT_RECORDED", "Chưa có ghi nhận thanh toán"));
        }
        if (order.getStatus() == OrderStatus.AWAITING_HANDOVER && "CASH".equals(method)) {
            return payments.findByOrder(order)
                    .orElseGet(() -> payments.save(new Payment(order, "CASH", order.getPriceVnd())));
        }
        throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_ACTIVE", "Đơn không ở trạng thái ghi nhận thanh toán");
    }

    @Transactional
    public HandoverState confirmHandover(User user, Long orderId) {
        Order order = requireOrder(orderId);
        boolean isBuyer = order.getBuyer().getId().equals(user.getId());
        boolean isSeller = order.getSeller().getId().equals(user.getId());
        if (!isBuyer && !isSeller) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ORDER_PARTICIPANT", "Bạn không thuộc đơn này");
        }
        if (order.getStatus() != OrderStatus.AWAITING_HANDOVER) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_AWAITING_HANDOVER", "Đơn chưa tới bước giao nhận");
        }
        Handover handover = handovers.findByOrder(order)
                .orElseGet(() -> handovers.save(new Handover(order, order.getHandoverPoint())));
        // Moi phia xac nhan doc lap, ai truoc cung duoc; bam lai khong doi gi.
        // Don chi COMPLETED khi du hai xac nhan o duoi.
        if (isBuyer) {
            if (handover.getRequesterConfirmedAt() == null) {
                handover.confirmByRequester();
                audit.record("ORDER_HANDOVER", orderId, "AWAITING_HANDOVER", "AWAITING_HANDOVER",
                        user.getId(), "Nguoi mua da xac nhan nhan sach");
            }
        } else {
            if (handover.getSellerConfirmedAt() == null) {
                handover.confirmBySeller();
                audit.record("ORDER_HANDOVER", orderId, "AWAITING_HANDOVER", "AWAITING_HANDOVER",
                        user.getId(), "Nguoi ban da xac nhan giao sach");
            }
        }
        if (handover.bothConfirmed()) {
            Order completed = orderService.completeFromHandover(orderId, user);
            payments.findByOrder(completed).ifPresentOrElse(Payment::confirmBySeller, () -> {
                if (completed.getPriceVnd() > 0) {
                    Payment cash = new Payment(completed, "CASH", completed.getPriceVnd());
                    cash.confirmBySeller();
                    payments.save(cash);
                }
            });
            return new HandoverState(orderId, true, true, completed.getStatus().name());
        }
        return new HandoverState(orderId,
                handover.getRequesterConfirmedAt() != null,
                handover.getSellerConfirmedAt() != null,
                order.getStatus().name());
    }

    private Order requireOrder(Long orderId) {
        return orders.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Không tìm thấy đơn"));
    }

    private void requireBuyer(Order order, User user) {
        if (!order.getBuyer().getId().equals(user.getId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NOT_ORDER_BUYER", "Chỉ người mua mới thực hiện được");
        }
    }
}
