-- QA16-01 cleanup: withdraw pre-demo test listings from public display.
--
-- Why direct SQL instead of the withdraw API: the old test accounts
-- (Seller04-13, Buyer04-11, Fresh06, qa16.*) are throwaway verification
-- accounts whose passwords are not kept, so nobody can log in as their
-- owners to withdraw through POST /api/v1/me/listings/{id}/withdraw.
-- The admin hide API also refuses listings that still have open orders.
--
-- Marker rule (same idea as seed_demo.py): demo data belongs to accounts
-- matching '%.demo@hcmue.edu.vn'. Every other AVAILABLE listing is test
-- data and is moved to WITHDRAWN, the same status the owner-withdraw
-- flow uses, with an audit_log row per listing. Demo listings, completed
-- listings and order history are untouched, so seed_demo.py stays
-- idempotent. Running this script again changes nothing.
--
-- Usage:
--   docker exec -i studybooks-pg psql -U postgres -d studybooks \
--     < tools/cleanup_test_listings.sql

BEGIN;

WITH target AS (
    SELECT l.id
    FROM listings l
    JOIN users u ON u.id = l.seller_id
    WHERE l.status = 'AVAILABLE'
      AND u.email NOT LIKE '%.demo@hcmue.edu.vn'
),
updated AS (
    UPDATE listings
    SET status = 'WITHDRAWN'
    WHERE id IN (SELECT id FROM target)
    RETURNING id
)
INSERT INTO audit_log (entity_type, entity_id, from_status, to_status, actor_id, reason)
SELECT 'LISTING_WITHDRAWN',
       id,
       'AVAILABLE',
       'WITHDRAWN',
       (SELECT id FROM users WHERE email = 'admin.demo@hcmue.edu.vn'),
       'QA16-01: withdraw pre-demo test listing from public display'
FROM updated;

COMMIT;
