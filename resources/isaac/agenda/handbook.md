# Agenda

Agenda is an optional module. An installed crew member can record an accepted
promise to the party served by the current turn. A promise can stand alone.
Saving it creates no reminder, permission, scheduled job or outgoing message.

## Command output

Every `isaac agenda` command prints a plain-text summary by default. For
example, an investigation shows the finding, suggested next check and token
usage. When the list is empty, the command says so.

```sh
isaac agenda investigations engineer
isaac agenda investigations engineer --edn
isaac agenda investigations engineer --json
```

**Upgrading scripts** — Add `--edn` to commands that previously read the
default output as EDN. Use `--json` for JSON. A successful command writes
one value to stdout. Empty lists produce `[]` in either format. Statuses
such as `:queued` become strings such as `"queued"` in JSON. Diagnostics
go to stderr. Passing both flags fails before any changes are made.

The flags select output only. For example, `isaac agenda goal engineer --json < plan.edn` still reads one EDN command. Keep output private in all formats.
Structured results can include details omitted from the summary.

## One-time personal reminders

To handle “Remind me tomorrow at noon to return the keys,” add
`:agenda/reminder` to the crew member's allowed tools and enable a
dedicated destination in the installation configuration. Merge the
following example into an existing installation with a comm slot
named `phone`. Replace the number with the authorized recipient.

```clojure
{:agenda {:reminder-delivery
          {:engineer {:enabled true :comm "phone" :to "+12025550123"}}}}
```

This is a separate opt-in from goal reviews. It allows sending the
**reminder text** to that destination. Use it only on a personal
installation where the crew and channel are trusted. The operator and
anyone with access to the journal or session can read that text.
The crew determines intent and wording. The host verifies the direct
requester, current route, comm policy, time and revision. A named Lido
restriction prevents direct delivery.

- For iMessage use the exact direct email handle or international
  phone number. The slot's transport settings apply, including possible
  SMS charges. Google Chat requires an authenticated direct message
  with the matching email address. Group and forwarded turns are excluded.
- Only a matching direct conversation can schedule, list, move or cancel
  these reminders with `agenda__reminder`. The model cannot choose a
  recipient. Removing the route or changing the destination prevents
  delivery to the new address. Restoring the original route can release
  overdue reminders. Cancel unwanted reminders before disabling the route.
- Ask for clarification when the date or time zone is ambiguous. Use
  `schedule` with a single line of up to 512 characters and a future
  timestamp with an explicit offset. Optional `useful-until` must be
  later. The tool returns a saved commitment with its ID and revision.

```json
{"op":"schedule","what":"Return the keys","at":"2030-05-14T12:00:00-05:00","useful-until":"2030-05-14T15:00:00-05:00"}
```

Use `{"op":"list"}` in a later direct conversation. Pass the exact ID and
current revision with `cancel` or with `reschedule` and a new `at`.
The latter preserves expiry unless the recipient agrees to a new one.
A successful save records the commitment and clock together. Ordinary
`agenda__record` entries remain unscheduled. The local operator can
inspect open entries with `isaac agenda list engineer` and changes with
`isaac agenda history engineer <id>`. The capture receipts command
covers ordinary captures only.

The daemon checks every minute. It sends due reminders on the first
eligible check, including after downtime, and closes expired ones
without sending. Each reminder runs once, independently of the daily
goal review limit. Delivery uses no model call and executes no work.
A comm acknowledgment closes the commitment as kept. It cannot confirm
a person read it. An in-flight or uncertain delivery appears as
`:delivery :unknown`. Automatic retries and changes stop. Inspect the
comm before using the host reconciliation API described below.

## Event reminders

A direct requester can ask for a message when a specific job finishes or
when the crew verifies a goal. Start with the personal reminder setup
above. Each source is optional. An empty route offers neither source.
Enable only the events this recipient may know about.

```clojure
{:crew {:engineer {:agenda {:crew-goals true}}}
 :agenda {:reminder-delivery
          {:engineer {:enabled true :comm "phone" :to "+12025550123"
                      :jobs {"launch-42" "Preview deployment 42 finishes"}
                      :goal-events true}}}}
```

### Job completion

Give each run a unique, single-use ID. Use 1–128 ASCII letters, digits,
dots, underscores or hyphens, starting with a letter or digit. Supply a
short description of up to 160 characters safe for the direct requester.
Configure the job only once a trusted local runner can report its
completion. From that runner's completion hook on the same Isaac root,
run this command when the job actually finishes.

```sh
isaac agenda signal engineer launch-42
```

The command records a durable fact for that crew. It accepts no message,
result or destination. Repeated signals for the same run coalesce, even
after restart. A run that ended before anyone subscribed cannot be
watched retroactively. Keep the ID and description stable through delivery.
Removing the source suspends outstanding reminders. Restoring it can
release them. Never reuse the ID for another deployment.

The operator must connect that hook. Agenda does not monitor a deployment
provider. The local command trusts callers with access to the installation,
including processes with shell access. No chat tool can signal a job.
Use a trusted host and restrict shell access where assurance matters.
Completion alone says nothing about success. For example, ask for a
reminder to check the result.

### Goal verification

With `:goal-events true` and crew goals enabled, the requester can watch an
open standalone goal created from their own direct channel and handle.
The originating turn must still be available. Evidence alone, a review
date or a pause cannot trigger delivery. Agenda checks the durable
verification record even after a restart. Moving a review date does not
invalidate the watch. Cancelling the goal or changing its outcome or
completion criteria closes the outdated reminder as missed on the next
eligible check. Agree on a new reminder for a new plan.

