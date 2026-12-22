package com.axh.makemeat.core

import kotlin.math.min

data class Sample(val at: Long, val celsius: Double, val trusted: Boolean = true)

/** The probe's temperature history and what can be claimed from it, up to [now]. */
class Timeline(record: CookRecord, val now: Long) {
  val samples: List<Sample>

  /** Fraction of the FSA hold time that was measured. */
  val hold: Double

  /** When the readings last jumped faster than meat can heat, if that is still unexplained. */
  val slippedAt: Long?

  /** When the phone lost the box, or null while connected. */
  val lostSince: Long?
  val lastHeard: Long?
  val gaps: List<LongRange>

  val current: Double? get() = samples.lastOrNull()?.celsius
  val safeHoldMeasured get() = hold >= 1.0 - 1e-9

  init {
    data class Item(val wall: Long, val mono: Long, val celsius: Double?, val lost: Boolean?, val ok: Boolean = false)

    val finish = Session(record.steps).let { s -> s.stageSince.takeIf { s.stage == Stage.FINISHED } }
    val end = min(now, finish ?: now)
    val items = buildList {
      for (r in record.readings) if (r.uuid.contains("f3f2", ignoreCase = true)) when (val f = Protocol.decode(r.hex)) {
        is Frame.Temperature -> add(Item(r.wall, r.mono, f.celsius, null))
        is Frame.Group -> add(Item(r.wall, r.mono, f.celsius, null))
        is Frame.ProbeBattery -> add(Item(r.wall, r.mono, null, null))
        is Frame.Connection -> add(Item(r.wall, r.mono, null, !f.connected))
        else -> {}
      }
      for (c in record.connections) add(Item(c.wall, c.mono, null, !c.connected))
      for (s in record.steps) if (s.step == Step.PROBE_OK) add(Item(s.wall, s.mono, null, null, ok = true))
    }.filter { it.wall <= end }.sortedBy { it.wall }

    val out = ArrayList<Sample>()
    val lostRanges = ArrayList<LongRange>()
    var holdTime = HoldTime()
    var value: Double? = null
    var lost: Long? = null
    var heard: Long? = null
    var heardMono = 0L
    var slipped: Long? = null
    var before = 0.0
    val recent = ArrayDeque<Sample>()
    val start = record.steps.firstOrNull()?.wall ?: Long.MIN_VALUE
    // A probe can be hot from washing when the cook begins, so its first minutes prove nothing.
    var countFrom = if (start == Long.MIN_VALUE) start else start + WARM_PROBE_MS
    val firstOut = record.steps.firstOrNull { it.step == Step.OUT }?.wall ?: Long.MAX_VALUE

    fun count(untilWall: Long, untilMono: Long?) {
      val v = value ?: return
      val from = heard ?: return
      if (lost != null || slipped != null) return
      val wall = untilWall - maxOf(from, countFrom)
      val mono = untilMono?.let { it - heardMono }?.takeIf { it >= 0 } ?: wall
      holdTime.add(v, minOf(wall, mono, HoldTime.MAX_SILENCE_MS) / 1000.0)
    }

    for (i in items) {
      if (i.ok) {
        // Time before the user confirmed the probe is not counted.
        slipped = null
        countFrom = minOf(countFrom, i.wall)
        recent.clear()
        if (heard != null && lost == null) { heard = i.wall; heardMono = i.mono }
        continue
      }
      count(i.wall, i.mono)
      if (i.lost == true) {
        if (lost == null) lost = i.wall
        value = null
        continue
      }
      if (i.lost == false) {
        lost?.let { lostRanges += it..i.wall }
        lost = null
        continue
      }
      heard = i.wall
      heardMono = i.mono
      val c = i.celsius ?: continue
      // A temperature proves the probe is back, whatever the last status said.
      lost?.let { lostRanges += it..i.wall }
      lost = null
      // Meat in the oven does not go cold again, so whatever was hot before this was not the meat.
      if (c < COLD_C && i.wall < firstOut) holdTime = HoldTime()
      while (recent.isNotEmpty() && i.wall - recent.first().at > JUMP_WINDOW_MS) recent.removeFirst()
      val lowest = recent.minOfOrNull { it.celsius }
      val from = out.lastOrNull()?.celsius
      if (slipped == null && i.wall >= start && lowest != null && c - lowest > JUMP_C) {
        slipped = i.wall
        before = lowest
      } else if (slipped != null && c <= before + 3) {
        slipped = null
      }
      recent += Sample(i.wall, c)
      value = c
      if (from != c || out.last().trusted != (slipped == null) || i.wall - out.last().at > 60_000) {
        out += Sample(i.wall, c, slipped == null)
      }
    }
    count(end, null)
    if (lost != null) lostRanges += lost..end
    samples = out
    hold = holdTime.fraction
    slippedAt = slipped
    lostSince = lost
    lastHeard = heard
    gaps = lostRanges
  }

  companion object {
    /** Meat does not heat this fast in the middle. A probe that slipped into hot air or liquid does. */
    const val JUMP_C = 6.0
    const val JUMP_WINDOW_MS = 30_000L
    const val WARM_PROBE_MS = 5 * 60_000L
    private const val COLD_C = 40.0
  }
}

/** Battery values jump by 10 to 20 points, so show the median of the last 5 minutes, rounded to 10. */
class BatterySmoother {
  private val values = ArrayDeque<Pair<Long, Int>>()

  fun add(at: Long, percent: Int) {
    values += at to percent
    while (values.size > 1 && at - values.first().first > WINDOW_MS) values.removeFirst()
  }

  val percent: Int?
    get() {
      if (values.isEmpty()) return null
      val sorted = values.map { it.second }.sorted()
      return (sorted[(sorted.size - 1) / 2] + 5) / 10 * 10
    }

  companion object {
    const val WINDOW_MS = 300_000L
    const val LOW = 20
  }
}
