package com.axh.makemeat.core

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/**
 * What makes one piece of meat in one oven different from another. Logarithms are used throughout so
 * that every value stays positive and errors are proportional.
 */
class HeatParameters(val v: DoubleArray) {
  /** Radius squared over diffusivity, in seconds: how slowly heat reaches the middle. */
  val slowness get() = exp(v[0])
  /** How well the oven heats the surface, relative to conduction inside. */
  val oven get() = exp(v[1])
  /** Effective oven temperature divided by its setting. */
  val effectiveness get() = exp(v[2])
  /** How wet the surface is: 1 would be open water. */
  val wetness get() = exp(v[3])
  /** Heat transfer to the room compared with the oven. */
  val room get() = exp(v[4])

  companion object { const val COUNT = 5 }
}

/**
 * Heat moving through a round piece of meat, with evaporation limiting how hot the surface gets.
 * Without evaporation the outside would reach oven temperature and carry-over would be far too high.
 */
class Meat(private val shape: Double, start: Double) {
  val u = DoubleArray(NODES + 1) { start }
  val core get() = u[0]

  private val upper = DoubleArray(NODES + 1)
  private val conductance = DoubleArray(NODES) { ((it + 0.5) / NODES).pow(shape) * NODES }
  private val volume = DoubleArray(NODES + 1) { i ->
    val outer = if (i == NODES) 1.0 else (i + 0.5) / NODES
    val inner = if (i == 0) 0.0 else (i - 0.5) / NODES
    (outer.pow(shape + 1) - inner.pow(shape + 1)) / (shape + 1)
  }

  fun copyFrom(profile: DoubleArray) = profile.copyInto(u)

  /** One implicit step, stable for any [seconds]. */
  fun step(seconds: Double, p: HeatParameters, inOven: Boolean, ovenC: Double) {
    val capacity = p.slowness / seconds
    val transfer = if (inOven) p.oven else p.oven * p.room
    val around = if (inOven) ovenC * p.effectiveness else ROOM_C
    val surface = u[NODES]
    // Saturation pressure over water, with its slope, so that evaporation is solved with the step.
    val pressure = 610.94 * exp(17.625 * surface / (surface + 243.04))
    val slope = pressure * 17.625 * 243.04 / (surface + 243.04).pow(2)
    val wet = pressure > AIR_VAPOUR_PA
    val cooling = if (wet) p.wetness * (pressure - AIR_VAPOUR_PA) / PSYCHROMETRIC else 0.0
    val coolingSlope = if (wet) p.wetness * slope / PSYCHROMETRIC else 0.0

    for (i in 0..NODES) {
      val left = if (i > 0) conductance[i - 1] else 0.0
      val right = if (i < NODES) conductance[i] else 0.0
      var diagonal = volume[i] * capacity + left + right
      var known = volume[i] * capacity * u[i]
      if (i == NODES) {
        diagonal += transfer * (1 + coolingSlope)
        known += transfer * (around - cooling + coolingSlope * surface)
      }
      val m = diagonal - if (i > 0) left * upper[i - 1] else 0.0
      upper[i] = right / m
      u[i] = (known + if (i > 0) left * u[i - 1] else 0.0) / m
    }
    for (i in NODES - 1 downTo 0) u[i] += upper[i] * u[i + 1]
  }

  companion object {
    const val NODES = 16
    const val ROOM_C = 20.0
    private const val AIR_VAPOUR_PA = 1200.0
    private const val PSYCHROMETRIC = 66.0
  }
}

/** Starting values: a mean and a spread for each logarithm in [HeatParameters]. */
@kotlinx.serialization.Serializable
data class Prior(val mean: List<Double>, val spread: List<Double>)

/** What one finished cook taught us about its cut. Slowness is stored for a 1 kg piece. */
@kotlinx.serialization.Serializable
data class Lesson(
  val cutId: String,
  val mean: List<Double>,
  val spread: List<Double>,
  /** Measured rise after taking the meat out, if it was followed for long enough. */
  val carryOverC: Double? = null,
  /** Typical miss divided by half the predicted range. Above 1 means the ranges were too narrow. */
  val missRatio: Double? = null,
  val asked: Doneness? = null,
  val achieved: Doneness? = null,
)

