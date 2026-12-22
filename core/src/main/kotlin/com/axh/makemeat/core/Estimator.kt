package com.axh.makemeat.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A prediction made at [at]. Advice only: it never marks meat as safe. */
data class Estimate(
  val at: Long,
  val stage: Stage,
  /** When to take the meat out: the likely range and middle. Null while resting or if the target looks out of reach. */
  val takeOutLow: Long? = null,
  val takeOut: Long? = null,
  val takeOutHigh: Long? = null,
  /** Peak temperature if it comes out now, or is already out. Limited by the carry-over allowance. */
  val peakLow: Double,
  val peak: Double,
  val peakHigh: Double,
  /** Chance that taking it out now, or leaving it out, meets the target and any hold time. */
  val chanceDone: Double,
  val putBackMinutes: Int? = null,
  /** While resting: when it should be ready to eat. Null if it looks more likely to need the oven again. */
  val ready: Long? = null,
  val fit: Fit,
) {
  /** The range is narrow enough to be worth showing. */
  val useful: Boolean
    get() {
      val lo = takeOutLow ?: return false
      val hi = takeOutHigh ?: return false
      return hi - lo < 20 * 60_000L + (takeOut!! - at) * 0.8
    }
}

class Fit(val mean: DoubleArray, val spread: DoubleArray, internal val draws: List<HeatParameters>)

/** Fits [Meat] to the readings so far and looks ahead. Pure and repeatable: the same record gives the same answer. */
class Estimator(private val lessons: List<Lesson> = emptyList()) {

  fun estimate(record: CookRecord, now: Long): Estimate? {
    val session = Session(record.steps)
    if (session.stage == Stage.FINISHED) return null
    val run = Run.of(record, session, now) ?: return null
    val fit = fit(run, Priors.learned(record.setup, lessons))
    val timeline = Timeline(record, now)
    val hold = if (record.setup.mustCookThrough) timeline.hold else 1.0
    val outlook = Outlook(
      record.setup,
      Priors.carryOverLimit(record.setup.cutId, lessons),
      hold,
      timeline.current ?: return null,
    )
    val members = fit.draws.map { p ->
      val m = Meat(record.setup.cut.shape, run.start)
      val errors = run.simulate(p, m)
      // The model's recent miss is carried forward, so predictions start from what the probe says.
      Member(p, m.u.copyOf(), errors.takeLast(5).average())
    }
    val rests = members.map { outlook.rest(it, it.profile, hold, timeline.current!!) }
    val chance = rests.count { outlook.done(it) } / rests.size.toDouble()
    val peaks = rests.map { it.peak }.sorted()
    val resting = session.stage != Stage.HEATING

    if (resting) {
      val putBack = members.zip(rests)
        .map { (m, r) -> if (outlook.done(r)) 0.0 else outlook.ovenSeconds(m) ?: MAX_AHEAD_S }
        .sorted()
      val minutes = ceil(putBack.at(0.6) / 60).toInt()
      val waits = rests.filter { outlook.done(it) }.map { it.readySeconds }.sorted()
      return Estimate(
        now, session.stage, null, null, null,
        peaks.at(0.1), peaks.at(0.5), peaks.at(0.9), chance,
        minutes.takeIf { chance < 0.5 && it > 0 && it < MAX_AHEAD_S / 60 }?.coerceAtLeast(3),
        if (chance >= 0.5) now + (waits.at(0.5) * 1000).toLong() else null, fit,
      )
    }

    val outs = members.zip(rests).map { (m, r) -> if (outlook.done(r)) 0.0 else outlook.ovenSeconds(m) }
    val known = outs.map { it ?: MAX_AHEAD_S }.sorted()
    // Late is better than early when the meat has to be cooked through.
    val middle = known.at(if (record.setup.mustCookThrough) 0.6 else 0.5)
    val reachable = middle < MAX_AHEAD_S
    val factor = Priors.rangeFactor(lessons)
    val low = max(0.0, middle - (middle - known.at(0.1)) * factor)
    val high = middle + max((known.at(0.9) - middle) * factor, if (middle > 0) 60.0 else 0.0)
    fun time(seconds: Double) = (now + seconds * 1000).toLong().takeIf { reachable }
    return Estimate(
      now, session.stage, time(low), time(middle), time(high),
      peaks.at(0.1), peaks.at(0.5), peaks.at(0.9), chance, null, null, fit,
    )
  }

