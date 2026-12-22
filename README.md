# MAKE Meat

An Android app for the `AIBBQLife` Bluetooth meat probe. It shows the temperature, estimates when to take the meat out, follows it while it rests, and says when it has been measured as safe.

It has no account, server or internet permission, and it never sends a command to the probe.

- [PLAN.md](PLAN.md): what it does and why, how to build it, and what is not tested yet
- [PROTOCOL.md](PROTOCOL.md): how the probe talks
- `tools/`: Python tools for the probe

```sh
./gradlew :core:test :app:assembleDebug
```

The debug build can simulate a cook without a probe, from its menu. Do not rely on this app alone to decide whether food is safe.
