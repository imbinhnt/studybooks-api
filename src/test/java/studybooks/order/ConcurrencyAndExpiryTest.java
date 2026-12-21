package studybooks.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import studybooks.TestcontainersConfig;
import studybooks.auth.User;
import studybooks.auth.UserRepository;
import studybooks.common.ApiException;

/**
 * Kiểm chứng hai tuyên bố cốt lõi: chống giữ trùng khi duyệt đồng thời,
 * và đơn đã thu tiền quá hạn bàn giao chuyển tranh chấp thay vì mở lại sách.
 * Không dùng @Transactional vì các luồng duyệt cần transaction riêng thật.
 */
@SpringBootTest
@Import(TestcontainersConfig.class)
class ConcurrencyAndExpiryTest {

    private static final AtomicInteger SEQ = new AtomicInteger();

    @Autowired OrderService orderService;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate db;

    private User account(String name) {
        String unique = name + "-" + System.nanoTime() + "-" + SEQ.incrementAndGet();
        Long id = db.queryForObject("""
                INSERT INTO users(email,password_hash,display_name,role)
                VALUES (?, 'test', ?, 'USER') RETURNING id
                """, Long.class, unique + "@hcmue.edu.vn", name);
        return users.findById(id).orElseThrow();
    }

    private long listing(long sellerId, String type) {
        return db.queryForObject("""
                INSERT INTO listings(seller_id,title,author,type,condition_grade,price_vnd,originality,status,accept_cash,accept_transfer)
                VALUES (?, ?, 'Nhóm kiểm thử 07', ?, 'GOOD', 100000, 'ORIGINAL', 'AVAILABLE', TRUE, TRUE) RETURNING id
                """, Long.class, sellerId, "T07-" + System.nanoTime() + "-" + SEQ.incrementAndGet(), type);
    }

    private String listingStatus(long id) {
        return db.queryForObject("SELECT status FROM listings WHERE id = ?", String.class, id);
    }