  /** Fits a whole cook once it is finished, to improve the starting values for its cut. */
  fun lesson(record: CookRecord): Lesson? {
    val session = Session(record.steps)
    val end = session.stageSince?.takeIf { session.stage == Stage.FINISHED } ?: return null
    val run = Run.of(record, session, end) ?: return null
    if (run.temperatures.max() - run.start < MIN_RISE_C) return null
    val fit = fit(run, Priors.base(record.setup))
    val mean = fit.mean.toMutableList()
    mean[0] -= Priors.weightShift(record.setup)
    return Lesson(
      record.setup.cutId, mean, fit.spread.toList(),
      carryOver(record), missRatio(record), record.setup.doneness, record.feedback?.achieved,
    )
  }

  private class Member(val p: HeatParameters, val profile: DoubleArray, val offset: Double)
  private class Rest(val peak: Double, val hold: Double, val readySeconds: Double)

  private class Outlook(val setup: CookSetup, val carryLimit: Double, val hold: Double, val current: Double) {
    private val meat = Meat(setup.cut.shape, 0.0)

    fun done(r: Rest) = r.hold >= 1.0 && r.peak >= setup.targetC - 0.5

    /** Follows the meat after it comes out at [from] degrees until the middle starts to cool. */
    fun rest(m: Member, profile: DoubleArray, holdSoFar: Double, from: Double): Rest {
      meat.copyFrom(profile)
      val step = (m.p.slowness / 1500).coerceIn(3.0, 60.0)
      val hold = HoldTime().apply { add(100.0, holdSoFar * SafetyRules.fsa.last().seconds) }
      var peak = from
      var peakAge = 0
      var peakSeconds = 0.0
      var ready: Double? = null
      var steps = 0
      while (steps++ < 400 && peakAge < 40) {
        meat.step(step, m.p, false, 0.0)
        val c = min(meat.core + m.offset, from + carryLimit)
        // Predict what the probe will show, which is a whole number.
        val shown = Math.round(c).toDouble()
        hold.add(shown, step)
        if (c > peak + 0.01) { peak = c; peakAge = 0; peakSeconds = steps * step } else peakAge++
        if (ready == null && maxOf(shown, from) >= setup.targetC && hold.fraction >= 1.0) ready = steps * step
      }
      // Just short of the target counts once the temperature has levelled off.
      return Rest(peak, hold.fraction, ready ?: (peakSeconds + Advisor.LEVEL_MS / 1000))
    }

    /** The shortest further time in the oven after which resting finishes the job, or null if too long. */
    fun ovenSeconds(m: Member): Double? {
      val oven = Meat(setup.cut.shape, 0.0).apply { copyFrom(m.profile) }
      val step = (m.p.slowness / 1000).coerceIn(3.0, 60.0)
      val profiles = arrayListOf(m.profile)
      val holds = arrayListOf(hold)
      val h = HoldTime().apply { add(100.0, hold * SafetyRules.fsa.last().seconds) }
      while (profiles.size * step < MAX_AHEAD_S) {
        oven.step(step, m.p, true, setup.ovenC.toDouble())
        h.add(Math.round(oven.core + m.offset).toDouble(), step)
        profiles += oven.u.copyOf()
        holds += h.fraction
        if (oven.core + m.offset >= setup.targetC && h.complete) break
      }
      fun ok(i: Int) = done(rest(m, profiles[i], holds[i], if (i == 0) current else profiles[i][0] + m.offset))
      var hi = profiles.lastIndex
      if (!ok(hi)) return null
      var lo = 0
      while (hi - lo > 1) {
        val mid = (lo + hi) / 2
        if (ok(mid)) hi = mid else lo = mid
      }
      return hi * step
    }
  }

