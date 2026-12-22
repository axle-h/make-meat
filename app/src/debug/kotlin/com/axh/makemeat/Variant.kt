package com.axh.makemeat

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.axh.makemeat.core.CookSetup
import com.axh.makemeat.core.Cuts
import com.axh.makemeat.core.Doneness
import com.axh.makemeat.core.Export
import com.axh.makemeat.core.Protocol
import com.axh.makemeat.core.SimulatedCook
import com.axh.makemeat.core.Step
import com.axh.makemeat.core.StepRecord
import com.axh.makemeat.core.StepSource
import com.axh.makemeat.probe.AppClock
import com.axh.makemeat.probe.BleProbe
import com.axh.makemeat.probe.DeviceClock
import com.axh.makemeat.probe.Link
import com.axh.makemeat.probe.Notification
import com.axh.makemeat.probe.ProbeSource
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Lets the debug build use a stand-in for the probe, chosen from the menu or with adb:
 *
 *   adb shell am start -n com.axh.makemeat.debug/com.axh.makemeat.MainActivity --es probe simulated --ei speed 60
 *
 * `probe` is `real`, `simulated` or the name of a file in tools/captures without its ending.
 * `--es cook beef-joint` then starts a cook of that cut and `--es cook out` or another [Step] moves it on,
 * for checking notifications with the phone locked.
 */
object Variant {
  private const val PREFS = "replay"
  private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
  private fun name(c: Context) = prefs(c).getString("probe", "real")!!

  fun clock(app: MakeMeatApp): AppClock {
    val speed = prefs(app).getInt("speed", 1)
    if (speed <= 1) return DeviceClock
    val base = prefs(app).getLong("base", System.currentTimeMillis())
    return object : AppClock {
      override val speed = speed
      override fun wall() = base + (System.currentTimeMillis() - base) * speed
      override fun mono() = wall() - base
    }
  }

  fun probe(app: MakeMeatApp): ProbeSource = when (val name = name(app)) {
    "real" -> BleProbe(app)
    "simulated" -> Replay(app) { simulate(app, it) }
    else -> Replay(app) { play(app, name, it) }
  }

  /** The setting is read when the app starts, so changing it restarts the app. */
  private fun choose(activity: Activity, probe: String, speed: Int) {
    prefs(activity).edit().putString("probe", probe).putInt("speed", speed).putLong("base", System.currentTimeMillis()).commit()
    activity.startActivity(Intent.makeRestartActivityTask(activity.componentName))
    Runtime.getRuntime().exit(0)
  }

  fun handle(activity: Activity, intent: Intent) {
    intent.getStringExtra("cook")?.let {
      val step = Step.entries.firstOrNull { s -> s.name.equals(it, ignoreCase = true) }
      if (step != null) { activity.app.cooks.step(step, StepSource.TAPPED); return }
      val cut = Cuts.byId(it)
      activity.app.cooks.start(CookSetup(cut.id, cut.defaultGrams, if (cut.mayBePink) 57 else 74, if (cut.mayBePink) Doneness.MEDIUM_RARE else null, cut.defaultOvenC))
    }
    val probe = intent.getStringExtra("probe") ?: return
    val speed = intent.getIntExtra("speed", 1)
    if (probe != name(activity) || speed != prefs(activity).getInt("speed", 1)) choose(activity, probe, speed)
  }

  fun menu(activity: Activity): List<Pair<String, () -> Unit>> = listOf(
    "Debug: real probe" to { choose(activity, "real", 1) },
    "Debug: simulated, 60x" to { choose(activity, "simulated", 60) },
    "Debug: hot water capture" to { choose(activity, "aibbqlife-hot-water", 1) },
  )

  private suspend fun simulate(app: MakeMeatApp, send: (String) -> Unit) {
    var shown = -1
    var battery = 0L
    var known: Pair<Long, List<StepRecord>>? = null
    var meat: SimulatedCook? = null
    while (true) {
      val cook = app.cooks.active.value
      val now = app.clock.wall()
      if (cook != null && cook.id != known?.first) meat = SimulatedCook(cook.record.setup)
      known = cook?.let { it.id to it.record.steps }
      val c = if (cook == null) 9 else meat!!.temperature(cook.record.steps, now).roundToInt()
      if (now - battery > 60_000) {
        battery = now
        send(SimulatedCook.probeBatteryFrame(listOf(70, 60, 80).random()))
        send(SimulatedCook.boxBatteryFrame(listOf(80, 90).random()))
      }
      if (c != shown) { shown = c; send(SimulatedCook.temperatureFrame(c)) }
      delay(100)
    }
  }

  private suspend fun play(app: MakeMeatApp, name: String, send: (String) -> Unit) {
    val rows = Export.parseLines(app.assets.open("$name.jsonl").bufferedReader().readText())
    while (true) {
      for ((i, r) in rows.withIndex()) {
        if (i > 0) delay((r.wall - rows[i - 1].wall) / app.clock.speed)
        send(r.hex)
      }
      delay(10_000L / app.clock.speed)
    }
  }

  private class Replay(private val app: MakeMeatApp, private val feed: suspend ((String) -> Unit) -> Unit) : ProbeSource {
    override val link = MutableStateFlow(Link.STOPPED)
    override val notifications = MutableSharedFlow<Notification>(extraBufferCapacity = 256)
    override val rssi = MutableStateFlow<Int?>(-60)
    private val scope = CoroutineScope(Dispatchers.Default)
    private var job: Job? = null

    @Synchronized override fun start() {
      if (job?.isActive == true) return
      job = scope.launch {
        link.value = Link.SEARCHING
        delay(500)
        link.value = Link.CONNECTED
        delay(100)
        feed { notifications.tryEmit(Notification(Protocol.NOTIFY, it)) }
      }
    }

    @Synchronized override fun stop() { job?.cancel(); link.value = Link.STOPPED }
  }
}
