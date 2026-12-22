package com.axh.makemeat.core

import kotlin.math.max
import kotlin.math.roundToInt

/** The short sentences shared by the screens and the notification. */
object Wording {
  fun degrees(celsius: Double?) = celsius?.let { "${it.roundToInt()} °C" } ?: "– °C"

  /** What is happening now, or what to do. */
  fun headline(setup: CookSetup, a: Assessment): String = when (a.stage) {
    Stage.HEATING -> when {
      a.takeOut -> "Take it out now"
      else -> timeLeft(a) ?: if (a.estimate != null && a.estimate.takeOut == null) "Not on course for ${setup.targetC} °C" else "Still learning"
    }
    Stage.RESTING -> when {
      a.putBackMinutes != null -> if (a.putBackMinutes > 0) "Put it back for about ${a.putBackMinutes} min" else "Put it back in the oven"
      a.overshooting -> "Cut it now, it is getting too done"
      else -> "Let it rest"
    }
    Stage.READY -> "Ready"
    Stage.FINISHED -> "Finished"
  }

  fun detail(setup: CookSetup, a: Assessment): String = when (a.stage) {
    Stage.HEATING -> when {
      a.takeOut && (a.current ?: 0.0) >= setup.targetC -> "It has reached ${setup.targetC} °C"
      a.takeOut -> "It should reach ${setup.targetC} °C while it rests"
      a.estimate?.useful == true -> "Until it should come out, for ${setup.targetC} °C after resting"
      a.estimate != null && a.estimate.takeOut == null -> "At this rate it will stay below the target. Is the oven hot enough?"
      else -> "An estimate appears once the curve is clear enough"
    }
    Stage.RESTING -> when {
      a.putBackMinutes != null -> "It is not on course for ${setup.targetC} °C"
      a.estimate != null -> "Should peak at about ${a.estimate.peak.roundToInt()} °C. The target is ${setup.targetC} °C."
      else -> "The target is ${setup.targetC} °C"
    }
    Stage.READY -> when {
      a.measuredSafe -> "Reached the target and the UK safe time"
      else -> "Reached the target"
    }
    Stage.FINISHED -> ""
  }

  fun timeLeft(a: Assessment): String? {
    val e = a.estimate?.takeIf { it.useful } ?: return null
    val low = round(max(0L, e.takeOutLow!! - a.now) / 60_000.0)
    val high = max(round(max(0L, e.takeOutHigh!! - a.now) / 60_000.0), 1)
    return when {
      low == high -> "About ${duration(high)} left"
      low == 0 -> "Up to ${duration(high)} left"
      high < 60 -> "$low to $high min left"
      else -> "${duration(low)} to ${duration(high)} left"
    }
  }

  /** Nearest 5 minutes when it is far off, because anything finer would be a false promise. */
  private fun round(minutes: Double) = if (minutes > 20) (minutes / 5).roundToInt() * 5 else minutes.roundToInt()

  fun duration(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60}"
  }

  fun holdNote(setup: CookSetup, a: Assessment): String = when {
    !setup.mustCookThrough && setup.targetC < setup.cut.us.celsius ->
      "Below the US minimum of ${setup.cut.us.celsius} °C. The UK allows pink whole cuts if all of the outside is seared."
    !setup.mustCookThrough -> "Sear all of the outside."
    a.measuredSafe -> "Safe: the middle was measured for the full UK time."
    else -> "Not measured as safe yet"
  }
}