  /** The part of a cook the model can be compared with: from the coldest early reading onwards. */
  private class Run(
    val start: Double,
    val from: Long,
    val until: Long,
    val times: LongArray,
    val temperatures: DoubleArray,
    val spans: List<Session.Span>,
    val ovenC: Double,
    val shape: Double,
  ) {
    private val step = ((until - from) / 1000.0 / 400).coerceIn(1.0, 40.0)

    /** Leaves [meat] as it is at [until] and returns measured minus modelled for each reading. */
    fun simulate(p: HeatParameters, meat: Meat): DoubleArray {
      val errors = DoubleArray(times.size)
      var k = 0
      var t = from.toDouble()
      var span = 0
      while (k < times.size && times[k] <= t) { errors[k] = temperatures[k] - meat.core; k++ }
      while (t < until) {
        while (span < spans.lastIndex && (spans[span].until ?: Long.MAX_VALUE) <= t) span++
        val edge = min(until, spans[span].until?.takeIf { it > t } ?: until)
        val dt = min(step, (edge - t) / 1000)
        val before = meat.core
        meat.step(dt, p, spans[span].inOven, ovenC)
        val next = t + dt * 1000
        while (k < times.size && times[k] <= next + 0.5) {
          val f = ((times[k] - t) / (next - t)).coerceIn(0.0, 1.0)
          errors[k] = temperatures[k] - (before + f * (meat.core - before))
          k++
        }
        t = if (edge - next < 1) edge.toDouble() else next
      }
      return errors
    }

    companion object {
      fun of(record: CookRecord, session: Session, now: Long): Run? {
        val began = session.startedAt ?: return null
        val timeline = Timeline(record, now)
        val good = timeline.samples.filter { it.trusted }
        if (good.isEmpty()) return null
        // The probe may start warm from the hand, then cool down inside the meat.
        val early = good.filter { it.at <= began + SETTLE_MS }.ifEmpty { good.take(1) }
        val coldest = early.minOf { it.celsius }
        val from = max(began, early.last { it.celsius == coldest }.at)
        if (now - from < MIN_TIME_MS) return null
        val heldUntil = timeline.lostSince ?: min(now, (timeline.lastHeard ?: now) + HoldTime.MAX_SILENCE_MS)
        val used = good.filter { it.at >= from }
        // Readings only arrive on a change, so fill in the time between them to keep the weight even.
        val gap = max(5_000L, (now - from) / 100)
        val times = ArrayList<Long>()
        val temps = ArrayList<Double>()
        val all = if (used.isEmpty() || used.first().at > from) listOf(Sample(from, coldest)) + used else used
        for (i in all.indices) {
          val s = all[i]
          val end = if (i < all.lastIndex) all[i + 1].at else heldUntil
          if (timeline.gaps.any { it.first < end && it.last > s.at }) { times += s.at; temps += s.celsius; continue }
          var t = s.at
          val rising = i < all.lastIndex && all[i + 1].celsius > s.celsius
          val falling = i < all.lastIndex && all[i + 1].celsius < s.celsius
          while (t < end || t == s.at) {
            // A reading of 50 that is about to become 51 was between the two.
            val f = if (end > s.at) (t - s.at).toDouble() / (end - s.at) else 0.0
            times += t
            temps += s.celsius + if (rising) f - 0.5 else if (falling) 0.5 - f else 0.0
            t += gap
          }
        }
        if (temps.max() - coldest < MIN_RISE_C) return null
        return Run(coldest, from, now, times.toLongArray(), temps.toDoubleArray(), session.spans, record.setup.ovenC.toDouble(), record.setup.cut.shape)
      }
    }
  }

