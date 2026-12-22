package com.axh.makemeat.core

import kotlin.math.ln

/** A made-up piece of meat that reacts to the steps of a cook. For tests and for trying the app without a probe. */
class SimulatedCook(
  private val setup: CookSetup,
  private val truth: HeatParameters = typical(setup),
  private val startC: Double = if (setup.fromFridge) 5.0 else 9.0,
) {
  /** The probe's reading at [at], given what has been done to the meat so far. */
  fun temperature(steps: List<StepRecord>, at: Long): Double {
    val meat = Meat(setup.cut.shape, startC)
    for (span in Session(steps).spans) {
      var t = span.from
      val end = minOf(at, span.until ?: at)
      while (t < end) {
        val dt = minOf(STEP_MS, end - t)
        meat.step(dt / 1000.0, truth, span.inOven, setup.ovenC.toDouble())
        t += dt
      }
    }
    return meat.core
  }

  companion object {
    private const val STEP_MS = 10_000L
    const val PROBE_ID = "020000000002"
    const val BOX_ID = "020000000001"

    fun typical(setup: CookSetup, slowness: Double = 0.15, oven: Double = -0.2, wetness: Double = 0.2): HeatParameters {
      val b = Priors.base(setup).mean
      return HeatParameters(doubleArrayOf(b[0] + slowness, b[1] + oven, b[2] - 0.03, b[3] + wetness, ln(0.45)))
    }

    fun temperatureFrame(celsius: Int) = "ff10$PROBE_ID%02xfd".format(celsius.coerceIn(0, 255))
    fun probeBatteryFrame(percent: Int) = "ff11$PROBE_ID%02xfd".format(percent)
    fun boxBatteryFrame(percent: Int) = "ff01$BOX_ID%02xfd".format(percent)
  }
}