    private String orderStatus(long id) {
        return db.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, id);
    }

    private record Outcome(boolean success, String errorCode) {}

    private List<Outcome> acceptConcurrently(List<Callable<Long>> accepts) throws Exception {
        var pool = Executors.newFixedThreadPool(accepts.size());
        var start = new CountDownLatch(1);
        try {
            List<Future<Outcome>> futures = accepts.stream()
                    .map(accept -> pool.submit(() -> {
                        start.await(5, TimeUnit.SECONDS);
                        try {
                            accept.call();
                            return new Outcome(true, null);
                        } catch (ApiException e) {
                            return new Outcome(false, e.getCode());
                        } catch (Exception e) {
                            return new Outcome(false, e.getClass().getSimpleName());
                        }
                    }))
                    .toList();
            start.countDown();
            var outcomes = new java.util.ArrayList<Outcome>();
            for (Future<Outcome> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void twoConcurrentAcceptsOnSameListingOnlyOneWinsRepeatedly() throws Exception {
        User seller = account("Seller");
        User buyerA = account("BuyerA");
        User buyerB = account("BuyerB");
        for (int round = 0; round < 10; round++) {
            long sale = listing(seller.getId(), "SELL");
            long orderA = orderService.create(buyerA, sale, PaymentMethod.CASH, null, 0, null).getId();
            long orderB = orderService.create(buyerB, sale, PaymentMethod.CASH, null, 0, null).getId();

            List<Outcome> outcomes = acceptConcurrently(List.of(
                    () -> orderService.accept(seller, orderA, null).getId(),
                    () -> orderService.accept(seller, orderB, null).getId()));

            assertEquals(1, outcomes.stream().filter(Outcome::success).count(),
                    "round " + round + ": " + outcomes);
            Outcome loser = outcomes.stream().filter(o -> !o.success()).findFirst().orElseThrow();
            assertEquals("LISTING_NOT_AVAILABLE", loser.errorCode(), "round " + round);
            assertEquals("IN_TRANSACTION", listingStatus(sale));
            // Đơn thắng chờ bàn giao, đơn thua bị từ chối, không đơn nào khác giữ cuốn sách.
            assertEquals(List.of("AWAITING_HANDOVER", "REJECTED"),
                    List.of(orderStatus(orderA), orderStatus(orderB)).stream().sorted().toList());
            assertEquals(1, db.queryForObject("""
                    SELECT count(*) FROM orders WHERE listing_id = ?
                    AND status IN ('ACCEPTED','AWAITING_PAYMENT','BUYER_REPORTED_PAID',
                                   'SELLER_CONFIRMED_RECEIVED','AWAITING_HANDOVER','DISPUTED')
                    """, Integer.class, sale));
        }
    }

    @Test
    void twoConcurrentExchangeAcceptsOnSameListingNoHalfHeldState() throws Exception {
        User seller = account("Seller");
        User buyerA = account("BuyerA");
        User buyerB = account("BuyerB");
        long target = listing(seller.getId(), "EXCHANGE");
        long offeredA = listing(buyerA.getId(), "SELL");
        long offeredB = listing(buyerB.getId(), "SELL");
        long orderA = orderService.create(buyerA, target, null, offeredA, 0, null).getId();
        long orderB = orderService.create(buyerB, target, null, offeredB, 0, null).getId();

        List<Outcome> outcomes = acceptConcurrently(List.of(
                () -> orderService.accept(seller, orderA, null).getId(),
                () -> orderService.accept(seller, orderB, null).getId()));

        assertEquals(1, outcomes.stream().filter(Outcome::success).count(), outcomes.toString());
        assertEquals("IN_TRANSACTION", listingStatus(target));
        boolean aWon = "AWAITING_HANDOVER".equals(orderStatus(orderA));
        // Cuốn đem đổi của bên thắng bị giữ, của bên thua vẫn trống: không nửa vời.
        assertEquals(aWon ? "IN_TRANSACTION" : "AVAILABLE", listingStatus(offeredA));
        assertEquals(aWon ? "AVAILABLE" : "IN_TRANSACTION", listingStatus(offeredB));
        assertEquals("REJECTED", orderStatus(aWon ? orderB : orderA));
    }

    @Test
    void exchangeVersusBuyContendingForOfferedListingNoHalfHeldState() throws Exception {
        User seller = account("Seller");
        User buyerA = account("BuyerA");
        User buyerB = account("BuyerB");
        long target = listing(seller.getId(), "EXCHANGE");
        long offered = listing(buyerA.getId(), "SELL");
        long exchangeOrder = orderService.create(buyerA, target, null, offered, 0, null).getId();
        long buyOrder = orderService.create(buyerB, offered, PaymentMethod.CASH, null, 0, null).getId();

        List<Outcome> outcomes = acceptConcurrently(List.of(
                () -> orderService.accept(seller, exchangeOrder, null).getId(),
                () -> orderService.accept(buyerA, buyOrder, null).getId()));

        assertEquals(1, outcomes.stream().filter(Outcome::success).count(), outcomes.toString());
        assertEquals("IN_TRANSACTION", listingStatus(offered));
        if ("AWAITING_HANDOVER".equals(orderStatus(exchangeOrder))) {
            assertEquals("IN_TRANSACTION", listingStatus(target));
            assertNotEquals("AWAITING_HANDOVER", orderStatus(buyOrder));
        } else {
            // Đổi thua thì cuốn đích phải được trả lại trống, không bị giữ nửa vời.
            assertEquals("AVAILABLE", listingStatus(target));
            assertEquals("AWAITING_HANDOVER", orderStatus(buyOrder));
        }
    }

    private long transferOrder(User seller, User buyer, long sale) {
        long orderId = orderService.create(buyer, sale, PaymentMethod.BANK_TRANSFER, null, 0, null).getId();
        orderService.accept(seller, orderId, null);
        return orderId;
    }

    private void expireNow(long orderId) {
        db.update("UPDATE orders SET expires_at = now() - interval '1 hour' WHERE id = ?", orderId);
        orderService.expireDue(Instant.now());
    }

    @Test
    void paidOrderOverdueHandoverBecomesDisputedAndBookStaysHeld() {
        User seller = account("Seller");
        User buyer = account("Buyer");
        User other = account("Other");
        long sale = listing(seller.getId(), "SELL");
        long orderId = transferOrder(seller, buyer, sale);
        orderService.reportPaid(buyer, orderId);
        orderService.confirmReceived(seller, orderId);
        assertEquals("AWAITING_HANDOVER", orderStatus(orderId));

        expireNow(orderId);

        assertEquals("DISPUTED", orderStatus(orderId));
        assertEquals("IN_TRANSACTION", listingStatus(sale));
        ApiException rejected = assertThrows(ApiException.class,
                () -> orderService.create(other, sale, PaymentMethod.CASH, null, 0, null));
        assertEquals("LISTING_NOT_AVAILABLE", rejected.getCode());
    }

    @Test
    void buyerReportedPaidOverdueBecomesDisputedAndBookStaysHeld() {
        User seller = account("Seller");
        User buyer = account("Buyer");
        long sale = listing(seller.getId(), "SELL");
        long orderId = transferOrder(seller, buyer, sale);
        orderService.reportPaid(buyer, orderId);

        expireNow(orderId);

        assertEquals("DISPUTED", orderStatus(orderId));
        assertEquals("IN_TRANSACTION", listingStatus(sale));
    }

    @Test
    void unpaidOrdersOverdueExpireAndBookReopens() {
        User seller = account("Seller");
        User buyer = account("Buyer");
        // Tiền mặt chưa thu, quá hạn bàn giao: hết hạn và mở lại sách.
        long cashSale = listing(seller.getId(), "SELL");
        long cashOrder = orderService.create(buyer, cashSale, PaymentMethod.CASH, null, 0, null).getId();
        orderService.accept(seller, cashOrder, null);
        expireNow(cashOrder);
        assertEquals("EXPIRED", orderStatus(cashOrder));
        assertEquals("AVAILABLE", listingStatus(cashSale));

        // Chuyển khoản chưa trả, quá hạn thanh toán: hết hạn và mở lại sách.
        long transferSale = listing(seller.getId(), "SELL");
        long transferOrder = transferOrder(seller, buyer, transferSale);
        expireNow(transferOrder);
        assertEquals("EXPIRED", orderStatus(transferOrder));
        assertEquals("AVAILABLE", listingStatus(transferSale));
        assertTrue(db.queryForObject(
                "SELECT count(*) FROM audit_log WHERE entity_type = 'ORDER' AND entity_id = ? AND to_status = 'EXPIRED'",
                Integer.class, transferOrder) >= 1);
    }
}