### Asking for a reminder

First call `agenda__reminder` with `{"op":"events"}`. Pick one exact
source from the current result and clarify ambiguity. If no source
matches, explain the limitation. Do not guess an ID or time.

```json
{"op":"watch","event":"job-finished","match":"launch-42","what":"Check the preview deployment result"}
```

For `goal-verified`, also supply the goal revision from the events list.
Both accept an optional `useful-until` timestamp with an offset. Use
`list` to inspect subscriptions and `cancel` with the **reminder's** ID
and revision to withdraw one. To switch events, cancel and create a new
watch. Only timed reminders support `reschedule`.

The normal one-minute check delivers the saved text without another
model call. The same delivery, expiry and uncertainty rules apply as for
timed reminders. No signal starts work or grants permission to act.

## Enable capture

Load `:isaac.agenda` alongside its pinned Isaac Agent dependency. Earlier
Agent versions may log the action and trigger or show guidance to crews
without access. Add `:agenda/record` to the intended crew member's allowed
tools. Review broad tool grants such as `:all` before installing the module.

The model sees `agenda__record`. It takes two strings.

```json
{
  "what": "Call the chandlery about the replacement lantern",
  "when": "2030-05-14T16:00:00Z"
}
```

Include the actual action and its object. A time with a zone or a condition
such as “when the stock check finishes” records the agreed trigger as text.
Agenda checks size and rejects blank fields. It cannot judge whether the
description is sufficient or whether a future event will be observable.

The tool returns the stored ID. The same trimmed action and trigger from
the same crew, session and turn return the original receipt. Separate turns
or different wording can produce separate entries. Treat a missing receipt
as unconfirmed. Check saved entries before repeating the promise elsewhere.

## Guidance during a turn

Use the pinned Agent version or a later version that supports both
`:requires-tool` and `:log-arguments? false`. When Agenda is installed, Agent
includes [the capture guidance](system-prompt/agenda-capture.md) only on
turns offering `agenda__record`. To replace the section for one crew member,
write `config/crew/<id>/system-prompt/agenda-capture.md`. The replacement
keeps the tool requirement. Remove overrides when uninstalling Agenda, since
Agent treats unknown section names as custom guidance.

The default asks the model to wait for storage before confirming, avoid a
parallel notification and decline promises that require unavailable triggers.
It no longer asks the model to print a tracking line. A crew override may
still request one. Review existing overrides when upgrading.

## Verify a turn

On the Isaac host, use `isaac turns list --all` to find the turn ID.
Substitute the actual crew and turn ID in this example.

```sh
isaac agenda receipts engineer tide
```

The local command shows each saved ID and its turn. Add `--edn` to read
the receipts with `:status :saved`, `:turn` and `:id`. Identical retries appear
once. The output omits the action, trigger and recipient. Use
`isaac agenda list engineer` privately to check what each ID represents.

Agenda checks the saved file against the request before it returns the ID.
The local command checks saved identities and the original turn again. An
empty result means there are no matching open promises. If verification
fails, inspect local storage and the original turn before retrying. A turn
that has been removed cannot corroborate an existing promise.

Treat chat text as a claim. The host does not send receipts into shared
channels or make a second model call. A receipt confirms storage only.
It cannot establish that a reminder will fire or a message will arrive.

## Inspect open promises

Run this command locally on the Isaac host.

```sh
isaac agenda list engineer
```

The command shows each open commitment, its timing, ID and revision.
Only explicitly linked handoffs are available
through the owner tool below.

## Owner handoffs

Use a handoff when the owner asks for a checked report that may outlive
the conversation. First arrange for the host to run the specific checks,
review the report and deliver it. Then merge these settings into the crew
member's configuration, using the owner's stable contact ID.

```clojure
{:agenda {:owner-contact "cordelia"}
 :tools {:allow [:agenda/record :agenda/handoff]}}
```

Only the configured owner can use `agenda__handoff` in an authenticated
Google Chat direct message. Omitting the owner disables access. A shared
space, delegated request or matching display name is insufficient. Keep
the original turn available for verification. Handoffs expose checked work
to the owner's other authorized sessions. Their contents may appear in
transcripts and recall. Use a dedicated installation for private work.

For example, record a promise to report any shortage once supplies have
been checked. In the same turn, use the returned `agenda__record` ID
in place of `RECEIPT` in this call to `agenda__handoff`.

```json
{
  "op": "start",
  "commitment": "RECEIPT",
  "inputs": {"lot": "stores-A", "passengers": "8"},
  "checks": [
    {"criterion": "Stock", "uses": ["lot"]},
    {"criterion": "Shortage", "uses": ["lot", "passengers"]}
  ],
  "next-action": "Count meals",
  "review-at": "2030-05-14T16:00:00Z"
}
```

List checks in order. Include every input a check depends on, even through
earlier findings. Changing the passenger count leaves the stock check valid
and invalidates the shortage calculation. If starting fails, check the
original receipt. The promise can still be open.

In a later session use `{"op":"list"}` to find explicit handoffs, then
`{"op":"show","id":"GOAL"}` to see the current revision, last decision,
evidence, remaining checks, any check in flight and the saved report.
Ask which handoff the owner means if several match. To correct one input,
substitute the current ID and revision.

```json
{"op":"correct","id":"GOAL","revision":1,"input":"passengers",
 "value":"7","decision":"One passenger cancelled"}
```

