# MAKE Meat: Android app plan

A personal app for one `AIBBQLife` probe and a Pixel 10 Pro, with alerts and live progress on a Pixel Watch 4. It reads the probe, runs a cooking session from oven to table, estimates when to take the meat out, and records everything so the estimates can improve. The probe protocol is in [PROTOCOL.md](PROTOCOL.md).

Out of scope: other probe models, the box's target and display commands, accounts, servers, and a separate watch app (unless live progress needs one, see [Alerts](#alerts-on-phone-and-watch)). The app never writes a command to the probe.

## What the probe limits

- One temperature, in whole °C. No oven or room temperature, so we ask for the oven setting.
- The probe is silent when nothing changes (36 seconds seen), so silence alone is not a lost probe.
- Battery values jump by 10 to 20 points.
- Untested: above 79 °C, below 0 °C, Bluetooth range through a closed oven door, and several hours of use.

## Screens

| Screen | Content |
|--------|---------|
| Home | Large live temperature, connection state, probe and box battery, "Start cooking", past cooks |
| New cook | Meat and cut, weight, doneness, oven temperature and type, optional notes (bone-in, stuffed, from the fridge) |
| Cooking | Temperature, stage, time estimate as a range, curve with target and safe lines, one large button for the next step |
| Safe temperatures | Searchable list with hold times and sources; works offline |
| Past cook | Full curve with events, predicted against actual, feedback, share |

Material 3 with the phone's dynamic colours, light and dark. The live number is readable across a kitchen. No decimals, because the probe has none.

Battery: median of the last 5 minutes, rounded to 10. Low battery warns once, before a cook if possible.

## Safe temperatures

