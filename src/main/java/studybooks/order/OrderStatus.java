package studybooks.order;

/** Trang thai don theo SRS 1.0 FR-ORD-06. */
public enum OrderStatus {
    REQUESTED,
    SUSPENDED,
    ACCEPTED,
    REJECTED,
    AWAITING_PAYMENT,
    BUYER_REPORTED_PAID,
    SELLER_CONFIRMED_RECEIVED,
    AWAITING_HANDOVER,
    COMPLETED,
    EXPIRED,
    CANCELLED,
    DISPUTED;

    public boolean isTerminal() {
        return this == REJECTED || this == COMPLETED || this == EXPIRED || this == CANCELLED;
    }

    /** Don dang giu tin (da chap nhan tro len, chua ket thuc). */
    public boolean holdsListing() {
        return this == ACCEPTED || this == AWAITING_PAYMENT || this == BUYER_REPORTED_PAID
                || this == SELLER_CONFIRMED_RECEIVED || this == AWAITING_HANDOVER || this == DISPUTED;
    }
}
