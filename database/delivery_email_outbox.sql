-- Apply once before enabling delivery email. Existing orders are not backfilled.
BEGIN;

CREATE TABLE public.delivery_email_outbox (
    order_id INTEGER PRIMARY KEY CHECK (order_id > 0),
    recipient TEXT NOT NULL,
    subject TEXT NOT NULL,
    body TEXT NOT NULL,
    available_at TIMESTAMPTZ NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 30),
    sent_at TIMESTAMPTZ
);

CREATE INDEX delivery_email_outbox_due_idx
    ON public.delivery_email_outbox (available_at, order_id) WHERE sent_at IS NULL;

COMMIT;
