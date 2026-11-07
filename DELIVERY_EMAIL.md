# Delivery-completed email

BRINGO queues one plain-text email when an order moves from OUT_FOR_DELIVERY to DELIVERED. The customer's username supplies the email address. A plain username or an address outside the supported address format still receives the existing in-app notification. Previously delivered orders are not backfilled.

## Enable email

1. For PostgreSQL, review and apply `database/delivery_email_outbox.sql` before enabling the feature. The migration role needs CREATE on the public schema. Give the application role SELECT, INSERT, and UPDATE on the new table if it does not own it. The application also needs its existing order and notification permissions. This migration has not been executed or verified against real PostgreSQL.
2. Set these environment variables for the Java process or the IntelliJ run configuration. Keep the API key out of Git and screenshots.

   - `EMAIL_USERNAME` is your full Gmail address. BRINGO also uses it as the From address.
   - `EMAIL_PASSWORD` is a Google app password for that same account. Enter it without display spaces. An app password requires 2-Step Verification and must be available for your account.

   In IntelliJ, use Run → Edit Configurations → BRINGO Local → Environment variables and keep Store as project file unchecked. BRINGO connects to `smtp.gmail.com` on port 587 with authentication and required STARTTLS.

3. Restart BRINGO. If either setting is absent or blank, BRINGO keeps in-app notifications enabled and neither queues new email nor polls the email table. Previously queued PostgreSQL emails remain pending until configured workers resume. Database-isolated Maven tests disable the real sender.

## Test one delivery

Use a dedicated customer account with an email username that your provider allows you to send to. Start BRINGO with both variables, place a new order, assign a driver, advance the order to OUT_FOR_DELIVERY, record cash after receipt, then mark the order DELIVERED. Check for the in-app notification and one message titled `Your BRINGO order #<orderId> has been delivered`. If the message does not arrive, check the email outbox for the order, Gmail Sent for the configured sender, and the recipient's spam folder.

Before renaming an existing account, check that the new username is unique after trimming and case normalization, and check all existing orders, notification recipients, pending notifications, and any foreign-key update rules. This version has no stable customer ID in the user model. Orders and inbox lookups are keyed by username. The reference schema uses a username foreign key without ON UPDATE CASCADE, so a rename can be rejected. Even if the live foreign key allows it, existing inbox entries or pending notifications can remain keyed to the old username. Use a fresh account if you only need an email smoke test. If you need to preserve history, plan and verify the rename as a separate data change, then sign out and back in.

## Retry behavior

Order persistence and email enqueue share a transaction. The existing worker sends committed emails in a separate transaction from inbox delivery. A pending database row survives restarts. Memory-mode email state lasts only for the process.

The email outbox retains one sent marker per order. A worker locks one due email row while sending with SMTP connection, read, and write timeouts. Send failures are retried with capped backoff. Gmail SMTP does not provide an idempotency key for this flow. If Gmail accepts the email but BRINGO cannot record that success, a retry can send a duplicate. Gmail acceptance does not guarantee inbox delivery.
