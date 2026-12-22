# Decompiling scripts

Rough scripts used to read the vendor's Flutter app. They only parse files and never run app code. The app itself is not in this repo.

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
