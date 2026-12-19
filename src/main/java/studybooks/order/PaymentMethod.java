package studybooks.order;

/** Phuong thuc thanh toan ghi nhan theo SRS D3/D3b. EWALLET di cung nhanh chuyen khoan. */
public enum PaymentMethod {
    CASH,
    BANK_TRANSFER,
    EWALLET;

    public boolean requiresTwoPartyConfirmation() {
        return this == BANK_TRANSFER || this == EWALLET;
    }
}
