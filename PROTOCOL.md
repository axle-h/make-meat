# AIBBQ Life probe protocol

Read from the decompiled Android app `com.netknot.barbecue` 1.1.9 (arm64) and 1.2.4 (armv7). They agree except where noted. Partly confirmed on a real `AIBBQLife` on 2026-12-22: see [Tested on a real device](#tested-on-a-real-device). The rest comes only from the apps. The app packages are not in this repo: see [how to download them](tools/decompile/README.md#getting-the-app).

## Connecting

1. Scan for one of these names: `aiprober`, `AIBBQ`, `AIBBQLife`, `AIBBQLife2`, `AIBBQLife4`, `AIBBQLife-A7`, `A1`, `A5`, `A7`, `A8`, `Q1`, `Q2`.
2. Connect. The app has no pairing or login step.
3. Find the service whose UUID contains `B114`.
4. Subscribe to the characteristic containing `F3F2`. Readings arrive as notifications.
5. Commands are written to the characteristic containing `F3F1`.
6. 1.2.4 only: 5 seconds after finding `F3F1`, the app sends its display unit (see below). It subscribes without waiting for this, and 1.1.9 never sends it, and a real `AIBBQLife` sent readings without it.

## Frames

`FF <type> <probe id, 6 bytes> <body> FD`. There is no checksum. Multi-byte numbers are big-endian and temperatures are Celsius.

| Type | Meaning | Body |
|------|---------|------|
| `01` | Charging box battery | percent |
| `02` | Probe connection | status (1 = connected) |
| `10` | Probe temperature | whole degrees, 1 byte |
| `11` | Probe battery | percent |
| `20` | Probe connection | probe index, status |
| `21` | Combined reading | index, battery percent, temperature x 100 (2 bytes), ambient in whole degrees (2 bytes) |
| `D2` | Target set on the device | target, unit (`01` or `03` = Celsius, otherwise Fahrenheit; 1.1.9 ignores the unit); the app replies with `D3` |
| `D4` | Display unit changed on the device (1.2.4 only) | `01` = Celsius, otherwise Fahrenheit |

The unit only affects display and targets. The app treats readings (`10`, `21`) as Celsius whatever the unit is, and converts them itself.

In a `21` frame, index 0 is the charging box, and only its battery value is used.

## Commands the app sends

| Frame | Meaning |
|-------|---------|
| `FF D1 <id> <target> <unit> FD` | Set target temperature, in the given unit: `01` = Celsius, `02` = Fahrenheit |
| `FF D3 <id> <unit> FD` | Set the display unit (1.2.4 only). `<id>` is the Bluetooth address of the connected device |
| `FF D3 <id> <target> 01 FD` | Acknowledge `D2` |

`tools/probe.py` sends none of these.

## Tested on a real device

One `AIBBQLife` (one probe; the box has a single LED, no display or alarm), only reading and subscribing, never writing. Three captures, the first two made with `tools/probe.py log` and the last with `tools/watch.py`, which also re-reads characteristics:

- `aibbqlife-docked.jsonl`: 40 seconds with the probe still in the box
- `aibbqlife-undocked.jsonl`: 50 seconds with the probe out and held in a hand
- `aibbqlife-hot-water.jsonl`: 6 minutes in room air, then hot water, then cooling in air

Confirmed:

- The name, the `B114` service, and the `F3F2` and `F3F1` characteristics. No pairing, login or command was needed.
- Frame types `01`, `10` and `11`. No other type arrived.
- You connect to the charging box, which relays the probe. The id in `01` frames is the box's Bluetooth address. `10` and `11` frames carry a different id, the probe's own.

Observed:

- With the probe still in the box, only `01` arrived. With it out, `10` and `11` arrived as well.
- Just after connecting, the current values arrive, each sent twice. After that, every frame carried a changed value, with gaps between temperatures of up to 36 seconds, so silence does not mean the probe is lost. While heating or cooling quickly, a temperature arrives about every 2 seconds.
- Temperature is in whole degrees (17 to 79 °C seen). There is one temperature per probe, and no ambient temperature.
- In hot water, the probe read 78 to 79 °C and a second thermometer of unknown accuracy also read 78 to 79 °C.
- Battery values are multiples of 10 and jump back and forth: the box between 80 and 90, the probe between 60 and 80 within 40 seconds. The probe had read 100 about 7 minutes earlier. Smooth them before display.
- Reading `F3F1` gave `00`, `10` or `0b`. In the hot water capture it stayed at `0b` from 8 seconds in, so it does not follow temperature. The meaning is unknown. `0b` is also the first byte of `c2f4`, which the script reads in the same loop, so it may just be leftover data from another read.

Full UUIDs:

| UUID | Properties |
|------|------------|
| `43f4b114-ca67-48e8-a46f-9a8ffeb7146a` | service |
| `bf83f3f2-399a-414d-9035-ce64ceb3ff67` | notify |
| `bf83f3f1-399a-414d-9035-ce64ceb3ff67` | read, write without response |

There is also a second service, purpose unknown: `3345c2f0-6f36-45c5-8541-92f56728d5f3`. Its characteristics replace `c2f0` with:

| Part | Properties | Value read |
|------|------------|------------|
| `c2f1` | read | 8 zero bytes |
| `c2f2` | read, write without response | `00` |
| `c2f3` | write without response | |
| `c2f4` | read, write without response | 64 bytes, below |

```
0b ee 4e 7f 4c 6d dd 8f 76 9e bf 79 8d 59 8a 52
16 17 3e a6 14 66 ed 52 01 f2 f2 52 10 15 7e 40
df b5 63 97 86 aa 09 2a fa 61 5e f2 39 d5 b3 3a
39 13 45 29 d5 6d 65 8d 89 67 a7 f6 4e f7 24 a0
```

These bytes may be unique to the device. In the hot water capture, `c2f1`, `c2f2` and `c2f4` were each read 85 times and never changed while the probe went from 17 to 79 °C and back to 22 °C, so none is a live temperature or signal reading. With mostly writable characteristics and a fixed 64-byte value, the service could be for firmware updates, authentication or factory setup, but that is a guess. The Android app never uses it.

The captures are in `tools/captures/`, one notification per line: `t` (Unix time), `uuid` and `hex`. The hot water capture also has `src`: `notify`, or `read` for characteristics that were read every few seconds. The ids are replaced: `02:00:00:00:00:01` is the box and `02:00:00:00:00:02` is the probe. Nothing else is changed.

## Models

From the names, pictures and probe counts in the app.

| Advertised name | Device | App shows ambient temperature |
|-----------------|--------|-------------------------------|
| `A1`, `A5` | Single probe | yes |
| `A7` | Wooden box, two probes | yes |
| `A8` | Wooden box, four probes | yes |
| `Q1` | Grey and red box, one probe | yes |
| `Q2` | Grey and red box, two probes | yes |
| `AIBBQLife2`, `AIBBQLife-A7` | Wooden box, two probes | no |
| `AIBBQLife4` | Wooden box, four probes | no |
| `AIBBQ`, `AIBBQLife`, `aiprober` | Shown with a generic box picture | no |

"No" means the app has no ambient display for that name. The device might still send it.

## How the app estimates remaining time

Once a second, and only from 30 °C upwards, it draws a straight line through the latest reading and the last one it rose from:

`remaining = (target - temp) * (seconds between the readings) / (temp - previous temp)`

It ignores changes of 5 seconds or less, counts down between readings, and shows 0 if the temperature drops. It does not use ambient temperature, the type of meat or carry-over cooking.

## Accuracy

We work with what the probe sends, and do not plan to open or modify it.

- Readings are whole degrees Celsius. Do not show decimals. Whether the probe rounds or truncates is unknown, so allow for up to 1 °C of error from this alone.
- The only comparison so far is the hot water one above: both read 78 to 79 °C, but the other thermometer's accuracy is unknown. No correction is applied, because there is no trusted reference to base one on.
- Changes of 1 °C are the smallest visible step, so rates and time estimates need several steps to be meaningful.

## Firmware updates

Closed: the Android app has no firmware updater. Checked on 2026-12-22 in 1.0.8, 1.1.6, 1.1.9, 1.2.1, 1.2.2 and 1.2.4.

- None of them contains the `3345c2f0` UUID, a firmware image or a known update library. The same search does find `B114` and `F3F1`.
- In 1.1.9 and 1.2.4, the app's own code has one Bluetooth write function, which only sends the commands listed above.
- The iOS app was not checked.

Do not send trial writes to `3345c2f0`: a bad one could permanently break the device, and there is no image to restore.

## Unknowns

- How temperatures below 0 °C are sent. The app treats every value as unsigned.
- Which frame types models other than `AIBBQLife` send. Type `10` only has 1 °C resolution.
- When connection frames (`02`, `20`) are sent. None arrived in the captures, but the probe was not docked or undocked during one.
- Behaviour above 79 °C.
- Whether commands work. None have been sent to a real device. Setting a target was skipped because this box has no display or alarm to show the result.
- Whether `<id>` in the `D1` target command is the probe's id or the box's.
