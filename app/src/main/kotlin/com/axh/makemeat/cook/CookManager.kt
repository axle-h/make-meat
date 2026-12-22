package com.axh.makemeat.cook

import android.util.Log
import com.axh.makemeat.BuildConfig
import com.axh.makemeat.core.AlertKind
import com.axh.makemeat.core.AlertPolicy
import com.axh.makemeat.core.AlertRecord
import com.axh.makemeat.core.Advisor
import com.axh.makemeat.core.Assessment
import com.axh.makemeat.core.BatterySmoother
import com.axh.makemeat.core.ConnectionRecord
import com.axh.makemeat.core.CookRecord
import com.axh.makemeat.core.CookSetup
import com.axh.makemeat.core.Estimate
import com.axh.makemeat.core.Estimator
import com.axh.makemeat.core.Feedback
import com.axh.makemeat.core.Frame
import com.axh.makemeat.core.Lesson
import com.axh.makemeat.core.PredictionRecord
import com.axh.makemeat.core.Protocol
import com.axh.makemeat.core.RawReading
import com.axh.makemeat.core.SafetyRules
import com.axh.makemeat.core.Session
import com.axh.makemeat.core.Stage
import com.axh.makemeat.core.Step
import com.axh.makemeat.core.StepRecord
import com.axh.makemeat.core.StepSource
import com.axh.makemeat.data.AlertRow
import com.axh.makemeat.data.ConnectionRow
import com.axh.makemeat.data.CookDao
import com.axh.makemeat.data.CookRow
import com.axh.makemeat.data.PredictionRow
import com.axh.makemeat.data.ReadingRow
import com.axh.makemeat.data.StepRow
import com.axh.makemeat.data.cookLesson
import com.axh.makemeat.data.record
import com.axh.makemeat.data.storedJson
import com.axh.makemeat.probe.AppClock
import com.axh.makemeat.probe.Link
import com.axh.makemeat.probe.Notification
import com.axh.makemeat.probe.ProbeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the probe says right now, whether or not anything is cooking. */
data class Live(
  val link: Link = Link.STOPPED,
  val celsius: Double? = null,
  val at: Long = 0,
  val probeBattery: Int? = null,
  val boxBattery: Int? = null,
) {
  val lowBattery get() = listOfNotNull(probeBattery, boxBattery).any { it <= BatterySmoother.LOW }
}

sealed interface Notice {
  class Send(val cookId: Long, val alert: AlertRecord) : Notice
  /** The alert no longer applies, so its notification should go. */
  class Settled(val kind: AlertKind) : Notice
}

class ActiveCook(val id: Long, val record: CookRecord, val assessment: Assessment)

/**
 * Runs the current cook: records what the probe sends, updates the advice and decides on alerts.
 * All state is changed on one thread at a time ([lane]), and saved in the same order.
 */
class CookManager(private val dao: CookDao, private val probe: ProbeSource, private val clock: AppClock) {
  private val lane = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
  private val saves = Channel<suspend () -> Unit>(Channel.UNLIMITED)

  private val _live = MutableStateFlow(Live())
  val live: StateFlow<Live> = _live
  private val _active = MutableStateFlow<ActiveCook?>(null)
  val active: StateFlow<ActiveCook?> = _active
  private val _notices = Channel<Notice>(Channel.UNLIMITED)
  /** For one collector. A channel, so that nothing is missed while the app is starting. */
  val notices: Flow<Notice> = _notices.receiveAsFlow()

  private var id = 0L
  private var cook: CookRecord? = null
  private var estimate: Estimate? = null
  private var estimatedAt = 0L
  private var estimating: Job? = null
  private var lessons = emptyList<Lesson>()
  private var screenVisible = false
  private var stopping: Job? = null
  private var probeBattery = BatterySmoother()
  private var boxBattery = BatterySmoother()
  /** The latest of each kind of message, because the probe does not repeat itself when a cook starts. */
  private val latest = HashMap<String, RawReading>()
  private val restored = CompletableDeferred<Unit>()

  init {
    lane.launch(Dispatchers.IO) { for (save in saves) runCatching { save() }.onFailure { Log.e("MAKEmeat", "Not saved", it) } }
    lane.launch {
      restore()
      restored.complete(Unit)
      launch { probe.link.collect(::linkChanged) }
      launch { probe.notifications.collect(::received) }
      while (true) {
        refresh()
        delay(if (clock.speed > 1) 250 else 5_000)
      }
    }
  }

  private suspend fun restore() {
    lessons = dao.all().mapNotNull { it.cookLesson }
    val row = dao.unfinished() ?: return
    id = row.id
    cook = dao.record(row)
    // Nothing was listening while the app was not running, so mark the gap.
    connection(false)
    refresh()
    probe.start()
  }

  suspend fun awaitRestored() = restored.await()

  fun setScreenVisible(visible: Boolean) = lane.launch {
    restored.await()
    screenVisible = visible
    stopping?.cancel()
    if (visible) probe.start()
    else if (cook == null) stopping = lane.launch { delay(15_000); if (cook == null) probe.stop() }
  }

