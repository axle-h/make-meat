package com.axh.makemeat.core

import kotlinx.serialization.Serializable

@Serializable
enum class Stage(val label: String) {
  HEATING("In the oven"),
  RESTING("Resting"),
  READY("Ready"),
  FINISHED("Finished"),
}

/** Where a cook is, worked out from its steps. Undo cancels the last step instead of deleting it. */
class Session(records: List<StepRecord>) {
  data class Span(val inOven: Boolean, val from: Long, val until: Long?)

  /** Steps still in effect, starting with [Step.START]. */
  val active: List<StepRecord>

  /** Ready was undone, so it must not be set again automatically until the meat goes back in. */
  val readyDeclined: Boolean

  init {
    val stack = ArrayList<StepRecord>()
    var declined = false
    for (r in records) when (r.step) {
      Step.PROBE_OK -> {}
      Step.UNDO -> if (stack.size > 1) {
        if (stack.removeAt(stack.lastIndex).step == Step.READY) declined = true
      }
      Step.START -> if (stack.isEmpty()) stack += r
      else -> if (stack.isNotEmpty() && r.step in allowed(stage(stack.last().step))) {
        stack += r
        if (r.step == Step.BACK_IN) declined = false
      }
    }
    active = stack
    readyDeclined = declined
  }

  val stage: Stage = active.lastOrNull()?.let { stage(it.step) } ?: Stage.HEATING
  val startedAt: Long? = active.firstOrNull()?.wall
  val stageSince: Long? = active.lastOrNull()?.wall
  val canUndo: Boolean = active.size > 1
  val lastOut: StepRecord? = active.lastOrNull { it.step == Step.OUT }

  val spans: List<Span> = buildList {
    for (s in active) when (s.step) {
      Step.START -> add(Span(true, s.wall, null))
      Step.OUT, Step.BACK_IN -> {
        add(removeAt(lastIndex).copy(until = s.wall))
        add(Span(s.step == Step.BACK_IN, s.wall, null))
      }
      Step.FINISH -> add(removeAt(lastIndex).copy(until = s.wall))
      else -> {}
    }
  }

  companion object {
    private fun stage(step: Step) = when (step) {
      Step.OUT -> Stage.RESTING
      Step.READY -> Stage.READY
      Step.FINISH -> Stage.FINISHED
      else -> Stage.HEATING
    }

    fun allowed(stage: Stage): Set<Step> = when (stage) {
      Stage.HEATING -> setOf(Step.OUT, Step.FINISH)
      Stage.RESTING -> setOf(Step.BACK_IN, Step.READY, Step.FINISH)
      Stage.READY -> setOf(Step.BACK_IN, Step.FINISH)
      Stage.FINISHED -> emptySet()
    }
  }
}
