package com.axh.makemeat.core

import kotlin.math.max

/** Everything a screen or notification needs to say about a cook right now. */
data class Assessment(
  val now: Long,
  val session: Session,
  val timeline: Timeline,
  val estimate: Estimate?,
  val takeOut: Boolean,
  /** Minutes back in the oven, 0 if it should go back but there is no estimate, or null if it should not. */
  val putBackMinutes: Int?,
  val readyMeasured: Boolean,
  val overshooting: Boolean,
  /** True only when measured by the probe, and only for meat that must be cooked through. */
  val measuredSafe: Boolean,
  val suggestion: Step?,
) {
  val stage get() = session.stage
  val current get() = timeline.current
}

object Advisor {
  fun assess(record: CookRecord, estimate: Estimate?, now: Long): Assessment {
    val setup = record.setup
    val session = Session(record.steps)
    val t = Timeline(record, now)
    val target = setup.targetC
    val trusted = t.slippedAt == null && t.lostSince == null
    val current = t.current?.takeIf { trusted }
    val holdDone = !setup.mustCookThrough || t.safeHoldMeasured
    val e = estimate?.takeIf { it.stage == session.stage && now - it.at < STALE_MS }
    val since = session.stageSince ?: now
    val inStage = t.samples.filter { it.at >= since && it.trusted }
    val peak = max(inStage.maxOfOrNull { it.celsius } ?: 0.0, current ?: 0.0)
    val lastRise = inStage.zipWithNext().lastOrNull { (a, b) -> b.celsius > a.celsius }?.second?.at ?: since
    // Only a probe that is still being heard can show that the temperature has levelled off.
    val heard = t.lastHeard?.let { now - it < HoldTime.MAX_SILENCE_MS } ?: false
    val peaked = current != null && (current < peak || heard && now - lastRise > LEVEL_MS)

    var takeOut = false
    var putBack: Int? = null
    var ready = false
    var over = false
    when (session.stage) {
      Stage.HEATING -> if (current != null) {
        val measured = current >= target && holdDone && now - since >= Timeline.JUMP_WINDOW_MS * 4
        val predicted = e != null && e.chanceDone >= if (setup.mustCookThrough) 0.75 else 0.5
        takeOut = measured || predicted && current >= target - Priors.CARRY_OVER_C * 3
        over = !setup.mustCookThrough && current >= target + 2
      }
      Stage.RESTING -> {
        val reached = peak >= target || peaked && peak >= target - 1
        ready = reached && holdDone && trusted
        if (!ready && current != null && now - since > SETTLE_MS) {
          val falling = current < peak && peak < target
          val stuck = peaked && (falling || now - lastRise > LEVEL_MS)
          val predicted = e != null && e.chanceDone < 0.25
          if (stuck || predicted) putBack = e?.putBackMinutes ?: 0
          // The hold time is still running and expected to finish.
          if (setup.mustCookThrough && e != null && e.chanceDone >= 0.75) putBack = null
        }
        over = !setup.mustCookThrough && (current ?: 0.0) >= target - 1 && e != null && e.peak >= target + 3 ||
          !setup.mustCookThrough && (current ?: 0.0) >= target + 3
      }
      else -> {}
    }
    return Assessment(
      now, session, t, e, takeOut, putBack, ready, over,
      measuredSafe = setup.mustCookThrough && t.safeHoldMeasured,
      suggestion = suggestion(session, inStage, current),
    )
  }

