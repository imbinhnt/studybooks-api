package studybooks.handover.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import studybooks.order.entity.Order;

@Entity
@Table(name = "payments")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "order_id")
    private Order order;

    private String method;

    @Column(name = "amount_vnd")
    private long amountVnd;

    private String status = "RECORDED";

    @Column(name = "created_at")
    private Instant createdAt = Instant.now();

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "buyer_reported_paid_at")
    private Instant buyerReportedPaidAt;

    @Column(name = "seller_confirmed_received_at")
    private Instant sellerConfirmedReceivedAt;

    public Payment() {}

    public Payment(Order order, String method, long amountVnd) {
        this.order = order;
        this.method = method;
        this.amountVnd = amountVnd;
    }

    public Long getId() { return id; }
    public String getMethod() { return method; }
    public long getAmountVnd() { return amountVnd; }
    public String getStatus() { return status; }
    public void reportPaidByBuyer() {
        this.status = "BUYER_REPORTED_PAID";
        this.buyerReportedPaidAt = Instant.now();
    }

    public void confirmBySeller() {
        this.status = "CONFIRMED_BY_SELLER";
        this.confirmedAt = Instant.now();
        this.sellerConfirmedReceivedAt = this.confirmedAt;
    }
}
