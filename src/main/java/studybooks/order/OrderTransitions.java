package studybooks.order;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Bang chuyen trang thai don (SRS FR-ORD-06/07/08/09, FR-PAY-02, FR-DISP).
 * Moi chuyen trang thai deu phai qua guard nay va ghi audit_log o tang service.
 */
public final class OrderTransitions {

    public record Context(PaymentMethod paymentMethod, long amountVnd) {
        boolean transferBranch() {
            return paymentMethod != null && paymentMethod.requiresTwoPartyConfirmation() && amountVnd > 0;
        }
    }

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED = new EnumMap<>(OrderStatus.class);

    static {
        ALLOWED.put(OrderStatus.REQUESTED, EnumSet.of(
                OrderStatus.ACCEPTED, OrderStatus.REJECTED, OrderStatus.SUSPENDED,
                OrderStatus.EXPIRED, OrderStatus.CANCELLED));
        ALLOWED.put(OrderStatus.SUSPENDED, EnumSet.of(
                OrderStatus.REQUESTED, OrderStatus.EXPIRED, OrderStatus.CANCELLED));
        ALLOWED.put(OrderStatus.ACCEPTED, EnumSet.of(
                OrderStatus.AWAITING_PAYMENT, OrderStatus.AWAITING_HANDOVER,
                OrderStatus.EXPIRED, OrderStatus.CANCELLED, OrderStatus.DISPUTED));
        ALLOWED.put(OrderStatus.AWAITING_PAYMENT, EnumSet.of(
                OrderStatus.BUYER_REPORTED_PAID, OrderStatus.EXPIRED,
                OrderStatus.CANCELLED, OrderStatus.DISPUTED));
        // Nguoi mua da bao tra ma nguoi ban im lang qua han: vao DISPUTED de nguoi that ket luan,
        // khong tu het han tra sach ve trang thai trong khi tien co the da chuyen.
        ALLOWED.put(OrderStatus.BUYER_REPORTED_PAID, EnumSet.of(
                OrderStatus.SELLER_CONFIRMED_RECEIVED, OrderStatus.DISPUTED));
        ALLOWED.put(OrderStatus.SELLER_CONFIRMED_RECEIVED, EnumSet.of(
                OrderStatus.AWAITING_HANDOVER, OrderStatus.CANCELLED, OrderStatus.DISPUTED));
        ALLOWED.put(OrderStatus.AWAITING_HANDOVER, EnumSet.of(
                OrderStatus.COMPLETED, OrderStatus.EXPIRED,
                OrderStatus.CANCELLED, OrderStatus.DISPUTED));
        // DISPUTED dong bang: khong tu het han (FR-ORD-08). Ket cuc do quan tri vien ghi (FR-DISP-02).
        ALLOWED.put(OrderStatus.DISPUTED, EnumSet.of(
                OrderStatus.COMPLETED, OrderStatus.CANCELLED));
    }

    private OrderTransitions() {
    }

    public static boolean canTransition(OrderStatus from, OrderStatus to, Context ctx) {
        if (from == null || to == null || from.isTerminal()) {
            return false;
        }
        if (!ALLOWED.getOrDefault(from, Set.of()).contains(to)) {
            return false;
        }
        if (from == OrderStatus.ACCEPTED && to == OrderStatus.AWAITING_PAYMENT) {
            return ctx != null && ctx.transferBranch();
        }
        if (from == OrderStatus.ACCEPTED && to == OrderStatus.AWAITING_HANDOVER) {
            return ctx == null || !ctx.transferBranch();
        }
        return true;
    }

    public static void requireTransition(OrderStatus from, OrderStatus to, Context ctx) {
        if (!canTransition(from, to, ctx)) {
            throw new IllegalStateException("Khong duoc chuyen don tu " + from + " sang " + to);
        }
    }
}
