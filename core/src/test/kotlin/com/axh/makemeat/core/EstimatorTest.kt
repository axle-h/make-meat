package com.axh.makemeat.core

import java.util.Random
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs whole simulated cooks the way the app does, following its advice. */
class CookRunner(
  val setup: CookSetup,
  truth: HeatParameters = SimulatedCook.typical(setup),
  lessons: List<Lesson> = emptyList(),
  private val estimates: Boolean = true,
  private val follow: Boolean = true,
) {
  private val sim = SimulatedCook(setup, truth)
  private val estimator = Estimator(lessons)
  val start = 1_800_000_000_000L
  var now = start
  var record = CookRecord(setup, readings = emptyList(), connections = listOf(ConnectionRecord(start, 0, true)), steps = listOf(StepRecord(start, 0, Step.START)))
  var estimate: Estimate? = null
  lateinit var last: Assessment
  private var shown = -1
  private var outWall = 0L

  fun step(step: Step) { record = record.copy(steps = record.steps + StepRecord(now, now - start, step)) }

  fun reading(hex: String) {
    record = record.copy(readings = record.readings + RawReading(now, now - start, Protocol.NOTIFY, hex))
  }

  fun tick(seconds: Int = 15) {
    now += seconds * 1000L
    val c = Math.round(sim.temperature(record.steps, now)).toInt()
    if (c != shown) { shown = c; reading(SimulatedCook.temperatureFrame(c)) }
    else if ((now - start) / 1000 % 60 == 0L) reading(SimulatedCook.probeBatteryFrame(70))
    if (estimates && (now - start) / 1000 % 60 == 0L) {
      estimate = estimator.estimate(record, now)
      estimate?.let { e ->
        record = record.copy(predictions = record.predictions + PredictionRecord(now, 1, e.stage, c.toDouble(), e.takeOutLow, e.takeOut, e.takeOutHigh, e.peakLow, e.peak, e.peakHigh, e.putBackMinutes))
      }
    }
    last = Advisor.assess(record, estimate, now)
    val due = AlertPolicy.due(record, last, false)
    record = record.copy(alerts = record.alerts + due)
    if (last.readyMeasured) step(Step.READY)
    if (follow) for (a in due) when (a.kind) {
      AlertKind.TAKE_OUT -> step(Step.OUT)
      AlertKind.PUT_BACK -> step(Step.BACK_IN)
      else -> {}
    }
  }

  fun runUntil(hours: Double = 12.0, done: () -> Boolean) {
    while (!done() && now - start < hours * 3_600_000) tick()
  }

  fun peak() = Timeline(record, now).samples.maxOf { it.celsius }
}

class EstimatorTest {
  private fun beef(target: Int = 57) = CookSetup("beef-joint", 1500, target, Doneness.MEDIUM_RARE, 180)

  private class Trial(val setup: CookSetup, val minutes: Double, val carry: Double, val miss: Double, val putBacks: Int, val errors: Map<Double, Double>, val inside: List<Boolean>)

  @Test fun `estimates are close on simulated cooks`() {
    val random = Random(7)
    val cuts = listOf("beef-joint", "lamb-leg", "chicken-whole", "turkey-whole", "pork-joint", "beef-fillet", "beef-steak", "chicken-breast")
    val cases = List(32) { i ->
      val cut = Cuts.byId(cuts[i % cuts.size])
      val setup = CookSetup(cut.id, (cut.defaultGrams * (0.7 + random.nextDouble() * 0.8)).toInt(), if (cut.mayBePink) 57 else maxOf(71, cut.us.celsius), if (cut.mayBePink) Doneness.MEDIUM_RARE else null, cut.defaultOvenC)
      val b = Priors.base(setup)
      setup to HeatParameters(DoubleArray(5) { b.mean[it] + b.spread[it] * random.nextGaussian() * 0.8 })
    }
    val results = cases.parallelStream().map { (setup, truth) ->
      val c = CookRunner(setup, truth)
      c.runUntil(8.0) { c.record.steps.any { it.step == Step.READY } }
      val first = c.record.steps.firstOrNull { it.step == Step.OUT }
      if (first == null) null else {
        assertTrue("${setup.cutId} peaked at ${c.peak()}", c.record.steps.any { it.step == Step.READY })
        val errors = HashMap<Double, Double>()
        val inside = ArrayList<Boolean>()
        for (f in listOf(0.5, 0.7, 0.85)) {
          val at = c.start + ((first.wall - c.start) * f).toLong()
          val p = c.record.predictions.lastOrNull { it.wall <= at } ?: continue
          errors[f] = abs((p.takeOut ?: continue) - first.wall) / 60_000.0
          inside += first.wall in p.takeOutLow!!..p.takeOutHigh!!
        }
        val carry = Timeline(c.record, c.now).samples.let { s -> c.peak() - s.last { it.at <= first.wall }.celsius }
        Trial(setup, (first.wall - c.start) / 60_000.0, carry, c.peak() - setup.targetC, c.record.steps.count { it.step == Step.BACK_IN }, errors, inside)
      }
    }.toList()
    val trials = results.filterNotNull()
    println("${results.size - trials.size} ovens never got the meat to its target")
    println("cooks took %.0f to %.0f min".format(trials.minOf { it.minutes }, trials.maxOf { it.minutes }))
    for (f in listOf(0.5, 0.7, 0.85)) trials.mapNotNull { it.errors[f] }.sorted().let {
      println("%.0f%% through: median error %.1f min, worst tenth over %.1f min".format(f * 100, it[it.size / 2], it[it.size * 9 / 10]))
    }
    val inside = trials.flatMap { it.inside }
    println("inside the range: ${inside.count { it }} of ${inside.size}; put back ${trials.sumOf { it.putBacks }} times")
    println("carry-over ${trials.map { it.carry }.sorted()}; peak minus target ${trials.map { it.miss }.sorted()}")
    assertTrue(results.size - trials.size <= 3)
    assertTrue(trials.mapNotNull { it.errors[0.7] }.sorted().let { it[it.size / 2] } < 10)
    assertTrue(inside.count { it } > inside.size * 0.7)
    assertTrue(trials.map { it.carry }.sorted().let { it[it.size / 2] } in 2.0..8.0)
  }

