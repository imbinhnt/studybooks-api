package studybooks.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.mockito.junit.jupiter.MockitoExtension;
import studybooks.audit.AuditLogRepository;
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

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orders;
    @Mock
    private ListingRepository listings;
    @Mock
    private PaymentRepository payments;
    @Mock
    private AuditLogRepository auditLogs;

    private OrderService service;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        // NotificationService thật trên JdbcClient giả: Mockito không mock được class này trên Java 25.
        JdbcClient jdbc = Mockito.mock(JdbcClient.class);
        JdbcClient.StatementSpec spec = Mockito.mock(JdbcClient.StatementSpec.class);
        Mockito.lenient().when(jdbc.sql(anyString())).thenReturn(spec);
        Mockito.lenient().when(spec.params(any(), any(), any(), any())).thenReturn(spec);
        Mockito.lenient().when(orders.findByListingAndStatusIn(any(), any())).thenReturn(List.of());
        service = new OrderService(orders, listings, payments, new AuditService(auditLogs),
                new NotificationService(jdbc), jdbc, new studybooks.listing.WantService(jdbc), null);
    }

    private User user(long id, String email) {
        User u = new User(email, "hash", "Người dùng " + id, null, true);
        try {
            var f = User.class.getDeclaredField("id");
            f.setAccessible(true);
            f.set(u, id);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return u;
    }

    private Listing listingOf(User seller) {
        Listing listing = new Listing(seller, null, 150000, "GOOD", "");
        try {
            var f = Listing.class.getDeclaredField("id");
            f.setAccessible(true);
            f.set(listing, 7L);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return listing;
    }

    private Order orderOf(Listing listing, User buyer, PaymentMethod method) {
        Order order = new Order(listing, buyer, listing.getPriceVnd(),
                Instant.now().plus(Duration.ofHours(48)), null);
        order.setPaymentMethod(method);
        try {
            var f = Order.class.getDeclaredField("id");
            f.setAccessible(true);
            f.set(order, 11L);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return order;
    }

    @Test
    void selfPurchaseIsRejected() {
        User seller = user(1L, "ban@student.hcmue.edu.vn");
        when(listings.findById(7L)).thenReturn(Optional.of(listingOf(seller)));
        ApiException ex = assertThrows(ApiException.class,
                () -> service.create(seller, 7L, PaymentMethod.CASH, null, 0, null));
        assertEquals("SELF_PURCHASE_NOT_ALLOWED", ex.getCode());
        verify(listings, never()).claimForOrder(any());
    }

    @Test
    void createRequestDoesNotHoldListingYet() {
        User seller = user(1L, "ban@student.hcmue.edu.vn");
        User buyer = user(2L, "mua@student.hcmue.edu.vn");
        when(listings.findById(7L)).thenReturn(Optional.of(listingOf(seller)));
        when(orders.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
        Order order = service.create(buyer, 7L, PaymentMethod.CASH, null, 0, "key-1");
        assertEquals(OrderStatus.REQUESTED, order.getStatus());
        assertEquals(150000, order.getPriceVnd());
        long hours = Duration.between(Instant.now(), order.getExpiresAt()).toHours();
        assertTrue(hours >= 47 && hours <= 48);
        verify(listings, never()).claimForOrder(any());
    }

    @Test
    void duplicateOpenRequestIsRejected() {
        User seller = user(1L, "ban@student.hcmue.edu.vn");
        User buyer = user(2L, "mua@student.hcmue.edu.vn");
        Listing listing = listingOf(seller);
        when(listings.findById(7L)).thenReturn(Optional.of(listing));
        when(orders.existsByBuyerAndListingAndStatusIn(eq(buyer), eq(listing), any())).thenReturn(true);
        ApiException ex = assertThrows(ApiException.class,
                () -> service.create(buyer, 7L, PaymentMethod.CASH, null, 0, null));
        assertEquals("DUPLICATE_REQUEST", ex.getCode());
    }

    @Test
    void acceptCashGoesToHandoverAndClaimsListing() {
        User seller = user(1L, "ban@student.hcmue.edu.vn");
        User buyer = user(2L, "mua@student.hcmue.edu.vn");
        Order order = orderOf(listingOf(seller), buyer, PaymentMethod.CASH);
        when(orders.findById(11L)).thenReturn(Optional.of(order));
        when(listings.claimForOrder(7L)).thenReturn(1);
        Order accepted = service.accept(seller, 11L, "Thu vien co so 1");
        assertEquals(OrderStatus.AWAITING_HANDOVER, accepted.getStatus());
        verify(orders).rejectOtherRequests(7L, 11L);
    }

    @Test
    void acceptTransferGoesToAwaitingPaymentAndCreatesPaymentRecord() {
        User seller = user(1L, "ban@student.hcmue.edu.vn");
        User buyer = user(2L, "mua@student.hcmue.edu.vn");
        Listing listing = listingOf(seller);
        try {
            var f = Listing.class.getDeclaredField("acceptTransfer");
            f.setAccessible(true);
            f.set(listing, true);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        Order order = orderOf(listing, buyer, PaymentMethod.BANK_TRANSFER);
        when(orders.findById(11L)).thenReturn(Optional.of(order));
        when(listings.claimForOrder(7L)).thenReturn(1);
        Order accepted = service.accept(seller, 11L, null);
        assertEquals(OrderStatus.AWAITING_PAYMENT, accepted.getStatus());
        verify(payments).save(any(Payment.class));
    }

    @Test
    void acceptLostRaceReturnsConflict() {
        User seller = user(1L, "ban@student.hcmue.edu.vn");
        User buyer = user(2L, "mua@student.hcmue.edu.vn");
        Order order = orderOf(listingOf(seller), buyer, PaymentMethod.CASH);
        when(orders.findById(11L)).thenReturn(Optional.of(order));
        when(listings.claimForOrder(7L)).thenReturn(0);
        ApiException ex = assertThrows(ApiException.class, () -> service.accept(seller, 11L, null));
        assertEquals("LISTING_NOT_AVAILABLE", ex.getCode());
    }

    @Test
    void transferChainReachesHandoverOnlyAfterSellerConfirms() {
        User seller = user(1L, "ban@student.hcmue.edu.vn");
        User buyer = user(2L, "mua@student.hcmue.edu.vn");
        Order order = orderOf(listingOf(seller), buyer, PaymentMethod.BANK_TRANSFER);
        order.setStatus(OrderStatus.AWAITING_PAYMENT);
        when(orders.findById(11L)).thenReturn(Optional.of(order));
        when(payments.findByOrder(order)).thenReturn(Optional.of(new Payment(order, "BANK_TRANSFER", 150000)));
        service.reportPaid(buyer, 11L);
        assertEquals(OrderStatus.BUYER_REPORTED_PAID, order.getStatus());
        service.confirmReceived(seller, 11L);
        assertEquals(OrderStatus.AWAITING_HANDOVER, order.getStatus());
    }

    @Test
    void expireDueMovesBuyerReportedPaidToDisputed() {
        User seller = user(1L, "ban@student.hcmue.edu.vn");
        User buyer = user(2L, "mua@student.hcmue.edu.vn");
        Order order = orderOf(listingOf(seller), buyer, PaymentMethod.BANK_TRANSFER);
        order.setStatus(OrderStatus.BUYER_REPORTED_PAID);
        order.setExpiresAt(Instant.now().minus(Duration.ofHours(1)));
        when(orders.findByStatusInAndExpiresAtBefore(any(), any()))
                .thenReturn(List.of(), List.of(order));
        int changed = service.expireDue(Instant.now());
        assertEquals(1, changed);
        assertEquals(OrderStatus.DISPUTED, order.getStatus());
    }
}
