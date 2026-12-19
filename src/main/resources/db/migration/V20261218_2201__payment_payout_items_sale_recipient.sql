-- Allow one consignment sale (ONLINE) to produce both a SELLER payout item (seller share)
-- and a FILM_LAB payout item (lab consignment fee), while still enforcing idempotency per
-- (consignment_sale_id, recipient_type) (UC64, BR-54).

ALTER TABLE payout_items
    ADD COLUMN recipient_type varchar(20);

UPDATE payout_items pi
SET recipient_type = p.recipient_type
FROM payouts p
WHERE p.id = pi.payout_id;

ALTER TABLE payout_items
    ALTER COLUMN recipient_type SET NOT NULL;

ALTER TABLE payout_items
    ADD CONSTRAINT ck_payout_items_recipient_type CHECK (recipient_type IN ('FILM_LAB', 'SELLER'));

DROP INDEX uq_payout_items_sale;

CREATE UNIQUE INDEX uq_payout_items_sale_recipient
    ON payout_items (consignment_sale_id, recipient_type)
    WHERE consignment_sale_id IS NOT NULL;
