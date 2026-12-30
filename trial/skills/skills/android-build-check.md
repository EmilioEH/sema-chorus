# Android build check

Verify Android changes with repeatable Gradle compile and unit-test loops, clean import hygiene, and memory-safe runner flags before trusting a build.

## Code
- Remove exact duplicate `import` lines in `.kt` and `.java` files after every write or edit while keeping comments and raw strings intact.
- Snapshot the last compiling workspace and revert automatically when a new edit fails to compile.
- Run `:app:testDebugUnitTest` with capped heap flags (`-Xmx2048m` Gradle, `-Xmx1024m` Kotlin daemon, `--max-workers=2`) and stop daemons around long driver sessions.
- Trim compiler error output to deduplicated unique lines (max 6) with absolute paths and overload-candidate spam stripped.

## Facts
- Cudo's `gradle.properties` asks for `org.gradle.jvmargs=-Xmx4g`, which risks OOM on a 16 GB CI runner running `llama-server` alongside Gradle (`EmilioEH/cudo` `gradle.properties`, checked 2026-12-30).
- In the first `cudo-map-pill` timing run (`52532149875`), duplicate imports caused repeated compile failures and exhausted the 20,000-token write budget (`docs/HANDOFF.md`, 2026-12-29).
- The coding model's self-review raised 11 wrong complaints out of 12 in Round 1A (`app/README.md`, 2026-12-30).

## Judgment
- Decide which existing test failures represent regressions from the current edit versus unrelated pre-existing issues.
- Write a brief plain-language summary of what broke, why it happened, and the next concrete fix to attempt.
- Choose whether a visual issue needs a screenshot check or a real-device test beyond unit tests.
