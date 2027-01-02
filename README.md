# Isaac Agenda

Agenda tracks a crew member's private goals and outstanding promises across sessions.
It provides tool-specific guidance, in-turn capture and local inspection.
Host APIs support wake events, delivery reconciliation, bounded initiative,
helper assignments and optional capture checks. The host supplies the scheduler,
comm and model adapters. None starts automatically.

Agenda commands print human-readable summaries by default. **Scripts that
parse EDN must now add `--edn`.** Use `--json` for JSON. See
[command output](resources/isaac/agenda/handbook.md#command-output) for examples.

Inspect plans with `isaac agenda goals <crew>`. See [private goals](resources/isaac/agenda/handbook.md#private-goals)
for a worked correction and verification example. To manage standalone goals
across conversations, review the [crew settings and visibility limits](resources/isaac/agenda/handbook.md#manage-crew-goals).
Verify saved promises locally with `isaac agenda receipts <crew> <turn>`.
See the [handbook](resources/isaac/agenda/handbook.md) for operator commands,
tool policy and limitations.

Enable [goal awareness](resources/isaac/agenda/handbook.md#recognize-relevant-goals)
for a brief reminder when a conversation mentions an open goal.
[Review reminders](resources/isaac/agenda/handbook.md#review-waiting-goals)
can also bring up a due plan on the next eligible turn. Inspect outstanding
reviews locally with `isaac agenda reviews <crew>`.

To initiate a check-in without a conversation, configure a
[direct review reminder](resources/isaac/agenda/handbook.md#send-a-direct-review-reminder).
Outbound reminders are off by default. With goal awareness enabled, the crew
can [recognize a direct reply](resources/isaac/agenda/handbook.md#reply-to-a-review)
for 24 hours after a confirmed reminder.

[One-time personal reminders](resources/isaac/agenda/handbook.md#one-time-personal-reminders)
have a separate opt-in. A direct requester can schedule, list, move or
cancel reminders. The daemon delivers the requested text without a model call.

[Event reminders](resources/isaac/agenda/handbook.md#event-reminders) can
also wait for verification of the requester's goal or a one-shot job signal
from a trusted local runner. Each source needs explicit configuration.

[Failed-job investigations](resources/isaac/agenda/handbook.md#investigate-failed-jobs)
are off by default. A trusted local runner can submit an excerpt for
read-only checks and an optional bounded assessment. Inspect findings
with `isaac agenda investigations <crew>`. A separate [host timeout check](resources/isaac/agenda/handbook.md#host-execution-timeouts)
can record one execution timeout per rolling day without sending messages
or calling a model.

Use `isaac agenda investigations <crew> --pending` to list findings
awaiting a decision. Operators can [acknowledge, dismiss or promote a finding](resources/isaac/agenda/handbook.md#decide-what-happens-next).
A promoted goal shares the assessment's spending account. A [private
conversation notice](resources/isaac/agenda/handbook.md#mention-pending-investigations-privately)
can remind the operator without exposing findings.

In a private test installation, [sandbox storage checks](resources/isaac/agenda/handbook.md#sandbox-storage-checks)
can rank directory usage after a reported storage failure. Removing one
configured temporary file requires explicit approval. A later measurement
verifies the available space.

## Connecting the host

[Owner handoffs](resources/isaac/agenda/handbook.md#owner-handoffs) require
an authorized host. The following calls use `isaac.agenda.progress` as
`progress` and `isaac.foundation.nexus` as `nexus`. Run them in the
installation's configured Nexus context.

```clojure
;; Register a short callback to queue committed changes.
(nexus/register! [:isaac.agenda/on-change]
  (fn [{:keys [crew id]}] (enqueue! crew id)))

;; Recover outstanding IDs on startup for each enabled crew member.
(doseq [id (progress/outstanding crew)] (enqueue! crew id))

;; On a queued event or an authorized retry
(progress/advance! crew id host)

;; On a private worker result
(progress/complete! crew id ticket finding host)
```

The host supplies `enqueue!` and the following functions in `host`.
Notifications may repeat or be missed. Inspect outstanding work on recovery.
No timer, worker, model call or comm starts when the module loads.

- `(:now host)` returns an ISO instant string when called.
- `:allowed?` must return true only for a currently authorized route
  with the original `:contact`, `:handle` and direct `:space`. Enforce
  action permissions and cost limits in the adapters as well.
- `:check!` receives a map with the goal ID, revision, ticket, criterion,
  input names under `:uses`, selected inputs and relevant evidence.
  Validate dependencies and dispatch only approved read-only operations.
  Treat model text as data. Return a finding string or `:pending`.
  Save the ticket privately for asynchronous completion. A repeated advance
  returns the existing ticket while its inputs remain current. If dispatch
  was interrupted, reconcile that ticket with the worker before continuing.
- `:review!` receives the goal ID, revision, outcome, inputs, completion
  criteria and evidence. Validate the findings and return the final report
  string or throw. A concurrent change invalidates the review.
- `:send!` takes the original route, saved report and stable delivery key.
  Deduplicate by key where supported. Return `:sent` on confirmation,
  `:retry` only for a confirmed non-send, or `:unknown` when uncertain.
  Reconcile ambiguous attempts with `isaac.agenda.wakes/reconcile!` and
  provider evidence before retrying. Delivery retries reuse the saved report.

See [the simulated adapters](spec/isaac/agenda/progress_fixture.clj) and
[restart and retry specs](spec/isaac/agenda/progress_spec.clj) for examples.

## Development

Use Babashka, Clojure CLI and Java 21. Run `bb hooks:install` once per checkout.
Run `bb ci` to lint and run all specs and Gherkin examples. To exercise the JVM,
run `clojure -M:test:spec` and `clojure -M:test:features`. Tests use fictional
turns, an in-memory filesystem and temporary directories. They require no
provider credentials.
