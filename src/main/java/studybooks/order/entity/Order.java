package studybooks.order.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import studybooks.auth.User;
import studybooks.listing.Listing;
import studybooks.order.OrderStatus;
import studybooks.order.PaymentMethod;

@Entity
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "listing_id", nullable = false)
    private Listing listing;

    @ManyToOne
    @JoinColumn(name = "buyer_id", nullable = false)
    private User buyer;

    @ManyToOne
    @JoinColumn(name = "seller_id", nullable = false)
    private User seller;

    @ManyToOne
    @JoinColumn(name = "offered_listing_id")
    private Listing offeredListing;

    /** So tien dong bang tai thoi diem chap nhan (FR-ORD-03); truoc chap nhan la gia tai luc gui yeu cau. */
    @Column(name = "price_vnd", nullable = false)
    private long priceVnd;

    @Column(name = "top_up_vnd", nullable = false)
    private long topUpVnd;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method")
    private PaymentMethod paymentMethod;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status = OrderStatus.REQUESTED;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "reserved_until")
    private Instant reservedUntil;

    @Column(name = "handover_point")
    private String handoverPoint;

    @Column(name = "cancel_reason")
    private String cancelReason;

    @Column(name = "idempotency_key")
    private String idempotencyKey;

    @Column(name = "want_id")
    private Long wantId;

    @Column(nullable = false)
    private boolean proposal;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public Order() {}

    public Order(Listing listing, User buyer, long priceVnd, Instant expiresAt, String idempotencyKey) {
        this.listing = listing;
        this.buyer = buyer;
        this.seller = listing.getSeller();
        this.priceVnd = priceVnd;
        this.expiresAt = expiresAt;
        this.reservedUntil = expiresAt;
        this.idempotencyKey = idempotencyKey;
    }

    public Long getId() { return id; }
    public Listing getListing() { return listing; }
    public User getBuyer() { return buyer; }
    public User getSeller() { return seller; }
    public Listing getOfferedListing() { return offeredListing; }
    public void setOfferedListing(Listing offeredListing) { this.offeredListing = offeredListing; }
    public long getPriceVnd() { return priceVnd; }
    public void setPriceVnd(long priceVnd) { this.priceVnd = priceVnd; }
    public long getTopUpVnd() { return topUpVnd; }
    public void setTopUpVnd(long topUpVnd) { this.topUpVnd = topUpVnd; }
    public PaymentMethod getPaymentMethod() { return paymentMethod; }
    public void setPaymentMethod(PaymentMethod paymentMethod) { this.paymentMethod = paymentMethod; }
    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus status) { this.status = status; this.updatedAt = Instant.now(); }
    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; this.reservedUntil = expiresAt; }
    public Instant getReservedUntil() { return reservedUntil; }
    public String getHandoverPoint() { return handoverPoint; }
    public void setHandoverPoint(String handoverPoint) { this.handoverPoint = handoverPoint; }
    public String getCancelReason() { return cancelReason; }
    public void setCancelReason(String cancelReason) { this.cancelReason = cancelReason; }
    public Instant getCreatedAt() { return createdAt; }
    public boolean isOpen() { return !status.isTerminal(); }

    public Long getWantId() { return wantId; }
    public void setWantId(Long wantId) { this.wantId = wantId; }
    public boolean isProposal() { return proposal; }
    public void setProposal(boolean proposal) { this.proposal = proposal; }
}
