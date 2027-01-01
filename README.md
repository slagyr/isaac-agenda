# Isaac Agenda

Agenda records a crew member's outstanding promises outside session transcripts.
It provides tool-specific guidance, in-turn capture and local inspection. It has no
background worker, delivery mechanism or automatic model check.

Verify saved promises locally with `isaac agenda receipts <crew> <turn>`.
See the [handbook](resources/isaac/agenda/handbook.md) for operator commands,
tool policy and limitations.

## Development

Use Babashka, Clojure CLI and Java 21. Run `bb hooks:install` once per checkout.
Run `bb ci` to lint and run all specs and Gherkin examples. To exercise the JVM,
run `clojure -M:test:spec` and `clojure -M:test:features`. Tests use fictional
turns, an in-memory filesystem and temporary directories. They require no
provider credentials.