object Priors {
  private const val DIFFUSIVITY = 1.35e-7

  fun base(setup: CookSetup): Prior {
    val r = setup.cut.radius(setup.weightGrams)
    return Prior(
      listOf(ln(r * r / DIFFUSIVITY), ln(2.5), ln(setup.oven.effectiveness), ln(0.08), ln(0.4)),
      listOf(0.40, 0.45, 0.07, 0.50, 0.40),
    )
  }

  /** Slowness grows with the square of the size, so lessons are moved between weights. */
  fun weightShift(setup: CookSetup): Double {
    val at = setup.cut.radius(setup.weightGrams)
    val one = setup.cut.radius(1000)
    return 2 * ln(at / one)
  }

  /** The base values, moved towards past cooks of the same cut. No cook counts as more certain than [BETWEEN]. */
  fun learned(setup: CookSetup, lessons: List<Lesson>): Prior {
    val base = base(setup)
    val same = lessons.filter { it.cutId == setup.cutId && it.mean.size == HeatParameters.COUNT }.takeLast(12)
    if (same.isEmpty()) return base
    val shift = weightShift(setup)
    val mean = ArrayList<Double>()
    val spread = ArrayList<Double>()
    for (k in 0 until HeatParameters.COUNT) {
      var precision = 1 / base.spread[k].pow(2)
      var sum = base.mean[k] * precision
      for (l in same) {
        val w = 1 / (l.spread[k].pow(2) + BETWEEN[k].pow(2))
        precision += w
        sum += w * (l.mean[k] + if (k == 0) shift else 0.0)
      }
      mean += sum / precision
      spread += kotlin.math.sqrt(1 / precision + BETWEEN[k].pow(2)).coerceAtMost(base.spread[k])
    }
    return Prior(mean, spread)
  }

  private val BETWEEN = doubleArrayOf(0.20, 0.25, 0.05, 0.30, 0.25)

  /**
   * The most the middle may be assumed to rise after coming out. Heat models overstate this, so it stays
   * at 5 °C until at least three real cooks of the cut support more.
   */
  fun carryOverLimit(cutId: String, lessons: List<Lesson>): Double {
    val seen = lessons.filter { it.cutId == cutId }.mapNotNull { it.carryOverC }.sorted()
    return if (seen.size < 3) CARRY_OVER_C else max(CARRY_OVER_C, seen[seen.size / 4])
  }

  const val CARRY_OVER_C = 5.0

  /** How much to widen ranges, from how wrong past ones were. */
  fun rangeFactor(lessons: List<Lesson>): Double {
    val misses = lessons.mapNotNull { it.missRatio }.takeLast(12).sorted()
    return if (misses.isEmpty()) 1.25 else misses[(misses.size * 3 / 4).coerceAtMost(misses.lastIndex)].coerceIn(1.0, 3.0)
  }
}

/** Moves a doneness target by what past cooks tasted like. It cannot reach a safety floor: those cuts have no doneness. */
object TasteAdjustment {
  fun degrees(doneness: Doneness, lessons: List<Lesson>): Int {
    val misses = lessons.filter { it.asked != null && it.achieved != null }.takeLast(10)
      .map { (it.asked!!.ordinal - it.achieved!!.ordinal).toDouble() to (it.asked == doneness) }
    if (misses.isEmpty()) return 0
    // A cook at the same doneness counts fully, others count half. The extra 1 keeps one odd cook from moving it far.
    val weight = misses.sumOf { if (it.second) 1.0 else 0.5 }
    val mean = misses.sumOf { it.first * if (it.second) 1.0 else 0.5 } / (weight + 1)
    return Math.round(mean * 4).toInt().coerceIn(-4, 4)
  }

  fun target(setup: CookSetup, doneness: Doneness, lessons: List<Lesson>): Int =
    SafetyRules.allowedTarget(setup, doneness.targetC + degrees(doneness, lessons))
}
