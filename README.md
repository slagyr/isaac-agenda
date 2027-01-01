# Isaac Agenda

Agenda tracks a crew member's private goals and outstanding promises across sessions.
It provides tool-specific guidance, in-turn capture and local inspection.
Host APIs support wake events, delivery reconciliation, bounded initiative,
helper assignments and optional capture checks. The host supplies the scheduler,
comm and model adapters. None starts automatically.

Inspect plans with `isaac agenda goals <crew>`. See [private goals](resources/isaac/agenda/handbook.md#private-goals)
for a worked correction and verification example.
Verify saved promises locally with `isaac agenda receipts <crew> <turn>`.
See the [handbook](resources/isaac/agenda/handbook.md) for operator commands,
tool policy and limitations.

## Development

Use Babashka, Clojure CLI and Java 21. Run `bb hooks:install` once per checkout.
Run `bb ci` to lint and run all specs and Gherkin examples. To exercise the JVM,
run `clojure -M:test:spec` and `clojure -M:test:features`. Tests use fictional
turns, an in-memory filesystem and temporary directories. They require no
provider credentials.
