# AIBBQ Life probe protocol

Read from the decompiled Android app `com.netknot.barbecue` 1.1.9 (arm64) and 1.2.4 (armv7). They agree except where noted. **Not yet confirmed against a real probe.**

## Connecting

1. Scan for one of these names: `aiprober`, `AIBBQ`, `AIBBQLife`, `AIBBQLife2`, `AIBBQLife4`, `AIBBQLife-A7`, `A1`, `A5`, `A7`, `A8`, `Q1`, `Q2`.
2. Connect. The app has no pairing or login step.
3. Find the service whose UUID contains `B114`.
4. Subscribe to the characteristic containing `F3F2`. Readings arrive as notifications.
5. Commands are written to the characteristic containing `F3F1`.
6. 1.2.4 only: 5 seconds after finding `F3F1`, the app sends its display unit (see below). It subscribes without waiting for this, and 1.1.9 never sends it, so it is probably not needed to get readings.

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

## Unknowns

- How temperatures below 0 °C are sent. The app treats every value as unsigned.
- Which frame types a given model sends. Type `10` only has 1 °C resolution.