  private fun fit(run: Run, prior: Prior): Fit {
    val n = HeatParameters.COUNT
    val noise = NOISE_C * sqrt(max(1.0, run.times.size / INDEPENDENT_READINGS))
    fun errors(v: DoubleArray) = run.simulate(HeatParameters(v), Meat(run.shape, run.start))
    fun cost(v: DoubleArray, e: DoubleArray) =
      e.sumOf { (it / noise) * (it / noise) } + (0 until n).sumOf { ((v[it] - prior.mean[it]) / prior.spread[it]).let { z -> z * z } }

    var v = prior.mean.toDoubleArray()
    var e = errors(v)
    var c = cost(v, e)
    var damping = 1.0
    var normal = Array(n) { DoubleArray(n) }
    for (iteration in 0 until 25) {
      val slopes = Array(n) { k ->
        val moved = v.copyOf().also { it[k] += 0.01 }
        val em = errors(moved)
        DoubleArray(e.size) { (em[it] - e[it]) / 0.01 / noise }
      }
      normal = Array(n) { a -> DoubleArray(n) { b -> e.indices.sumOf { slopes[a][it] * slopes[b][it] } } }
      val gradient = DoubleArray(n) { a -> -e.indices.sumOf { slopes[a][it] * e[it] / noise } }
      for (k in 0 until n) {
        val w = 1 / (prior.spread[k] * prior.spread[k])
        normal[k][k] += w
        gradient[k] -= w * (v[k] - prior.mean[k])
      }
      var improved = false
      for (attempt in 0 until 6) {
        val damped = Array(n) { a -> normal[a].copyOf().also { it[a] *= 1 + damping } }
        val l = cholesky(damped)
        val step = solve(l, gradient)
        val next = DoubleArray(n) { (v[it] + step[it]).coerceIn(prior.mean[it] - 3 * prior.spread[it], prior.mean[it] + 3 * prior.spread[it]) }
        val en = errors(next)
        val cn = cost(next, en)
        if (cn < c) {
          improved = c - cn > 1e-3
          v = next; e = en; c = cn
          damping = max(1e-3, damping / 5)
          break
        }
        damping *= 5
      }
      if (!improved) break
    }

    // The spread of answers around the best one, from the curvature of the fit.
    val l = cholesky(normal)
    val draws = DRAWS.map { z ->
      val x = z.copyOf()
      for (i in n - 1 downTo 0) {
        for (j in i + 1 until n) x[i] -= l[j][i] * x[j]
        x[i] /= l[i][i]
      }
      HeatParameters(DoubleArray(n) { (v[it] + x[it]).coerceIn(prior.mean[it] - 3 * prior.spread[it], prior.mean[it] + 3 * prior.spread[it]) })
    }
    val spread = DoubleArray(n) { k -> sqrt(solve(l, DoubleArray(n) { if (it == k) 1.0 else 0.0 })[k]) }
    return Fit(v, spread, listOf(HeatParameters(v)) + draws)
  }

  companion object {
    /** Recorded with each prediction. Increase when the calculation changes. */
    const val VERSION = 1
    private const val NOISE_C = 0.7
    private const val INDEPENDENT_READINGS = 25.0
    private const val MIN_RISE_C = 5.0
    private const val MIN_TIME_MS = 3 * 60_000L
    private const val SETTLE_MS = 10 * 60_000L
    private const val MAX_AHEAD_S = 12 * 3600.0

    /** Fixed random numbers, so that estimates do not flicker. */
    private val DRAWS = java.util.Random(20261222).let { r -> List(40) { DoubleArray(HeatParameters.COUNT) { r.nextGaussian() } } }

    private fun List<Double>.at(fraction: Double) = this[(fraction * lastIndex).let { Math.round(it).toInt() }]

    private fun cholesky(a: Array<DoubleArray>): Array<DoubleArray> {
      val n = a.size
      val l = Array(n) { DoubleArray(n) }
      for (i in 0 until n) for (j in 0..i) {
        var s = a[i][j]
        for (k in 0 until j) s -= l[i][k] * l[j][k]
        l[i][j] = if (i == j) sqrt(max(s, 1e-12)) else s / l[j][j]
      }
      return l
    }

    private fun solve(l: Array<DoubleArray>, b: DoubleArray): DoubleArray {
      val x = b.copyOf()
      for (i in x.indices) { for (k in 0 until i) x[i] -= l[i][k] * x[k]; x[i] /= l[i][i] }
      for (i in x.indices.reversed()) { for (k in i + 1 until x.size) x[i] -= l[k][i] * x[k]; x[i] /= l[i][i] }
      return x
    }

    /** The rise after the last time out, once it has clearly peaked. */
    fun carryOver(record: CookRecord): Double? {
      val session = Session(record.steps)
      val out = session.lastOut ?: return null
      val end = session.stageSince ?: return null
      val samples = Timeline(record, end).samples.filter { it.trusted }
      val at = samples.lastOrNull { it.at <= out.wall } ?: return null
      val after = samples.filter { it.at > out.wall }
      val peak = after.maxByOrNull { it.celsius } ?: return null
      return (peak.celsius - at.celsius).coerceAtLeast(0.0).takeIf { after.last().celsius < peak.celsius || end - peak.at > 600_000 }
    }

    private fun missRatio(record: CookRecord): Double? {
      val session = Session(record.steps)
      val out = session.active.firstOrNull { it.step == Step.OUT } ?: return null
      val start = session.startedAt ?: return null
      val ratios = record.predictions.filter {
        it.takeOut != null && it.wall < out.wall && it.wall - start > (out.wall - start) * 0.4
      }.map { abs(out.wall - it.takeOut!!) / max(60_000.0, (it.takeOutHigh!! - it.takeOutLow!!) / 2.0) }.sorted()
      return ratios.getOrNull(ratios.size / 2)
    }
  }
}
