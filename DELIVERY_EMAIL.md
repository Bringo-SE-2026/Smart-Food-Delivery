# Delivery-completed email

BRINGO queues one plain-text email when an order moves from OUT_FOR_DELIVERY to DELIVERED. The customer's username supplies the email address. A plain username or an address outside the supported address format still receives the existing in-app notification. Previously delivered orders are not backfilled.

## Enable email

1. For PostgreSQL, review and apply `database/delivery_email_outbox.sql` before enabling the feature. The migration role needs CREATE on the public schema. Give the application role SELECT, INSERT, and UPDATE on the new table if it does not own it. The application also needs its existing order and notification permissions. This migration has not been executed or verified against real PostgreSQL.
2. Set these environment variables for the Java process or the IntelliJ run configuration. Keep the API key out of Git and screenshots.

   - `BRINGO_MAIL_API_KEY` is a Resend API key with sending access.
   - `BRINGO_MAIL_FROM` is the provider-authorized sender address, optionally with a display name such as `BRINGO <orders@example.com>`.
   - `BRINGO_MAIL_NAMESPACE` is a stable deployment identifier of 1–80 letters, digits, underscores or hyphens. Use a distinct namespace for each database or independent test installation that shares the same Resend account. Use the same value and sender across workers and restarts for that database.

3. Restart BRINGO. If any setting is absent or blank, or the namespace has an invalid format, BRINGO keeps in-app notifications enabled and neither queues new email nor polls the email table. Previously queued PostgreSQL emails remain pending until configured workers resume. Database-isolated Maven tests disable the real sender.

## Test one delivery

Use a dedicated customer account with an email username that your provider allows you to send to. Start BRINGO with the three variables, place a new order, assign a driver, advance the order to OUT_FOR_DELIVERY, record cash after receipt, then mark the order DELIVERED. Check for the in-app notification and one message titled `Your BRINGO order #<orderId> has been delivered`. Check the provider's delivery activity if the inbox message does not arrive.

Before renaming an existing account, check that the new username is unique after trimming and case normalization, and check all existing orders, notification recipients, pending notifications, and any foreign-key update rules. This version has no stable customer ID in the user model. Orders and inbox lookups are keyed by username. The reference schema uses a username foreign key without ON UPDATE CASCADE, so a rename can be rejected. Even if the live foreign key allows it, existing inbox entries or pending notifications can remain keyed to the old username. Use a fresh account if you only need an email smoke test. If you need to preserve history, plan and verify the rename as a separate data change, then sign out and back in.

## Retry behavior

Order persistence and email enqueue share a transaction. The existing worker sends committed emails in a separate transaction from inbox delivery. A pending database row survives restarts. Memory-mode email state lasts only for the process.

The email outbox retains one sent marker per order. A worker locks one due email row while sending with a bounded HTTP timeout and retries provider failures with capped backoff. The worker sends the same payload with the same provider idempotency key on retry. Resend's window is 24 hours. If a send is accepted but the application cannot record it, a retry after that window can send a duplicate. Keep the sender and namespace stable while rows are pending. Acceptance by the provider does not guarantee inbox delivery.