  @Test fun `the notification counts down to taking it out and to eating it`() {
    val beef = beef()
    for (setup in listOf(beef, CookSetup("chicken-whole", 1600, 74, null, 180), CookSetup("pork-joint", 2500, 74, null, 180))) {
      val c = CookRunner(setup)
      val said = ArrayList<Triple<Long, Stage, Int>>()
      c.runUntil {
        if (c.now > c.start) {
          val left = Wording.minutesLeft(c.last)
          if (left != null) {
            said += Triple(c.now, c.last.stage, left)
            assertTrue(Wording.title(setup, c.last), Wording.title(setup, c.last).matches(Regex("\\d+ °C · (\\d+ min|\\d+ h( \\d+)?)")))
          }
          assertTrue(Wording.chip(c.last), Wording.chip(c.last).length <= 7)
        }
        c.record.steps.any { it.step == Step.READY }
      }
      val out = c.record.steps.first { it.step == Step.OUT }.wall
      val ready = c.record.steps.first { it.step == Step.READY }.wall
      for ((stage, end) in listOf(Stage.HEATING to out, Stage.RESTING to ready)) {
        val errors = said.filter { it.second == stage && end - it.first < 30 * 60_000 }.map { abs(it.third - (end - it.first) / 60_000.0) }.sorted()
        println("${setup.cutId} $stage: rest ${(ready - out) / 60_000} min, ${errors.size} times shown, median error ${errors.getOrNull(errors.size / 2)}")
        if (end - out > 6 * 60_000 || stage == Stage.HEATING) assertTrue("${setup.cutId} $stage", errors.isNotEmpty() && errors[errors.size / 2] < 6)
      }
    }
  }

  @Test fun `says to put it back when it was taken out too early`() {
    val c = CookRunner(beef(), follow = false)
    c.runUntil { c.now > c.start && c.last.current == 45.0 }
    c.step(Step.OUT)
    c.runUntil { c.record.alerts.any { it.kind == AlertKind.PUT_BACK } }
    assertTrue(c.last.putBackMinutes!! in 3..60)
    val minutes = c.last.putBackMinutes!!
    c.step(Step.BACK_IN)
    val back = c.now
    c.runUntil { c.now - back >= minutes * 60_000L }
    c.step(Step.OUT)
    c.runUntil { c.last.stage == Stage.READY || c.last.putBackMinutes != null }
    assertTrue("peak ${c.peak()}", c.peak() in 55.0..61.0)
  }

  @Test fun `cooked through meat waits for the measured hold time`() {
    val chicken = CookSetup("chicken-whole", 1600, 74, null, 180)
    val c = CookRunner(chicken)
    c.runUntil { c.last().readyMeasured }
    assertTrue(c.last.timeline.safeHoldMeasured)
    assertTrue(c.peak() >= 73)
  }

  @Test fun `works from measurements when there is no estimate`() {
    val c = CookRunner(CookSetup("chicken-whole", 1600, 74, null, 180), estimates = false)
    c.runUntil { c.last().stage == Stage.READY }
    assertTrue(c.last.measuredSafe)
  }

  @Test fun `learning a cut makes the next estimate better`() {
    val b = Priors.base(beef())
    val truth = HeatParameters(doubleArrayOf(b.mean[0] + 0.6, b.mean[1] - 0.4, b.mean[2] - 0.05, b.mean[3], b.mean[4]))
    fun cook(lessons: List<Lesson>): CookRunner = CookRunner(beef(), truth, lessons).apply {
      runUntil { last().stage == Stage.READY }
      step(Step.FINISH)
    }
    fun error(c: CookRunner): Double {
      val out = c.record.steps.first { it.step == Step.OUT }.wall
      val p = c.record.predictions.first { it.takeOut != null && it.wall - c.start > (out - c.start) * 0.3 }
      return abs(p.takeOut!! - out) / 60_000.0
    }
    val first = cook(emptyList())
    val lesson = Estimator().lesson(first.record)!!
    val second = cook(listOf(lesson, lesson))
    println("early error ${error(first)} min, then ${error(second)} min")
    assertTrue(error(second) < error(first))
  }

  private fun CookRunner.last(): Assessment { if (now == start) tick(); return last }
}