  /** Call when the user has just given permission. */
  fun retryProbe() = probe.start()

  fun start(setup: CookSetup) = lane.async {
    restored.await()
    if (cook != null) return@async id
    val now = clock.wall()
    val mono = clock.mono()
    val allowed = setup.copy(targetC = SafetyRules.allowedTarget(setup, setup.targetC))
    val row = CookRow(setup = storedJson.encodeToString(allowed), startedAt = now, appVersion = BuildConfig.VERSION_NAME, rulesVersion = SafetyRules.VERSION)
    id = dao.add(row)
    estimate = null
    estimatedAt = 0
    cook = CookRecord(allowed, BuildConfig.VERSION_NAME, SafetyRules.VERSION)
    append(StepRecord(now, mono, Step.START))
    connection(_live.value.link == Link.CONNECTED)
    if (_live.value.link == Link.CONNECTED) latest.values.sortedBy { it.wall }.forEach { append(it.copy(held = true)) }
    probe.start()
    refresh()
    id
  }

  fun step(step: Step, source: StepSource, forCook: Long? = null) = lane.launch {
    restored.await()
    val record = cook ?: return@launch
    // A button on an old notification must not change a newer cook.
    if (forCook != null && forCook != id) return@launch
    val before = Session(record.steps)
    val makesSense = when (step) {
      Step.UNDO -> before.canUndo
      Step.PROBE_OK -> true
      else -> step in Session.allowed(before.stage)
    }
    if (!makesSense) return@launch
    append(StepRecord(clock.wall(), clock.mono(), step, source))
    val after = Session(cook!!.steps)
    if (after.stage != before.stage) {
      estimate = null
      estimatedAt = 0
      for (kind in listOf(AlertKind.TAKE_OUT, AlertKind.PUT_BACK, AlertKind.READY, AlertKind.OVERSHOOT)) settle(kind)
    }
    if (step == Step.PROBE_OK) settle(AlertKind.PROBE_SLIPPED)
    refresh()
    if (after.stage == Stage.FINISHED) finish()
  }

  fun answer(kind: AlertKind, forCook: Long? = null) = lane.launch {
    restored.await()
    if (cook != null && (forCook == null || forCook == id)) settle(kind)
  }

  private fun settle(kind: AlertKind) {
    val now = clock.wall()
    val cookId = id
    cook = cook?.let { c -> c.copy(alerts = c.alerts.map { if (it.kind == kind && it.answeredAt == null) it.copy(answeredAt = now) else it }) }
    saves.trySend { dao.answer(cookId, kind, now) }
    _notices.trySend(Notice.Settled(kind))
  }

  private suspend fun finish() {
    val record = cook ?: return
    val cookId = id
    cook = null
    _active.value = null
    estimating?.cancel()
    AlertKind.entries.forEach { _notices.trySend(Notice.Settled(it)) }
    saves.trySend { dao.setFinished(cookId, clock.wall()) }
    learn(cookId, record)
    if (!screenVisible) probe.stop()
  }

  private suspend fun learn(cookId: Long, record: CookRecord) {
    val lesson = withContext(Dispatchers.Default) { runCatching { Estimator().lesson(record) }.getOrNull() }
    saves.trySend { dao.setLesson(cookId, lesson?.let { storedJson.encodeToString(it) }) }
    flush()
    lessons = dao.all().mapNotNull { it.cookLesson }
  }

  private suspend fun flush() {
    val done = CompletableDeferred<Unit>()
    saves.trySend { done.complete(Unit) }
    done.await()
  }

  /** Undoes finishing, if nothing else has been started since. */
  fun reopen(cookId: Long) = lane.async {
    restored.await()
    if (cook != null) return@async false
    val row = dao.cook(cookId) ?: return@async false
    dao.setFinished(cookId, null)
    dao.setLesson(cookId, null)
    id = cookId
    cook = dao.record(row)
    lessons = dao.all().mapNotNull { it.cookLesson }
    append(StepRecord(clock.wall(), clock.mono(), Step.UNDO))
    connection(_live.value.link == Link.CONNECTED)
    if (_live.value.link == Link.CONNECTED) latest.values.sortedBy { it.wall }.forEach { append(it.copy(wall = clock.wall(), mono = clock.mono(), held = true)) }
    probe.start()
    refresh()
    true
  }

  fun saveFeedback(cookId: Long, feedback: Feedback) = lane.launch {
    dao.setFeedback(cookId, storedJson.encodeToString(feedback))
    val row = dao.cook(cookId) ?: return@launch
    // Only the taste part of the lesson changes, so the slow fit is not repeated.
    row.cookLesson?.let { dao.setLesson(cookId, storedJson.encodeToString(it.copy(achieved = feedback.achieved))) }
    lessons = dao.all().mapNotNull { it.cookLesson }
  }

  fun delete(cookId: Long) = lane.launch {
    if (cook != null && cookId == id) return@launch
    dao.delete(cookId)
    lessons = dao.all().mapNotNull { it.cookLesson }
  }

  suspend fun lessons(): List<Lesson> = lane.async { restored.await(); lessons }.await()

