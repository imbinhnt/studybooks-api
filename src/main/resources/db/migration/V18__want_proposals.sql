-- De xuat dao chieu: nguoi co sach de xuat, nguoi tim sach duyet moi giu sach.
ALTER TABLE orders ADD COLUMN want_id BIGINT REFERENCES book_wants(id);
ALTER TABLE orders ADD COLUMN proposal BOOLEAN NOT NULL DEFAULT FALSE;
CREATE UNIQUE INDEX uq_one_open_proposal_per_want_listing
    ON orders (want_id, listing_id)
    WHERE proposal AND status IN ('REQUESTED','SUSPENDED','ACCEPTED','AWAITING_PAYMENT',
          'BUYER_REPORTED_PAID','SELLER_CONFIRMED_RECEIVED','AWAITING_HANDOVER','DISPUTED');
