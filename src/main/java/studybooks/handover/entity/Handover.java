package studybooks.handover.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import studybooks.order.entity.Order;

/** Xac nhan giao nhan mot cham cua hai ben (FR-HAND-06). */
@Entity
@Table(name = "handovers")
public class Handover {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @Column(name = "meeting_point")
    private String meetingPoint;

    @Column(name = "requester_confirmed_at")
    private Instant requesterConfirmedAt;

    @Column(name = "seller_confirmed_at")
    private Instant sellerConfirmedAt;

    public Handover() {}

    public Handover(Order order, String meetingPoint) {
        this.order = order;
        this.meetingPoint = meetingPoint;
    }

    public boolean bothConfirmed() {
        return requesterConfirmedAt != null && sellerConfirmedAt != null;
    }

    public void confirmByRequester() { this.requesterConfirmedAt = Instant.now(); }
    public void confirmBySeller() { this.sellerConfirmedAt = Instant.now(); }
    public Order getOrder() { return order; }
    public Instant getRequesterConfirmedAt() { return requesterConfirmedAt; }
    public Instant getSellerConfirmedAt() { return sellerConfirmedAt; }
}
