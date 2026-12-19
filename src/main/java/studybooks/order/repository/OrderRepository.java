package studybooks.order.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import studybooks.auth.User;
import studybooks.listing.Listing;
import studybooks.order.OrderStatus;
import studybooks.order.entity.Order;

public interface OrderRepository extends JpaRepository<Order, Long> {

    Optional<Order> findByBuyerAndIdempotencyKey(User buyer, String idempotencyKey);

    List<Order> findByBuyerOrderByCreatedAtDesc(User buyer);

    List<Order> findBySellerOrderByCreatedAtDesc(User seller);

    boolean existsByBuyerAndListingAndStatusIn(User buyer, Listing listing, List<OrderStatus> statuses);

    List<Order> findByListingAndStatusIn(Listing listing, List<OrderStatus> statuses);

    List<Order> findByStatusInAndExpiresAtBefore(List<OrderStatus> statuses, Instant now);

    /** Tu choi cac yeu cau dang cho khac tren cung mot tin khi mot yeu cau duoc chap nhan (FR-ORD-06 REJECTED). */
    @Modifying
    @Query("UPDATE Order o SET o.status = studybooks.order.OrderStatus.REJECTED WHERE o.listing.id = :listingId AND o.id <> :excludeId AND o.status = studybooks.order.OrderStatus.REQUESTED")
    int rejectOtherRequests(@Param("listingId") Long listingId, @Param("excludeId") Long excludeId);

    /** Tam treo cac yeu cau dang cho tren tin dem doi (FR-ORD-05). */
    @Modifying
    @Query("UPDATE Order o SET o.status = studybooks.order.OrderStatus.SUSPENDED WHERE o.listing.id = :listingId AND o.id <> :excludeId AND o.status = studybooks.order.OrderStatus.REQUESTED")
    int suspendRequestsOnListing(@Param("listingId") Long listingId, @Param("excludeId") Long excludeId);

    @Modifying
    @Query("UPDATE Order o SET o.status = studybooks.order.OrderStatus.REQUESTED, o.expiresAt = :newExpiry WHERE o.listing.id = :listingId AND o.status = studybooks.order.OrderStatus.SUSPENDED")
    int unsuspendRequestsOnListing(@Param("listingId") Long listingId, @Param("newExpiry") Instant newExpiry);

    /** Hoan tat nguyen tu: chi don dang AWAITING_HANDOVER moi sang COMPLETED, dung mot lan. */
    @Modifying
    @Query("UPDATE Order o SET o.status = studybooks.order.OrderStatus.COMPLETED WHERE o.id = :id AND o.status = studybooks.order.OrderStatus.AWAITING_HANDOVER")
    int completeOrder(@Param("id") Long id);
}
