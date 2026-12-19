package studybooks.order;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Kiem chung bang chuyen trang thai theo SRS muc 7:
 * AT-PAY-01..03, AT-PAY-07, AT-ORD-01/02 (phan guard trang thai).
 */
class OrderTransitionsTest {

    private static final OrderTransitions.Context CASH =
            new OrderTransitions.Context(PaymentMethod.CASH, 50_000);
    private static final OrderTransitions.Context TRANSFER =
            new OrderTransitions.Context(PaymentMethod.BANK_TRANSFER, 50_000);
    private static final OrderTransitions.Context EWALLET =
            new OrderTransitions.Context(PaymentMethod.EWALLET, 50_000);
    private static final OrderTransitions.Context FREE =
            new OrderTransitions.Context(null, 0);

    @Test
    void atPay07_cashBranchGoesStraightToHandover() {
        assertTrue(OrderTransitions.canTransition(OrderStatus.REQUESTED, OrderStatus.ACCEPTED, CASH));
        assertTrue(OrderTransitions.canTransition(OrderStatus.ACCEPTED, OrderStatus.AWAITING_HANDOVER, CASH));
        assertFalse(OrderTransitions.canTransition(OrderStatus.ACCEPTED, OrderStatus.AWAITING_PAYMENT, CASH));
        assertTrue(OrderTransitions.canTransition(OrderStatus.AWAITING_HANDOVER, OrderStatus.COMPLETED, CASH));
    }

    @Test
    void atPay01_transferBranchNeedsTwoPartyConfirmation() {
        assertTrue(OrderTransitions.canTransition(OrderStatus.ACCEPTED, OrderStatus.AWAITING_PAYMENT, TRANSFER));
        assertFalse(OrderTransitions.canTransition(OrderStatus.ACCEPTED, OrderStatus.AWAITING_HANDOVER, TRANSFER));
        assertTrue(OrderTransitions.canTransition(OrderStatus.AWAITING_PAYMENT, OrderStatus.BUYER_REPORTED_PAID, TRANSFER));
        assertFalse(OrderTransitions.canTransition(OrderStatus.AWAITING_PAYMENT, OrderStatus.COMPLETED, TRANSFER));
        assertTrue(OrderTransitions.canTransition(OrderStatus.BUYER_REPORTED_PAID, OrderStatus.SELLER_CONFIRMED_RECEIVED, TRANSFER));
        assertTrue(OrderTransitions.canTransition(OrderStatus.SELLER_CONFIRMED_RECEIVED, OrderStatus.AWAITING_HANDOVER, TRANSFER));
    }

    @Test
    void ewalletFollowsTransferBranch() {
        assertTrue(OrderTransitions.canTransition(OrderStatus.ACCEPTED, OrderStatus.AWAITING_PAYMENT, EWALLET));
        assertFalse(OrderTransitions.canTransition(OrderStatus.ACCEPTED, OrderStatus.AWAITING_HANDOVER, EWALLET));
    }

    @Test
    void giftAndZeroTopUpExchangeSkipPaymentStates() {
        assertTrue(OrderTransitions.canTransition(OrderStatus.ACCEPTED, OrderStatus.AWAITING_HANDOVER, FREE));
        assertFalse(OrderTransitions.canTransition(OrderStatus.ACCEPTED, OrderStatus.AWAITING_PAYMENT, FREE));
    }

    @Test
    void atPay02_buyerReportedPaidTimeoutGoesToDisputeNotExpiry() {
        assertFalse(OrderTransitions.canTransition(OrderStatus.BUYER_REPORTED_PAID, OrderStatus.EXPIRED, TRANSFER));
        assertTrue(OrderTransitions.canTransition(OrderStatus.BUYER_REPORTED_PAID, OrderStatus.DISPUTED, TRANSFER));
    }

    @Test
    void atPay03_disputedIsFrozenUntilAdminConclusion() {
        assertFalse(OrderTransitions.canTransition(OrderStatus.DISPUTED, OrderStatus.EXPIRED, TRANSFER));
        assertTrue(OrderTransitions.canTransition(OrderStatus.DISPUTED, OrderStatus.COMPLETED, TRANSFER));
        assertTrue(OrderTransitions.canTransition(OrderStatus.DISPUTED, OrderStatus.CANCELLED, TRANSFER));
    }

    @Test
    void atOrd02_requestedExpiryIsExpiredNotRejected() {
        assertTrue(OrderTransitions.canTransition(OrderStatus.REQUESTED, OrderStatus.EXPIRED, CASH));
        assertTrue(OrderTransitions.canTransition(OrderStatus.REQUESTED, OrderStatus.REJECTED, CASH));
        assertTrue(OrderTransitions.canTransition(OrderStatus.REQUESTED, OrderStatus.CANCELLED, CASH));
    }

    @Test
    void exchangeSuspensionRoundTrip() {
        assertTrue(OrderTransitions.canTransition(OrderStatus.REQUESTED, OrderStatus.SUSPENDED, FREE));
        assertTrue(OrderTransitions.canTransition(OrderStatus.SUSPENDED, OrderStatus.REQUESTED, FREE));
        assertFalse(OrderTransitions.canTransition(OrderStatus.SUSPENDED, OrderStatus.ACCEPTED, FREE));
    }

    @Test
    void terminalStatesRejectEverything() {
        for (OrderStatus terminal : new OrderStatus[]{OrderStatus.REJECTED, OrderStatus.COMPLETED, OrderStatus.EXPIRED, OrderStatus.CANCELLED}) {
            assertFalse(OrderTransitions.canTransition(terminal, OrderStatus.REQUESTED, CASH), terminal.name());
            assertFalse(OrderTransitions.canTransition(terminal, OrderStatus.COMPLETED, CASH), terminal.name());
        }
    }

    @Test
    void illegalSkipsAreRejected() {
        assertFalse(OrderTransitions.canTransition(OrderStatus.REQUESTED, OrderStatus.COMPLETED, CASH));
        assertFalse(OrderTransitions.canTransition(OrderStatus.REQUESTED, OrderStatus.AWAITING_HANDOVER, CASH));
        assertThrows(IllegalStateException.class,
                () -> OrderTransitions.requireTransition(OrderStatus.REQUESTED, OrderStatus.COMPLETED, CASH));
    }
}
