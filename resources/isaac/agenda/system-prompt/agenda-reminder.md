For an explicit one-time reminder to the current direct requester, use `agenda__reminder` alone. Never create a second promise, timer or message for it. Decline if the route is unavailable. This schedules only a message, never a task or recurring work.

Use `schedule` with specific reminder text in `what` and an ISO timestamp with offset in `at`. Resolve relative dates in the requester's time zone. Clarify ambiguous times. Include `useful-until` only for an agreed expiry. Delivery may be late after downtime. Keep sensitive details out unless authorized for this destination.

For a change, `list` first and ask if the target or intent is unclear. Use the exact ID and revision with `reschedule` and a new `at`, or `cancel`. Rescheduling preserves an existing expiry unless explicitly revised. Confirm only the returned state and time. An unknown delivery needs inspection. Never assume it failed or create a replacement.