Use `pause`, `resume` or `cancel` with just `op`, `id`, `revision` and
`decision` on explicit instructions. Read the latest state after a conflict.
Cancellation stops further progress. Resolve any outstanding promise
separately under [Changing a promise](#changing-a-promise).

A verified report may still be owed. Delivery stays with the original
private destination across sessions and retries. Confirm delivery only
when the promise is kept. A review date alone schedules no work.

## Private goals

A goal belongs to one crew member across sessions. It needs an outcome and
a way to check completion. It can exist without a requester or a promise.
A promise to report back can remain open after the work is verified.

Grant `:agenda/goal` separately to let a crew member create a private plan.
Check broad grants such as `:all` when upgrading. The `agenda__goal` tool
takes `outcome`, `done-when` (a list of distinct checks), `next-action`,
`wake` and `review-at` (an instant with a UTC offset). It returns only the
goal ID. Repeating the same plan in the same turn returns the same ID.
The tool cannot inspect or change existing goals. Use `:agenda/record`
separately for an actual commitment.

A wake condition names the event, person or time the crew is waiting on.
A review date says when to reconsider a stalled goal. Neither schedules a
turn. Opening a goal or adding a prerequisite grants no permission, funds
or access to another crew member's records.

### Manage crew goals

A crew member can create goals during any conversation with the
`:agenda/goal` grant. No account, Contacts entry or particular comm is
required. To also let the crew member look up and maintain those goals
across conversations, merge these settings into the crew configuration.

```clojure
{:agenda {:crew-goals true}
 :tools {:allow [:agenda/goal :agenda/manage]}}
```

The crew member can return to a goal when speaking with another person
or after the original conversation has gone away. Existing standalone
goals created through the tool work without migration. Each call checks
the current turn, session and crew. No other crew member's goals are
included.

Enable this where all conversations with the crew member can share a
single set of goals. The model can access the same plans during any
eligible turn. Guidance asks it to consider the audience and authority
before sharing information or changing a plan. This does not enforce
separation between users. Lido and Episodes can hide tool activity while
ordinary replies, transcripts and recall may still contain goal details.

An optional `:lido-owner` restriction takes precedence over `:crew-goals`.
It limits access to a named HTTP token principal in Lido and checks the
original turn for that same principal. Use a dedicated principal name,
never a token. Omitting both settings disables management. To disable it
regardless of settings, remove the management tool grant.

Ask “What goals are you working on for me?” to look up active plans. A
lookup reads the plan without starting the work. The
`agenda__manage` tool supports the following calls, one at a time.

```json
{"op":"list"}
{"op":"show","id":"GOAL"}
{"op":"revise","id":"GOAL","revision":1,"decision":"Captain approved the count","wake":"Start now"}
{"op":"evidence","id":"GOAL","revision":2,"criterion":"Boats counted","finding":"Two boats in the log"}
{"op":"verify","id":"GOAL","revision":2}
{"op":"list","closed":true}
```

- The default list shows open and paused plans. Closed lists contain
  verified and cancelled plans. Pass the returned `:next-offset` as
  `offset` for another page of up to ten. Use `show` for the full plan,
  remaining criteria, evidence and most recent decision.
- Substitute the actual ID and current revision for each change. Revise
  only agreed plan fields. Changing the outcome or criteria invalidates
  previous evidence. Use `pause`, `resume` or `cancel` with the ID,
  revision and an explicit decision. Refresh after a conflict.
- Record a finding for each exact criterion. Verification requires current
  evidence for every check. The crew member must assess the findings.
  Agenda checks coverage and freshness. Closing preserves the history.
- Use the existing handoff tool for checked reports. Plans with inputs,
  prerequisites or linked promises and plans created locally stay under
  operator control. No management command schedules work or sends a report.

### Recognize relevant goals

To help a crew member recognize work when its topic comes up, set
`:goal-awareness true` alongside `:crew-goals true` in that crew member's
`:agenda` settings. Grant `:agenda/manage` and use an Agent version that
supports turn context. Awareness is off by default and unavailable under
the named Lido restriction. It recognizes direct turns from the CLI,
ACP, Lido, Google Chat, Discord and iMessage. Background jobs and
delegated turns receive no reminder. All senders in supported channels
share this context, including people in group conversations.

Try asking about lifeboats after recording a goal to review the lifeboat
inventory. Agenda compares significant words in the current message with
open goal outcomes, allowing for common English plurals. It selects one
clear match and skips ties. A match adds the outcome and waiting condition
as reference data to this request. The provider can see this text. Nothing
is added to the saved user input or the cached system prompt. Ordinary
replies may still refer to the goal.

This lookup runs locally without a model call. It never starts work or
changes a goal. The note is limited to 512 characters. If the complete
condition will not fit, the note is omitted. Paused or closed plans,
handoffs, promises and findings are excluded. If a topic uses different
wording or there is no clear match, use `agenda__manage` to check directly.

### Review waiting goals

If you would like a check-in when a goal reaches its review date, opt in
for that crew member and choose where it may appear. For example, to use
Lido on a personal installation, merge these settings into the crew file.

```clojure
{:agenda {:crew-goals true
          :goal-awareness true
          :goal-reviews {:lido true}}}
```

Add `:cli true` inside `:goal-reviews` to include local prompt turns,
including scripted prompts. Both switches default to off. The same crew
access and management tool checks as goal awareness apply. All users of
the enabled surface share these reminders. Choose a surface where the
crew can safely bring up unrelated work.

On a normal message at or after the review instant, the earliest due
open standalone goal can appear in the request even if the user asks
about something else. A matching topic takes priority. Ties in topic
matching stay silent. The review time registered for the current revision
takes precedence over the plan's date. The note includes the full wait
condition and must fit in 512 characters. A review starts no job or timer,
sends no message and makes no extra model call. The note consumes input
tokens within the current request.

Agenda records the offer in its journal when preparing the request.
A retry of that turn can reuse it. Other turns skip that goal for the
same review instant, including after restart. An offer does not prove
that the provider received it or that the crew mentioned it. A timeout
or a failed request can leave a reminder unseen.

Run `isaac agenda reviews engineer` locally to see all due standalone
plans, including ones already offered or too long for a note. This
read-only list shows the review time and any prior offer. Use `--edn`
for the exact `:offered-at` and `:fits?` values. It works with reminders disabled. A change to the wait alone
does not reset a reminder. Agree on a new review date and revise
`:review-at` for a later check-in. Pausing or closing removes the goal
from this list.

### Send a direct review reminder

A personal installation can send a check-in to a chosen recipient without
waiting for a conversation. Delivery is off by default. Configure a route
only with permission to contact that recipient about the crew's open goals.
These messages are independent of the Lido and CLI reminder switches.

For example, the Marigold engineer already uses a comm slot named
`phone` with type `imessage`. Merge the following into the installation
configuration. Replace the example number with an authorized direct
recipient. The crew id belongs under `:review-delivery`.

```clojure
{:crew {:engineer {:agenda {:crew-goals true}}}
 :agenda {:review-delivery
          {:engineer {:enabled true
                      :comm "phone"
                      :to "+12025550123"}}}}
```

- For iMessage, use one email handle or one international number
  beginning with `+`. The slot's transport policy applies, including
  possible SMS fallback or carrier charges for phone numbers. For
  Google Chat, use one person's email address. Copy the exact handle
  from the allowlist when one is configured. Space IDs, channel IDs
  and recipient lists are unsupported.
- Use a slot assigned to that crew or one with no crew assignment.
  Its `:comm/allow-to` list still applies. Check that the installed comm
  can receive replies if you intend to respond there. A named Lido
  restriction prevents outbound reviews.
- The default message names the crew and asks about a waiting goal.
  Add `:include-outcome true` to the route only if every standalone goal
  can be named on this surface. A single-line outcome of up to 160
  characters can then appear. Wait conditions, evidence and history
  stay out of the message.
- Set `:enabled false` or remove the route to stop future checks.
  A send already dispatched may still arrive.

The daemon checks enabled crews once a minute using its shared scheduler.
No additional model turn runs. Overdue plans are eligible on the first
check after restart or activation, including overnight. The earliest
unoffered review comes first. Each crew can attempt one outbound review
in a rolling 24 hours. This limit includes uncertain sends. It does not
limit ordinary replies or Lido check-ins about other goals.

The first surface to reserve a goal's review instant wins. A prior
conversational offer suppresses direct delivery even if the user never
saw the offer. A missing comm or a denied destination leaves the review
available. Once dispatch begins, Agenda makes no automatic retry for
that instant, even on a timeout or restart.

Run `isaac agenda reviews engineer` locally to inspect due reviews.
In EDN, a `:delivery` of `:sent` means the comm accepted the message. It does
not confirm receipt by a person. An in-flight or unconfirmed attempt
shows `:unknown`. Check the destination before arranging another
review. Neither delivery nor an ambiguous reply authorizes work or
changes the plan. Agree on a different review instant to check in again.

### Reply to a review

With `:crew-goals true`, `:goal-awareness true` and `agenda__manage`
available, the crew can recognize a possible reply across conversations
and restarts. This works for new direct reminders the comm confirmed
after the upgrade. Earlier reminders have no matching receipt.

For 24 hours after confirmation, the first eligible direct message from
the configured iMessage handle or authenticated Google Chat DM can
receive a generic hint. An explicit Google Chat thread reply must match
the reminder's thread marker. Groups and forwarded turns are excluded.
A named goal that matches by topic takes precedence. An unrelated
message can use up the hint, so name the goal if the crew needs help.
Retrying the same turn preserves the link.

The hint contains no plan details. The review journal stores fingerprints
for matching the route, the plan revision, timing and a turn reference.
It omits the address and message text. During that turn the crew can use
`agenda__manage` with `{"op":"review"}` to inspect the live plan. Agenda
rechecks the destination, permissions, date and revision. A changed,
closed or expired review cannot be looked up this way.

Matching needs no extra model call, sends no message and grants no
permission. The crew still needs to establish intent and authority.

- “What were we planning?” asks for an explanation, subject to audience limits.
- “Yes” or “let’s do it” needs clarification. Agenda also blocks common
  ambiguous acknowledgments from changing goals through the management tool.
- “Check back on May 21 at noon” can change the review date alone once
  the time zone and intent are clear. The existing wait remains in force.
- “Cancel the inspection goal” can close that goal after the usual checks.

### Local operator commands

Run `isaac agenda goals engineer` on the host to see private plans, their
IDs, revisions and checks. Add `--edn` or `--json` for the full history.
To create or update one, pipe exactly
one EDN map into `isaac agenda goal engineer`. The command prints the saved
goal. For example, save this plan in a private file named `plan.edn`.

```clojure
{:op :create
 :outcome "Save the departure handoff"
 :done-when ["Stock counted" "Shortage checked"]
 :inputs {"stock" "lot A" "passengers" "8"}
 :next-action "Count meals"
 :wake "When stores open"
 :review-at "2030-05-14T16:00:00Z"}
```

```sh
isaac agenda goal engineer < plan.edn
```

New plans start at revision 1. In the examples below replace `GOAL` with
the returned ID and send each map separately.

```clojure
{:op :evidence :id "GOAL" :revision 1 :criterion "Stock counted"
 :uses ["stock"] :finding "Seven meals"}

{:op :revise :id "GOAL" :revision 1 :decision "One passenger cancelled"
 :inputs {"stock" "lot A" "passengers" "7"} :next-action "Recalculate shortage"}

{:op :evidence :id "GOAL" :revision 2 :criterion "Shortage checked"
 :uses ["stock" "passengers"] :finding "Seven meals for seven passengers"}

{:op :verify :id "GOAL" :revision 2}
```

- A revision records a decision and advances the revision number. Omitted
  fields stay unchanged. Supply the complete replacement map for `:inputs`
  or complete list for `:needs`. Use a list of goal IDs from this crew
  for prerequisites. Cycles are refused.
- Evidence names the revision checked and all inputs it used. Use `[]`
  for a plan without inputs. A late stock count still applies after a
  passenger correction. A calculation using the earlier passenger count
  stays in history and cannot satisfy the check. Changing the outcome or
  completion criteria requires fresh evidence.
- Before verification, attach an existing open promise with
  `{:op :link :id "GOAL" :revision 2 :commitment "PROMISE"}`.
  A goal may have several promises. A promise can belong to only one goal.
  Evidence and links leave the plan revision unchanged.
- Verification requires the current revision, evidence for every check
  and verified prerequisites. The operator judges the findings. Agenda
  checks their coverage and freshness. Verified goals are closed.
  Verification sends no message and changes no promise.

If a command fails, inspect the latest revision before retrying. Keep the
numbered history files under `<root>/agenda/<crew>/goals/` together and
private. They include prior decisions, superseded evidence and any source
turn references.

## Private context

A host can select a contact's open actions and triggers across sessions.
The first supported audience is an authenticated Google Chat direct message
from the contact, with a matching sender handle and beneficiary. The host
checks the running turn and original saved attribution. Display names,
delegation, shared spaces and missing identity data cannot authorize reads.

This general selection is available to host code only. The handoff tool
shows only explicit reports. The separately granted management tool maintains
standalone plans. The local operator commands retain their
existing access. Lido omits Agenda tool activity from live and replayed tool
rows. Episodes omits Agenda tool markers from newly distilled text. These
filters cannot remove promises repeated in ordinary conversation, older
recall data or the original transcript.

## Attribution and privacy

Agent supplies the crew, session and turn. Agenda requires a matching stored
turn. It uses the turn's beneficiary (`:for`) or, if absent, its sender
(`:from`). Only a contact ID or crew ID is supported. A raw handle, anonymous
CLI request or unrecognized beneficiary fails closed. The stored identity
and authentication flag describe the original turn. They grant no access to
another person or session.

Each commitment is an EDN file under
`<root>/agenda/<crew>/commitments/`. Restrict filesystem, shell and backup
access to this state. Treat local CLI output as private. Agent omits this
tool's model arguments from execution logs. The original turn, transcript
and provider may still contain the promise.

## Changing a promise

Use `isaac agenda history <crew> <id>` for the original and subsequent
revisions. Pass one EDN command such as `{:op :withdrawn :id "…" :revision 2}`
on stdin to `isaac agenda close <crew>`. Other endings are `:kept`, `:missed`
and `:expired` (only at or after the useful-until instant).

Only a trusted host may call `commitments/edit!` with `:op :revise`. Supply
the exact ID and revision plus agreed changes to `:what`, `:when`,
`:trigger-at`, `:due-at` or `:useful-until`. Pass independent host context
with `:agreement` equal to the consenting recipient, `:now`, `:zone` and
optional source `:turn`. Verify consent to the specific terms first.
Dates accept ISO instants or local times like `{:days 1 :time "16:00"}`.
Ambiguous or nonexistent times require an explicit offset. A nil date clears it.
These dates grant no scheduling authority. Protect the numbered files under
`agenda/<crew>/journal` just like original captures. Receipts attest to
the original write even after closure.

## Waking work and sending reports

The host calls `wakes/register!` with a goal or commitment ID, revision,
review instant and either `:source :clock` with `:at` or a registered
event source with a `:match` key. Register once per revision. Supply a
trusted source set in `:sources` and a UTC clock function in `:now`.
Call `signal!` from an authenticated source. Repeated signals coalesce.
On restart, clock or event, inspect `pending` for readiness, overdue work,
review and uncertainty. A goal wake only identifies work for review.

For a commitment call `send!` with an audience check `:allowed?` and
a comm callback `:send!` taking the private entry and stable deduplication
key. Resolve the current authorized route independently. A verified goal
stays closed. Return `:sent` for confirmation or `:retry` only for a
known safe retry. Everything else, including a crash after claim, requires
inspection. Once the sender has stopped, use `reconcile!` with the exact
attempt and independently confirmed outcome. No exactly-once guarantee.
Expired reminders are suppressed. No timers, comms or models start on load.

## Interests and restrictions

A trusted conversation handler can call `interests/create!` with the
subject and beneficiary ID. Use `edit!` with its ID and revision to change
the subject or pause it. Record standing restrictions with `restrict!`.
A note is advisory. A structured `:deny #{:write}` applies across interests
and requests for that exact resource scope. Only the authenticated principal
named in `:release-by` may release the rule. Use stable, namespaced IDs.

The host supplies fresh, per-crew operator policy separately, for example
`{:grants {interest-id {:enabled true :scope "beacon" :effects #{:read}}}}`.
No entry means no initiative. Derive scope and effect from the actual
operation. For requested work the host authenticates the original requester
and supplies allowed pairs in `:requested`, e.g. `#{["beacon" :read]}`.
Never pass model claims through as policy. Pausing blocks initiative.
The host still checks approval and budget before acting.

## Investigate failed jobs

Agenda can check a failure excerpt submitted by a trusted local runner.
It looks for storage, memory, timeout, dependency and test failure
messages, compares the category with up to ten prior reports for the
same crew, interest and scope, and suggests a check. These are clues.
A verified assessment leaves the underlying job unchanged. An ordinary
job completion signal never triggers this workflow.

### Authorize a source

Investigations are off by default. First create a durable interest on the
same Isaac installation as the daemon.

```sh
printf '%s\n' '{:op :create :subject "Preview jobs" :party "operator"}' |
  isaac agenda interest engineer
```

Copy the returned ID into both places marked `interest-id` below. Merge
these settings into the installation and reload the configuration.
The scope in the source map and the grant must match exactly. This
example permits only the built-in local checks. It consumes zero tokens.
Both limits must be positive even for a read-only grant.

```clojure
{:agenda {:investigations
          {:engineer {:enabled true :sources {"preview" "interest-id"}}}}
 :crew {:engineer
        {:agenda {:daily 8000
                  :grants {"interest-id" {:enabled true :scope "preview"
                                          :effects #{:read} :approval #{}
                                          :limit 2000}}}}}}
```

### Connect a failure hook

In the runner's **failure** hook, pipe a short, sanitized excerpt to
the command below. Replace `build-42` with a stable identifier for that run.
The local CLI trusts the caller to report a real failure and select the
right scope. Restrict shell and installation access accordingly.

```sh
printf '%s\n' 'Build failed. No space left on device.' |
  isaac agenda failure engineer preview build-42
isaac agenda investigations engineer
```

Use plain text of 1–4096 characters. Remove credentials and personal
information first. The private journal retains the excerpt. The operator
summary omits the input field, but a model finding can quote the input.
Keep summaries private. The runner cannot supply an executable, path,
model selection, spending allowance or destination through this command.

Agenda accepts one report per crew, scope and run ID. Identical retries
return `:duplicate` in EDN and conflicting reports are rejected. The shared
daemon scheduler takes one queued investigation per enabled crew per
minute. No model checks for new work. Each investigation gets one
goal and one account after authorization. Standard checks are read-only.
The optional sandbox storage check has a separate local approval step.
Neither flow restarts services, delegates or sends messages.

Read `isaac agenda investigations engineer` for status, findings,
token usage and the suggested next action. The command works after
a restart and while investigations are disabled. In EDN, `:state` has
one of the following values.

- `:queued` waits for the next check. Turning the source off suspends
  scheduling. Re-enabling the same settings can release queued reports.
- `:review` means the assessment is ready for operator review.
- `:blocked` records a denial, required approval, missing adapter or
  exhausted budget. Local findings survive a blocked model call.
- `:claimed` means a worker took the report. If interrupted, inspect the
  claim and account. `:unknown` means the result could not be confirmed.
  Neither state triggers an automatic retry of a side effect. Only a
  confirmed sandbox cleanup receipt can resume read-only verification.
  A fresh run ID must represent a genuine new run.
- Sandbox checks also use `:approval`, `:approved`, `:declined` and
  `:verifying`. The pending filter includes `:approval` and `:review`.
- `:acknowledged`, `:dismissed` and `:promoted` record operator decisions.
  `:promoting` indicates that the goal link needs to finish.

To pause or resume an interest use its current revision. Each update
returns the new revision. Pausing prevents new admissions and further
operations. An operation already dispatched may finish.

```sh
printf '%s\n' '{:op :pause :id "interest-id" :revision 1}' |
  isaac agenda interest engineer
printf '%s\n' '{:op :resume :id "interest-id" :revision 2}' |
  isaac agenda interest engineer
```

### Sandbox storage checks

Use a private Unix test installation and synthetic files. This workflow
is off by default. It measures the permitted directories when a trusted
runner reports a storage error such as `ENOSPC`. It makes no model calls
and never retries the failed job. A storage goal closes only when a
measurement meets the free-space requirement.

Create an interest as above. In the following example, replace both
occurrences of `interest-id`. The workspace is always
`<root>/agenda-sandbox/<crew>/<scope>/`. Create the selected directories
before reporting a failure. Keep this tree under the operator's exclusive
control. Do not use a shared tree where another process can swap paths
during a scan.

```clojure
{:agenda {:investigations
          {:engineer {:enabled true :sources {"preview" "interest-id"}}}}
 :crew {:engineer
        {:agenda {:daily 1
                  :grants {"interest-id"
                           {:enabled true :scope "preview" :limit 1
                            :effects #{:read :delete} :approval #{:delete}
                            :disk {:directories ["build" "cache"]
                                   :quota-bytes 1048576 :min-free-bytes 524288
                                   :disposable "cache/expired.tmp"}}}}}}}
```

For inspection alone, omit `:disposable` and use `:effects #{:read}`
and `:approval #{}`. Keep the grant free of an analyzer. The positive
token limits satisfy the common grant schema. Storage operations cost
zero model tokens.

Agenda sums logical file sizes and ranks the selected top-level directories.
Available space is the smaller of the volume's usable space and the unused
portion of the configured quota. This is a local accounting limit. Isaac
does not set an operating system quota. The scanner reads metadata only.
Use up to eight distinct lowercase directory names containing letters,
digits, underscores or hyphens, starting with a letter or digit. Scans
stop at 4,096 entries or eight directory levels. Missing directories,
symbolic links, multiply linked files, special files, other devices and
unsupported metadata stop the check.

The only eligible cleanup is one preconfigured regular `.tmp` file directly
inside a selected directory. A failure report cannot select a target.
Agenda proposes removal only when it could free enough space. Inspect
the proposed path, byte count, ID and expiry locally.

```sh
isaac agenda investigations engineer --pending
```

For an investigation in `:approval`, choose **one** of these commands.
Substitute its number and proposal ID. Local shell access is trusted
operator access. Keep it private. If you used `isaac --root PATH` for
inspection, use the same prefix for the decision.

```sh
isaac agenda cleanup engineer 1 decline PROPOSAL_ID
isaac agenda cleanup engineer 1 approve PROPOSAL_ID
```

- A decline leaves the file untouched and the space goal open. An
  approval is single-use and expires one hour after the proposal.
- The loaded and on-disk grants must agree before a scan or removal.
  If a scan is blocked with reason `:measurement`, check directory
  access, links and scan limits. No further removal is scheduled.
- The scheduler rechecks the original grant, interest, goal revision,
  deadline, file identity and available space before removal. If the
  file changed or removing it would no longer help, cleanup stops.
- The `:verifying` phase remeasures space on a later tick. A confirmed
  removal survives restart. If the measurement still falls short the
  goal stays open. Inspect `isaac agenda goals engineer` and
  `isaac agenda investigations engineer` for evidence.
- For `:unknown` or an interrupted claim, inspect the workspace and any
  private `.agenda-hold-*` directory under the Isaac root. Removal uses
  an atomic move there and rechecks identity before deletion. A lost
  confirmation never authorizes another removal.

### Decide what happens next

Each investigation has a stable number within its crew. List the pending
findings. For each in `:review`, choose **one** action. In this example the
operator has three separate findings.

```sh
isaac agenda investigations engineer --pending
isaac agenda review engineer 1 acknowledge
isaac agenda review engineer 2 dismiss
isaac agenda review engineer 3 promote < follow-up.edn
```

Acknowledging records that you saw a finding. Dismissing records that
you decided against further investigation. Both close the review and
preserve the assessment. Run `isaac agenda investigations engineer`
without the filter for the complete history. Add `--json` or `--edn`
to any of these commands for scripts.

Only a finding in `:review` accepts a new decision. Repeating a decision
is safe. Conflicting decisions fail. The full list shows the decision,
its time and any linked goal. An interrupted promotion can show
`:promoting`. Retry with the same plan to finish linking the reserved
goal. Keep that file until you confirm `:promoted`.

### Promote a finding to a goal

Use one EDN map in `follow-up.edn`. This example allows local reads
and reserves no model tokens.

```clojure
{:outcome "Identify the storage pressure on the preview runner"
 :done-when ["Record the quota and the space available"]
 :next-action "Inspect the quota and free space"
 :wake "Wait for read-only access to the runner"
 :review-at "2030-05-14T16:00:00Z"
 :effects #{:read}
 :limit 0}
```

Promotion creates a separate, open goal that depends on the verified
assessment. Inspect it with `isaac agenda goals engineer`. A trusted
host must supply any further checks through `budget/execute!`. Promotion
itself performs no checks, repairs, retries, delegation or delivery.

The original interest, scope and spending account remain in force.
Choose `#{:read}` with a zero limit or, for a source with an authorized
analyzer, `#{:read :model}` with a positive limit on **additional** tokens.
The latter must fit the unused source allowance and the configured daily
ceiling. Actual attempts also have to fit the remaining daily balance.
A pause, lost grant, changed source or new approval requirement can stop
work. The permission applies only to revision 1 of this follow-up goal.
Revising the plan ends that permission. The original assessment stays
verified and its evidence remains available.

### Mention pending investigations privately

Notices are off by default. In a private installation, enable the manage
tool, crew goals and goal awareness as described above. Merge the following
into the crew member's Agenda settings, choosing only trusted channels.

```clojure
{:investigation-reviews {:cli true :lido-owner "captain"}}
```

Here `:lido-owner` inside `:investigation-reviews` selects a named Lido
token principal. The separate crew-level Agenda `:lido-owner` restriction
disables shared goal awareness, including these notices. Use `:cli true`
only if local CLI conversations are private.

A direct turn can receive a short reminder to check pending investigations.
An existing goal note or due review takes priority. The reminder includes
no run IDs, excerpts or findings. Agenda groups unseen findings into one
notice, remembers the offer across restarts and skips reviewed findings.
An offer records request assembly. It does not prove that the model
mentioned it or that anyone saw it. No separate model call or outbound
message is scheduled. Decisions remain local operator commands.

### Host execution timeouts

Use a dedicated interest for host-wide `exec__run` timeouts. Create it with
`isaac agenda interest engineer` as above and substitute its ID twice.
For a crew with other grants, preserve its daily limit and merge the new grant.
Leave `"exec-timeouts"` out of `:sources` so CLI reports cannot share the route.

```clojure
{:agenda {:investigations {:engineer {:enabled true :exec-timeouts "interest-id"}}}
 :crew {:engineer
        {:agenda {:daily 1
                  :grants {"interest-id" {:enabled true :scope "exec-timeouts"
                                          :effects #{:read} :approval #{} :limit 1}}}}}}
```

On the minute check, Agenda reads at most the last 2 MiB of the active
`logs/server.log` under the Isaac root. It considers the newest complete
registry warning from the past 24 hours, including on first activation.
Checks are best effort. Rotation, high volume or a change in the exact
warning format can leave gaps. A crew admits at most one timeout per
rolling 24 hours across restarts. Pausing the interest stops the scan.

Only the timestamp and timeout limit come from the log. The warning
identifies neither the crew nor the command. Review the private finding
with `isaac agenda investigations engineer`. Verify whether the process
finished and what took effect before considering a retry. The collector
uses no model tokens, sends no notifications and never retries the command.

### Optional bounded model assessment

Adding `:analyzer "local"` and `:effects #{:read :model}` to the grant
allows one additional assessment by a trusted adapter registered under
that name. No adapter is selected by default. The ordinary chat model
is never used implicitly. Only authorize an adapter permitted to receive
the excerpt. If an effect requires approval, this automatic workflow
stops for the operator. No text in the job report constitutes approval.

A host module registers its adapter in the running Nexus, for example
with `isaac.foundation.nexus` aliased as `nexus` and a host implementation
named `assess!`.

```clojure
(nexus/register! [:isaac.agenda/analyzers "local"]
  {:limits {:input 1200 :cached 400 :output 400}
   :invoke! assess!})
```

The host must enforce those bounds, including prompt overhead and hidden
tokens. Refuse unbounded input before contacting a provider. Disable tools,
fallbacks and automatic retries. The function receives a map of
`:instructions`, `:excerpt` and `:local` plus the limits map. Treat the
excerpt as untrusted data. Return actual nonoverlapping `:input`, `:cached`
and `:output` counts and a nonblank `:finding` of at most 2048 characters.
Agenda reserves the full sum before dispatch, validates each returned
count and freezes uncertain results. An adapter must enforce provider
limits itself because checking a receipt cannot prevent overspending.

## Proactive spending

Only a trusted host admits an independent goal with `budget/open!`.
Use `discover!` for follow-up goals. Never expose account allocation to
the model. For every attempt, retry and helper call use `execute!` under
the original crew. Provide `:now` and `:policy` functions. Policy supplies
a crew-wide UTC `:daily` token limit and each interest grant supplies
`:limit`, `:effects` and an explicit `:approval` set of effects requiring
an exact request in the operator's `:approved` set.

Bind goal, revision, resource scope, effect and a stable operation ID
identifying all arguments. For `:model`, bound uncached `:input`, additional
`:cached` input and maximum `:output`. Include system text, tools, hidden
generation and all provider overhead. Reject unbounded calls. Charge their
sum up front, without refunds. The adapter must enforce these bounds,
disable hidden retries, and return inclusive `:tokens` and an optional
short `:finding`. For other operations require `:done? true`. A recorded
success blocks replay of the same effect. Pending or uncertain operations
freeze the account for operator inspection. An interrupted operation may
have happened even if its result was lost.

## Helping another crew member

Use `assignments/share!` only after the owner explicitly selects the task,
evidence snippets, helper, goal revision and handoff deadline (`:by`).
The host authenticates both parties, checks the original requester's
permission, and supplies current `:active?` and `:authorized?` functions.
Check the latter against the exact assignment on every access.
`view!` exposes only the task, snippets and deadline. Route helper calls
through `work!` with the owner's policy. Only model calls are supported.
The helper has no independent authority to act.

Use `revoke!` as the owner. Already disclosed information cannot be
recalled. Use `status` to identify missed or retired handoffs. A finding
accepted by `complete!` is private to the owner. An optional `:notify!`
callback receives only the event type and assignment ID after persistence.
Observers may miss notifications and should consult durable status.
The owner retains responsibility for verification and delivery.

## Optional capture observation

Default off. A host may call `observation/observe!` once after final reply
generation on an authenticated direct turn, before closing it. Supply the
actual crew, session, request ID, model ID, final reply, UTC instant and
zone. The checker reads the stored input and this turn's writes including
the predecessor of an amendment. Other recipients' text is withheld.

Resolve `:settings` by crew and actual model. Example settings are
`{:enabled true :provider "local" :daily 8000 :input 1800 :output 200}`.
Require current privacy and provider permission via `:permitted?`.
`:estimate` must upper-bound the whole rendered input, including overhead.
`:check!` performs one bounded call with no tools or retries and returns
`:input`, `:output` token counts and an `:issues` vector of recognized
keywords. The crew's separate observation allowance charges both maxima
before dispatch and resets at UTC midnight. Failure retains the reservation.
The private journal records counts, duration and categories. No suggestions
can edit a promise, activate a trigger or give a model access to the journal.

## Audience design review

The audience review scenarios run a synthetic policy under `spec/` only.
They do not apply controls to existing chat, summaries or search. Continue
to treat ordinary conversation and crew recall as potentially shared.
Review the access model with the operator before applying changes to
visibility, migrating legacy scenes or rebuilding indexes.

## Per-crew operator settings

In the crew member's EDN map, add an `:agenda` entry. Replace the sample
interest key with the ID returned by `interests/create!`. Use the model ID
of the turn being checked as the observer key.

```clojure
{:agenda
 {:daily 8000
  :grants {"interest-id" {:enabled true :scope "lamp" :effects #{:model :read}
                          :approval #{:read} :limit 2000}}
  :observers {"small" {:enabled true :provider "local" :daily 4000
                       :input 1900 :output 100}}}}
```

The default resolvers read the current loaded snapshot. Removing a grant
and reloading takes effect at the next check. A trusted host supplying its
own policy resolver must include these limits and permissions. It can add
explicit operation approvals from a separate authenticated source.
For failed-job investigations, the shared scheduler and a trusted
runner supply the clock and reports. Other integrations supply their
own clock, adapters, provider and audience checks.
