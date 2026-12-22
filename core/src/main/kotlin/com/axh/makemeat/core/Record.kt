package com.axh.makemeat.core

import kotlinx.serialization.Serializable

/** Everything recorded about one cook. All other values are calculated from this. Times are Unix milliseconds. */
@Serializable
data class CookRecord(
  val setup: CookSetup,
  val appVersion: String = "",
  val rulesVersion: Int = SafetyRules.VERSION,
  val readings: List<RawReading> = emptyList(),
  val connections: List<ConnectionRecord> = emptyList(),
  val steps: List<StepRecord> = emptyList(),
  val predictions: List<PredictionRecord> = emptyList(),
  val alerts: List<AlertRecord> = emptyList(),
  val feedback: Feedback? = null,
)

@Serializable
enum class OvenType(val label: String, internal val effectiveness: Double) {
  FAN("Fan oven", 0.95),
  CONVENTIONAL("Conventional oven", 0.87),
  BARBECUE("Barbecue", 0.85),
}

@Serializable
data class CookSetup(
  val cutId: String,
  val weightGrams: Int,
  /** The temperature the middle should peak at. */
  val targetC: Int,
  /** Only for cuts that may be pink. */
  val doneness: Doneness? = null,
  val ovenC: Int,
  val oven: OvenType = OvenType.FAN,
  val rolledOrStuffed: Boolean = false,
  val boneIn: Boolean = false,
  val fromFridge: Boolean = false,
  val notes: String = "",
) {
  val cut: Cut get() = Cuts.byId(cutId)

  /** A rolled or stuffed joint has outside surfaces in the middle, so it is never treated as a whole cut. */
  val mustCookThrough: Boolean get() = !cut.mayBePink || rolledOrStuffed
}

/** One notification, exactly as received. [mono] is time since boot, which a clock change cannot move. */
@Serializable
data class RawReading(
  val wall: Long,
  val mono: Long,
  val uuid: String,
  val hex: String,
  /** Received before the cook began and still current when it did. */
  val held: Boolean = false,
)

@Serializable
data class ConnectionRecord(val wall: Long, val mono: Long, val connected: Boolean, val rssi: Int? = null)

@Serializable
enum class Step { START, OUT, BACK_IN, READY, FINISH, UNDO, PROBE_OK }

@Serializable
enum class StepSource { TAPPED, NOTIFICATION, SUGGESTED, MEASURED }

@Serializable
data class StepRecord(val wall: Long, val mono: Long, val step: Step, val source: StepSource = StepSource.TAPPED)

@Serializable
data class PredictionRecord(
  val wall: Long,
  val model: Int,
  val stage: Stage,
  val temperatureC: Double,
  val takeOutLow: Long? = null,
  val takeOut: Long? = null,
  val takeOutHigh: Long? = null,
  val peakLowC: Double? = null,
  val peakC: Double? = null,
  val peakHighC: Double? = null,
  val putBackMinutes: Int? = null,
  val parameters: List<Double> = emptyList(),
)

@Serializable
enum class AlertKind { TAKE_OUT, PUT_BACK, READY, OVERSHOOT, PROBE_LOST, PROBE_QUIET, PROBE_SLIPPED, LOW_BATTERY }

@Serializable
data class AlertRecord(val wall: Long, val kind: AlertKind, val text: String = "", val answeredAt: Long? = null)

@Serializable
data class Feedback(val achieved: Doneness? = null, val quality: Int? = null, val text: String = "")
