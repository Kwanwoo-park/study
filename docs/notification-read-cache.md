# Notification read-state synchronization

## Notification history

- Reading sets `readStatus` and records the first `read_at` without moving the event timestamp. A row already read before migration has no read timestamp and stays in the read section. Account withdrawal still removes the member's records.
- The first request fixes the ordering at `asOf`. Alerts read after that point retain their original place for that browsing session, but show their current read state. A fresh request starts a new snapshot. The history query takes at most 31 rows across both sections, including one lookahead.
- `/api/notification/history` lists unread notifications of any age first, followed by read notifications in the selected period. Both sections use newest-first event order and respect the optional `group` filter and the `asOf` cutoff. The default is `period=DAY`; More expands through `WEEK`, `MONTH`, and `ALL`.
- Each response contains at most 30 entries. When paging or expanding the period, reuse `asOf` and pass `nextBeforeStatus`, `nextBeforeTime`, and `nextBeforeId` as `beforeStatus`, `beforeTime`, and `beforeId`. Use the returned status even if the last notification has since been read or deleted. A page with `hasMore=false` can still supply a cursor for a wider period.
- History and unread-count requests share the member's API read limit. The browser retries a history GET once when HTTP 429 includes `Retry-After: 1`. For a longer wait or a second 429, it displays the delay and keeps the same filters and cursor for a manual retry.
- `DELETE /api/notification/{id}` deletes only the authenticated member's notification and propagates a read watermark to suppress cached popups. Pending Kafka delivery skips records that have already been deleted.
- The existing load/sort APIs remain available for older clients. Notifications deleted by the previous retention job cannot be recovered by this change.

## Flow

- Individual reads, read-all, chat-room reads, and call notification closure register a read watermark in the existing DB transaction.
- Only `afterCommit` updates the current server's SSE cache and publishes the watermark to Redis channel `notification-read-events`. Rollback leaves both unchanged.
- Every application instance subscribes to this channel. Its cached notifications and connected browser tabs receive the same read scope.
- The SSE connection replays cached events from local memory. The browser handles notifications immediately and batches unread-count refreshes over 500 ms. Changes during an outstanding refresh trigger one follow-up. The history response already includes unread totals for all groups, so replayed events at or before `asOf` do not add unread cards or increment those totals again.

## Ordering and scope

The existing `updateTime` (or `registerTime` when absent) is the event revision. No new DB column is required. Keep application server clocks/time zones synchronized, as with the existing notification timestamps.

Read watermarks contain the member ID, optional notification ID or group/URL, and the read cutoff time. Bulk UPDATEs use the same cutoff. Notifications newer than the cutoff remain unread, even if delivered while a read is committing.

The cache keeps at most 100 latest notifications per member, keyed by notification ID rather than a delivery UUID. Older revisions cannot replace newer ones; READ wins over UNREAD at the same revision. Replayed READ entries do not produce popup events. Browser-side ordering/read-watermark checks also guard messages already in flight and delayed list responses.

## Lifetime and failures

Read watermarks survive the last tab disconnecting. Both cached notification revisions and watermarks have a one-hour realtime replay horizon. Events older than that horizon are not shown as new popups; they remain available in the DB-backed notification list. Periodic cleanup removes expired memory state.

Redis publish failures and zero subscribers are logged in integration event logs and retained for retry. `notification.read-state.retry-delay-ms` defaults to 30000; a retry pass handles up to 100 pending scopes and coalesces repeated reads of the same scope. Failed reads do not navigate away on the client.

This is memory-cache synchronization, not durable event storage: pending retries do not survive a process restart, and Redis Pub/Sub cannot acknowledge delivery by every individual application instance. A disconnected subscriber can miss a watermark. Local cache expiry bounds stale replay; strict cross-instance delivery through outages/restarts would require durable messaging or replaying persisted read watermarks. The source of truth remains the notification table.