  /** A step the curve suggests was made without a tap. The user confirms it. */
  private fun suggestion(session: Session, samples: List<Sample>, current: Double?): Step? {
    if (current == null || samples.size < 3) return null
    return when (session.stage) {
      // The middle keeps heating for a while after the meat comes out, so only a real fall counts.
      Stage.HEATING -> {
        val peak = samples.maxOf { it.celsius }
        Step.OUT.takeIf { peak >= 35 && current <= peak - 2 }
      }
      Stage.RESTING -> {
        val peakAt = samples.indexOfFirst { s -> s.celsius == samples.maxOf { it.celsius } }
        var low = Double.MAX_VALUE
        var high = Double.MIN_VALUE
        var rise = 0.0
        for (s in samples) {
          high = max(high, s.celsius)
          if (s.celsius <= high - 2 || low < Double.MAX_VALUE) low = minOf(low, s.celsius)
          if (low < Double.MAX_VALUE) rise = s.celsius - low
        }
        Step.BACK_IN.takeIf { peakAt >= 0 && rise >= 3 }
      }
      else -> null
    }
  }

  private const val STALE_MS = 5 * 60_000L
  internal const val LEVEL_MS = 10 * 60_000L
  private const val SETTLE_MS = 4 * 60_000L
}

/** Decides which alerts to send, from the current state and those already sent. */
object AlertPolicy {
  private const val MINUTE = 60_000L
  const val LOST_AFTER_MS = 2 * MINUTE
  const val QUIET_AFTER_MS = 15 * MINUTE

  /** Minutes between repeats of an unanswered alert. Others are sent once per stage or fault. */
  private val repeatEvery = mapOf(AlertKind.TAKE_OUT to 3, AlertKind.PUT_BACK to 5, AlertKind.PROBE_LOST to 10)

  fun due(record: CookRecord, a: Assessment, lowBattery: Boolean): List<AlertRecord> {
    if (a.stage == Stage.FINISHED) return emptyList()
    val now = a.now
    val name = record.setup.cut.let { if (it.name == "Whole" || it.meat == "Cooked ham") it.meat.lowercase() else "${it.meat} ${it.name}".lowercase() }
    val stageFrom = a.session.stageSince ?: 0
    val t = a.timeline
    val wanted = buildList {
      if (a.takeOut) add(Triple(AlertKind.TAKE_OUT, "Take the $name out", stageFrom))
      a.putBackMinutes?.let {
        add(Triple(AlertKind.PUT_BACK, if (it > 0) "Put the $name back for about $it min" else "Put the $name back in the oven", stageFrom))
      }
      if (a.stage == Stage.READY) add(Triple(AlertKind.READY, "The $name is ready", stageFrom))
      if (a.overshooting) add(Triple(AlertKind.OVERSHOOT, "The $name is getting too done. Cut it now to stop it.", stageFrom))
      t.lostSince?.let { if (now - it >= LOST_AFTER_MS) add(Triple(AlertKind.PROBE_LOST, "Probe lost. Move the phone closer to its box.", it)) }
      // Time when the phone was not listening is not the probe's silence.
      val heard = maxOf(t.lastHeard ?: 0, a.session.startedAt ?: 0, t.gaps.lastOrNull()?.last ?: 0)
      if (t.lostSince == null && now - heard >= QUIET_AFTER_MS) {
        add(Triple(AlertKind.PROBE_QUIET, "Nothing from the probe for ${(now - heard) / MINUTE} min. Check it is still in the meat.", heard))
      }
      t.slippedAt?.let { add(Triple(AlertKind.PROBE_SLIPPED, "The probe heated up too fast. Check it is still in the middle of the meat.", it)) }
      if (lowBattery) add(Triple(AlertKind.LOW_BATTERY, "Probe or box battery is low", a.session.startedAt ?: 0))
    }
    return wanted.mapNotNull { (kind, text, since) ->
      val sent = record.alerts.filter { it.kind == kind && it.wall >= since }
      val last = sent.lastOrNull()
      val again = repeatEvery[kind]
      val send = when {
        last == null -> true
        again == null -> false
        // "Not yet" quietens the alert for a while. Leaving the meat out is a decision, so that one stays quiet.
        last.answeredAt != null -> kind == AlertKind.TAKE_OUT && now - last.answeredAt >= 10 * MINUTE
        else -> now - last.wall >= again * MINUTE
      }
      if (send) AlertRecord(now, kind, text) else null
    }
  }
}