Default rule, from the UK [Food Standards Agency](https://www.gov.uk/government/publications/cooking-your-food/cooking-your-food): the middle reaches one of these.

| 60 °C | 65 °C | 70 °C | 75 °C | 80 °C |
|-------|-------|-------|-------|-------|
| 45 min | 10 min | 2 min | 30 s | 6 s |

The US [chart](https://www.foodsafety.gov/food-safety-charts/safe-minimum-internal-temperatures) (reviewed 2024-11-21) is shown beside it:

| Food | US minimum |
|------|-----------|
| Beef, lamb, veal, pork, raw ham: whole cuts | 63 °C, then 3 min rest |
| Beef, lamb, veal, pork: minced, sausages | 71 °C |
| All poultry | 74 °C |
| Rabbit, venison | 71 °C |
| Fish | 63 °C |
| Cooked ham, reheated | 74 °C (60 °C if packed in a USDA-inspected plant) |

How the app applies them:

- **Must be cooked through** (poultry, pork, mince, burgers, sausages, rolled or stuffed joints, offal): the FSA rule is a hard floor. A preference can raise it, never lower it.
- **May be pink** (whole cuts of beef and lamb): the FSA allows this if the outside is seared. Doneness sets the target, and the app says when it is below the US minimum.
- **Hold time** adds up the time spent at each temperature between the FSA points, in the oven and while resting. Readings are lowered by 1 °C first, because the probe may round up. Nothing below 60 °C counts.
- "Safe" is shown only when measured. A prediction never marks meat as safe.

Doneness temperatures (rare, medium and so on) are cooking convention, not safety advice. They need a source before they are entered, and are stored apart from the safety rules.

## Cooking session

```
Setup -> Heating -> Take out -> Resting -> Ready -> Finished
                        ^          |
                        +- Back in the oven
```

1. **Heating.** Shows a range such as "50 to 70 min left", or "still learning" until there is enough of a curve.
2. **Take out.** Alert when the predicted resting peak reaches the target and, for cooked-through meat, the hold time is expected to complete.
3. **Resting.** The user taps "It's out". Follow the climb and re-predict the peak from the real resting curve.
4. **Too shallow.** If the predicted peak misses the target, or the temperature levels off or falls short of it, alert: "Put it back for about 12 min". Then repeat from Heating. The missed prediction corrects the next one within the same cook.
5. **Ready.** Target reached and, where required, the hold time measured. Also alert if meat meant to be pink is about to overshoot.

The app suggests a step when the curve shows it, such as a door opening or meat taken out without a tap. The user confirms. Every step can be undone.

## Estimating

The vendor app draws a straight line through two readings. We fit a heat-flow model instead: a round piece of meat warming from the outside in. It has three unknowns: how fast this piece conducts, how well the oven heats it, and the effective oven temperature. Weight, cut and past cooks give starting values, and the live curve corrects them. The same model, with the oven swapped for the room, predicts resting.

A quick test on 24 simulated cooks (25 to 344 minutes), rounded to whole degrees (`tools/simulate_cooks.py`):

| Through the cook | Model error, median | Model error, worst 10% | Straight line, median |
|------------------|--------------------|-------------------------|-----------------------|
| 50% | 9 min | over 36 min | 131 min |
| 70% | 6 min | over 15 min | 44 min |
| 85% | 6 min | over 18 min | 33 min |

What it does and does not show:

- The model is worth using, and a straight line is not.
- These errors are optimistic, because the simulated meat follows nearly the same physics as the model.
- **Pure heat flow overstates carry-over.** The simulation gave a median rise of 24 °C while resting. Published cooking guides report about 3 to 14 °C ([overview](https://en.wikipedia.org/wiki/Carryover_cooking)). Used as is, it would say "take it out" far too early. A likely reason is that evaporation keeps real meat surfaces cooler.

So the app will:

- Model the surface as limited by evaporation, and test again before any screen uses it.
- Start with a small carry-over allowance, capped at 5 °C, until real cooks support more.
- For cooked-through meat, prefer taking it out late over early.
- Show a range, widened by how wrong past predictions were.

Learning is simple at first: after each cook, refit the model on the full curve and update the starting values for that meat and cut. Feedback such as "asked for rare, got medium" shifts that doneness target, never a safety floor.

## Alerts on phone and watch

The watch shows copies of phone notifications, with one catch: Android [does not copy ongoing notifications to the watch](https://developer.android.com/training/wearables/notifications/bridger), and a long-running cook needs one. So there are two kinds:

| Kind | Purpose | Watch |
|------|---------|-------|
| Ongoing Live Update | Temperature, stage and time left on the lock screen | [Can be copied](https://developer.android.com/training/wearables/notifications/live-updates) on Wear OS 7 or later |
| Alerts | Take out, put back, ready, overshooting, probe lost, low battery | Copied automatically |

Live progress on the watch is wanted. Wear OS 7 has been [rolling out to the Pixel Watch 4](https://www.engadget.com/2195052/wear-os-7-comes-to-pixel-watches/) since June 2026, but Google's documentation says copying Live Updates is not guaranteed. We assume it works and build on it. If it turns out not to, add a small watch app that shows the same progress. Avoid `MetricStyle`, which loses its numbers on the watch, and update only when something visible changes, because frequent updates may be hidden to save battery.

Alerts put the action first ("Take the turkey out"), stay short, and have a button such as "It's out" that works from the watch. An unanswered take-out or put-back alert repeats.

Probe lost: alert after 2 minutes disconnected during a cook. Keep reconnecting, and mark the gap rather than drawing through it.

## What we record

The raw log is the source of truth, and everything else can be recalculated from it.

- **Setup:** meat, cut, weight, doneness, target, oven setting and type, notes
- **Every notification from the probe:** raw bytes, wall clock and monotonic time, including repeats
- **Connection:** connects, drops, signal strength
- **Every step:** in, out, back in, ready, finished, undo, and whether tapped or detected
- **Every prediction:** when, inputs, model version, result and range
- **Every alert:** when sent and when answered
- **Safety rules and app version** used for that cook
- **Feedback:** doneness achieved, quality, free text, photos later if wanted

Sharing uses the phone's share sheet with one `.zip`: `session.json` (versioned format), `readings.jsonl` (same style as `tools/captures/`) and a `readings.csv` for spreadsheets. The probe's Bluetooth ids are replaced, as in the existing captures. A test rebuilds a session from its export and must get the same result. The app can also share all cooks at once, which is the backup.

## Technical choices

| Area | Choice |
|------|--------|
| Language, UI | Kotlin, Jetpack Compose, Material 3 |
| Android | Target 37 (Android 17), compile 37.2, minimum 36 |
| Build | Gradle 9.9.4, Android Gradle Plugin 9.5.3, Kotlin 2.5.0 |
| Storage | Room 2.8.5, written as each reading arrives |
| Bluetooth | Android's own API, in a `connectedDevice` foreground service that lasts the whole cook |
| Permissions | Nearby devices and notifications. No internet, no location |

Two modules: `core` is plain Kotlin (decoder, safety rules, model, session steps, export) and can be tested without a phone. `app` is Android. A replay source plays a capture as if it were the probe, at any speed, for tests and for building screens without cooking.

Restarting the phone or the app mid-cook must resume the session.

## Order of work

Each step ends with something that can be tried. Build and test every step on the emulator with replayed captures and simulated cooks. Checks that need the phone, watch or real probe do not hold up the next step: list them under [Status](#status) as not yet checked, and fix what fails later.

1. **Live reading.** Project, decoder tested on the existing captures, connect, temperature and battery. Built on the emulator with replayed captures. *Check: matches `tools/probe.py` on the real probe, using the phone.*
2. **Recording and sharing.** Service, database, start and stop, curve, export. The service's notification is a Live Update from the start. *Check: a 3 hour run with the screen off has no unexplained gaps, and live progress shows on the watch.*
3. **Real data.** Use step 2 for ordinary cooks while the rest is built. This tests the model on something real, and oven range early.
4. **Safe temperatures.** Data, hold time, the reference screen. *Check: tests for every row and every floor.*
5. **Sessions and alerts.** All stages, doneness, phone and watch, using measured temperatures only. *Check: every alert arrives on the watch and its button works.*
6. **Estimates.** Evaporation-limited model, take-out and put-back advice. *Check: replayed on every recorded cook, not only simulations.*
7. **Feedback and learning.** Ratings, updated starting values, predicted against actual.
8. **Polish.** Large text, dark theme, empty and error states, icon.

## Toolchain

Checked on 2026-12-22 by building a small app with Compose, Room and serialization.

Already present: Android Studio and its bundled Java 25, SDK 37.0, `adb`, the emulator. Added: command-line tools, SDK 37.2, build tools 37.0.0, an Android 37.2 emulator image, and a virtual Pixel 10 Pro called `openmeat_pixel`.

```sh
export ANDROID_HOME=~/Android/Sdk
export JAVA_HOME=~/.local/share/JetBrains/Toolbox/apps/android-studio/jbr
$ANDROID_HOME/emulator/emulator -avd openmeat_pixel -no-window -no-audio -no-snapshot -gpu host
```

`adb` is in `$ANDROID_HOME/platform-tools`; none of these are on the `PATH`. There is no system Gradle: create the wrapper with the copy under `~/.gradle/wrapper/dists/`, then use `./gradlew`. Compile 37.2 is written `compileSdk { version = release(37) { minorApiLevel = 2 } }`, and Android Gradle Plugin 9 needs no separate Kotlin Android plugin.

Start the emulator with `-gpu host`: with software graphics it crashes on this machine. The emulator cannot reach the real probe, so Bluetooth is tested on the phone. For that, turn on Developer options and USB (or wireless) debugging.

## Decided

Agreed with Alex on 2026-12-22:

- This plan, as written.
- The probe is rated for the oven temperatures used.
- The watch is a Pixel Watch 4, and live cooking progress should show on it.
- The licence is MIT.
- Assume Bluetooth, long recordings and live progress on the watch work on the real devices, and fix them afterwards if not.

## Status

Built on 2026-12-22 and tested on the emulator: steps 1, 2 and 4 to 8, for everything that needs no real hardware. Next is step 3, real cooks, and the checks below.

Tested on the emulator with replayed captures and simulated cooks: a whole cook, alerts and their buttons, putting meat back, killing the app and rebooting mid-cook, sharing, undo, dark theme and large text. Android accepts the progress notification as a Live Update.

Checked on a Pixel 10 Pro (Android 17) with the real probe on 2026-12-22: permissions, finding the box, connecting, battery levels, and the temperature following a warm hand from 18 to 29 °C, and reconnecting by itself after the phone's Bluetooth was turned off and on. The app did not find the box until the probe was taken out, probably because the box was asleep. In 6 minutes locked and unplugged, moving the probe between hand, table, cold and hot water, it saved 113 readings with no gap over 16 seconds, and all three dips in hot water raised the slipped-probe alert within 4 seconds of the rise.

Found on the same day:

- **Live progress did not show on the watch. Fixed in 1.0.1.** The Cooking progress channel had low importance, and the Pixel Watch app skips those (`filtered for reasons: [SILENT_NOTIFICATION]` in its log). It now has normal importance with no sound or vibration, on a new channel because Android ignores a raised importance on an existing one. A test Live Update appeared on the watch, and in a simulated cook all 67 updates were sent to it.
- **The watch app's settings list limits for live updates**: progress changes of 5%, 5 seconds apart, and 40 updates per notification. They did not stop anything being sent in that cook, so the app does not hold updates back. A whole cook posts 90 to 210. If the watch falls behind in a long cook, post less often.
- **The notification shows the time until the next action**, without a label, on the phone and the watch: until it should come out, then until it should be ready to eat (`47 °C · 9 min`). In simulated cooks the median error in the last 30 minutes was at most 1.5 minutes. It is only a prediction, so Ready still waits for the measured temperature and hold time.
- **Alerts made no sound or vibration on the phone.** Not a bug in the app: the Pixel Watch app mutes the phone's notifications, and Android logged each alert as muted for that reason.

Not yet checked on real devices (needs debugging on the phone, and the probe out of its box and not connected to anything else):

- Range through a closed oven door, and reconnecting after going out of range
- Recording for 3 hours with the screen off (6 minutes worked)
- Alert buttons on the watch (a test alert arrived)
- Estimates on real meat

Settled while building:

- **Evaporation.** With it in the model, simulated carry-over is mostly 1 to 5 °C, not 24 °C. On 32 simulated cooks the median error 70% of the way through was under a minute. Do not expect that from real meat: the simulation uses the same physics as the model.
- **Hold time** uses the longer time of the cooler FSA point, not a value between points, so it never claims more than the source.
- **Silence** counts towards the hold time for only 3 minutes, because a dead probe is also silent.
- **A sudden jump** (over 6 °C in 30 seconds) means the probe has slipped out. Nothing counts as safe until the user confirms it is in place.
- **A probe that starts hot**, for example from washing, does not count: the first 5 minutes are ignored, and a reading below 40 °C in the oven clears the hold time.
- **Doneness** targets come from Aliza Green, *Field Guide to Meat* (2005), as tabulated on [Wikipedia](https://en.wikipedia.org/wiki/Doneness).
- **Veal, venison, rabbit and fish** are not given temperatures in the UK advice, so they use the cooked-through rule.
- The US chart refused automated reading on 2026-12-22, so its figures are the ones checked when this plan was agreed.

The release key is `~/keys/make-meat.jks`, outside the repo, with its passwords in the `makeMeat*` properties in `~/.gradle/gradle.properties`. Keep it and back it up: Android will not install an update signed with another key. Raise `versionCode` for every version installed.