  private fun linkChanged(link: Link) {
    val was = _live.value.link
    if (link == was) return
    if (link != Link.CONNECTED) latest.clear()
    _live.value = _live.value.copy(link = link, celsius = _live.value.celsius.takeIf { link == Link.CONNECTED })
    if (cook != null && (link == Link.CONNECTED || was == Link.CONNECTED)) {
      connection(link == Link.CONNECTED)
      if (link == Link.CONNECTED) settle(AlertKind.PROBE_LOST)
      refresh()
    }
  }

  private fun received(n: Notification) {
    val now = clock.wall()
    val reading = RawReading(now, clock.mono(), n.uuid, n.hex)
    val frame = Protocol.decode(n.hex)
    if (frame != null) latest[frame::class.java.name] = reading
    val live = _live.value
    _live.value = when (frame) {
      is Frame.Temperature -> live.copy(celsius = frame.celsius, at = now)
      is Frame.Group -> live.copy(celsius = frame.celsius, at = now)
      is Frame.ProbeBattery -> { probeBattery.add(now, frame.percent); live.copy(probeBattery = probeBattery.percent) }
      is Frame.BoxBattery -> { boxBattery.add(now, frame.percent); live.copy(boxBattery = boxBattery.percent) }
      else -> live
    }
    // Unknown messages are kept too: they may mean something later.
    if (cook != null) {
      append(reading)
      if (frame is Frame.Temperature || frame is Frame.Group || frame is Frame.Connection) refresh()
    }
  }

  private fun append(r: RawReading) {
    cook = cook?.let { it.copy(readings = it.readings + r) }
    val cookId = id
    saves.trySend { dao.add(ReadingRow(cookId = cookId, wall = r.wall, mono = r.mono, uuid = r.uuid, hex = r.hex, held = r.held)) }
  }

  private fun append(s: StepRecord) {
    cook = cook?.let { it.copy(steps = it.steps + s) }
    val cookId = id
    saves.trySend { dao.add(StepRow(cookId = cookId, wall = s.wall, mono = s.mono, step = s.step, source = s.source)) }
  }

  private fun connection(connected: Boolean) {
    val c = ConnectionRecord(clock.wall(), clock.mono(), connected, probe.rssi.value)
    cook = cook?.let { it.copy(connections = it.connections + c) }
    val cookId = id
    saves.trySend { dao.add(ConnectionRow(cookId = cookId, wall = c.wall, mono = c.mono, connected = connected, rssi = c.rssi)) }
  }

  private var signalAt = 0L

  private fun refresh() {
    var record = cook ?: return
    val now = clock.wall()
    var a = Advisor.assess(record, estimate, now)
    if (a.readyMeasured && !a.session.readyDeclined) {
      step(Step.READY, StepSource.MEASURED)
      return
    }
    val sinceStage = now - (a.session.stageSince ?: now)
    if (a.stage == Stage.READY && sinceStage > FORGOTTEN_READY_MS || sinceStage > FORGOTTEN_MS) {
      step(Step.FINISH, StepSource.MEASURED)
      return
    }
    if (_live.value.link == Link.CONNECTED && probe.rssi.value != null && now - signalAt > 5 * 60_000) {
      signalAt = now
      connection(true)
      record = cook!!
    }
    for (alert in AlertPolicy.due(record, a, _live.value.lowBattery)) {
      record = record.copy(alerts = record.alerts + alert)
      val cookId = id
      saves.trySend { dao.add(AlertRow(cookId = cookId, wall = alert.wall, kind = alert.kind, text = alert.text, answeredAt = null)) }
      _notices.trySend(Notice.Send(cookId, alert))
    }
    cook = record
    _active.value = ActiveCook(id, record, a)
    if (now - estimatedAt >= 60_000 && estimating?.isActive != true) updateEstimate(record, now)
  }

  private fun updateEstimate(record: CookRecord, now: Long) {
    val cookId = id
    estimatedAt = now
    estimating = lane.launch {
      val e = withContext(Dispatchers.Default) {
        runCatching { Estimator(lessons).estimate(record, now) }.onFailure { Log.e("MAKEmeat", "No estimate", it) }.getOrNull()
      } ?: return@launch
      val c = cook?.takeIf { id == cookId } ?: return@launch
      if (Session(c.steps).stage != e.stage) return@launch
      estimate = e
      val p = PredictionRecord(
        now, Estimator.VERSION, e.stage, _live.value.celsius ?: return@launch, e.takeOutLow, e.takeOut, e.takeOutHigh,
        e.peakLow, e.peak, e.peakHigh, e.putBackMinutes, e.fit.mean.toList(),
      )
      cook = c.copy(predictions = c.predictions + p)
      saves.trySend { dao.add(PredictionRow(cookId = cookId, json = storedJson.encodeToString(p))) }
      refresh()
    }
  }

  private companion object {
    /** A cook nobody finished must not record for days. */
    const val FORGOTTEN_READY_MS = 3 * 3_600_000L
    const val FORGOTTEN_MS = 36 * 3_600_000L
  }
}
