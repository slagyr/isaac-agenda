# Agenda

Agenda is an optional module. An installed crew member can record an accepted
promise to the party served by the current turn. A promise can stand alone.
Saving it creates no reminder, permission, scheduled job or outgoing message.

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

The default asks the model to record accepted future work before confirming
it and to decline promises that require unavailable triggers. It asks for a
short `Tracking:` line in the final reply only after a successful receipt.
The model writes that line and can omit it or claim success by mistake.
Use the local list to verify storage. The ordinary tool follow-up carries
the result. Agenda makes no separate model call to check the reply.

## Inspect open promises

Run this command locally on the Isaac host.

```sh
isaac agenda list engineer
```

The command prints an EDN vector of open commitments for that crew member.
An empty list prints `[]`. No read tool or automatic disclosure to another
conversation is provided.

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
