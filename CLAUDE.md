# Open Meat

Android app for one `AIBBQLife` Bluetooth meat probe.

- `PLAN.md`: agreed plan, decisions, build environment and current status. Read it first, and update its Status section when a step is finished.
- `PROTOCOL.md`: how the probe talks, and what is confirmed on the real device.
- `tools/`: Python tools for the probe, real captures to test against, and the cooking simulation.

Rules:

- Never write to the probe. A bad write could break it permanently.
- Safety temperatures come only from the sources in `PLAN.md`. Never lower a safety floor for a preference or feedback.
- The repo is public. Replace real Bluetooth addresses in captures, as `PROTOCOL.md` describes.
