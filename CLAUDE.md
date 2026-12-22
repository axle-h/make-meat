# MAKE Meat

Repo `make-meat`, styled **MAKE Meat** with only MAKE in bold, like MAKE Movies and MAKE Money. The local folder is still `open-meat`.

Android app for one `AIBBQLife` Bluetooth meat probe.

- `PLAN.md`: agreed plan, decisions, build environment and current status. Read it first, and update its Status section when a step is finished.
- `PROTOCOL.md`: how the probe talks, and what is confirmed on the real device.
- `core/`: plain Kotlin with all the logic: decoder, safety rules, heat model, session steps, alerts, export. Test with `./gradlew :core:test`.
- `app/`: the Android app. The debug build can replay captures and simulate cooks: see `app/src/debug/kotlin/com/axh/makemeat/Variant.kt`.
- `tools/`: Python tools for the probe, real captures to test against, and the cooking simulation.

Rules:

- Never write to the probe. A bad write could break it permanently.
- Safety temperatures come only from the sources in `PLAN.md`. Never lower a safety floor for a preference or feedback.
- The repo is public. Replace real Bluetooth addresses in captures, as `PROTOCOL.md` describes.
