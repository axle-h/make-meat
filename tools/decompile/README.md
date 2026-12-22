# Decompiling scripts

Rough scripts used to read the vendor's Flutter app. They only parse files and never run app code. The app itself is not in this repo: see below.

## Getting the app

The packages go in `apk/` at the repo root, which git ignores. Never assume they are there: check, and download them if they are missing and needed. Reading `PROTOCOL.md` or using the probe does not need them.

[apkeep](https://github.com/EFForg/apkeep) 1.1.0 fetches them from APKPure, a third-party mirror that has served modified apps before. Only parse the files, never install them, and check the hashes. From the repo root:

```sh
mkdir -p apk
curl -fL -o apk/apkeep https://github.com/EFForg/apkeep/releases/download/1.1.0/apkeep-x86_64-unknown-linux-gnu
chmod +x apk/apkeep
for v in 1.1.9 1.2.4; do
  apk/apkeep -a com.netknot.barbecue@$v -d apk-pure -o 'acknowledge_dangers=true,arch=arm64-v8a' apk/
done
sha256sum apk/*.xapk
```

| Version | SHA-256 of the `.xapk` |
|---------|------------------------|
| 1.1.9 | `d7659ade3a4cd2c825cef8107eb6f6034060cbb0ab3f6e9d684714b9f3ef4454` |
| 1.2.4 | `b59700020e6a3af9dc929ee38a4aa039072706f0a2cc6c77ddeb72b80c9045c5` |

The hashes show you have the same files these notes used, not that they are the vendor's originals. 1.2.4 comes as armv7 even when arm64 is requested.

An `.xapk` is a zip of `.apk` files, which are zips too. Unpack `config.arm64_v8a.apk` from 1.1.9 into `a64/`, and `config.armeabi_v7a.apk` from 1.2.4 into `v7/`.

## Running the scripts

Paths are fixed to a temporary folder: change `S`, and the paths in the `.sh` files, before running.

| File | Purpose |
|------|---------|
| `dartsnap.py`, `dartdis.py` | Snapshot parser and disassembler for 1.1.9 (Dart 3.8.1, arm64) |
| `dartsnap7.py`, `dartdis7.py` | The same for 1.2.4 (Dart 3.11.1, armv7) |
| `run.sh`, `show.sh`, `sum7.py` | Run the 1.1.9 disassembler, and view or summarise its output |
| the rest | One-off checks and debugging |

Inputs expected under `S`:

- `a64/` and `v7/`: the unpacked arm64 1.1.9 and armv7 1.2.4 packages
- `dartsrc/` and `dartsrc311/`: `runtime/vm/class_id.h` from the Dart SDK at tags 3.8.1 and 3.11.1

The disassemblers need `capstone`, for example `uv run --no-project --with capstone python -I dartdis7.py 'AIBBQLife/'`.

A new app version usually means a new Dart version. Check its snapshot format in `runtime/vm/app_snapshot.cc`, and the snapshot offsets with `readelf -Ws libapp.so`. Keep the memory limit in the parsers: a wrong length once used 37 GB.
