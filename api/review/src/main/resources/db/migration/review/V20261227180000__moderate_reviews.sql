-- An admin publishes a review, or does not with a reason, and can take a published one down (#161).

-- Nobody could decide about a review before this. One that a test or a laptop published or rejected by hand has no
-- admin and no reason, so it waits again, before the rules below hold.
UPDATE review.reviews SET status = 'PENDING', published_at = NULL WHERE status <> 'PENDING';

ALTER TABLE review.reviews
    -- One more with each change of the words by the shopper. An admin's decision names the revision that they read.
    ADD COLUMN revision         integer     NOT NULL DEFAULT 1 CONSTRAINT reviews_revision_from_one CHECK (revision >= 1),
    -- Why an admin did not publish it, exactly while it is not published. Only these four, all about the words: few
    -- stars or a complaint are never a reason.
    ADD COLUMN rejection_reason text
               CONSTRAINT reviews_reason_known
               CHECK (rejection_reason IN ('ABUSIVE', 'PERSONAL_DETAILS', 'NOT_ABOUT_THE_PRODUCT', 'ADVERTISING')),
    -- When an admin last decided about it, and which one. Neither while it waits.
    ADD COLUMN decided_at       timestamptz,
    ADD COLUMN decided_by       uuid,
    ADD CONSTRAINT reviews_reason_when CHECK ((status = 'REJECTED') = (rejection_reason IS NOT NULL)),
    ADD CONSTRAINT reviews_decided_when CHECK ((status = 'PENDING') = (decided_at IS NULL)),
    ADD CONSTRAINT reviews_decided_by_whom CHECK ((decided_at IS NULL) = (decided_by IS NULL));

-- The queue, the one that waited longest first, its count, and the lists of the other statuses.
CREATE INDEX reviews_queue_idx ON review.reviews (status, changed_at, id);
