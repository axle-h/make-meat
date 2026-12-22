package com.axh.makemeat.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.axh.makemeat.core.CookSetup
import com.axh.makemeat.core.Session
import com.axh.makemeat.core.SafetyRules
import com.axh.makemeat.core.Step
import com.axh.makemeat.core.Timeline
import com.axh.makemeat.core.Wording
import kotlin.math.ceil
import kotlin.math.max

val Step.label: String
  get() = when (this) {
    Step.START -> "In"
    Step.OUT -> "Out"
    Step.BACK_IN -> "Back in"
    Step.READY -> "Ready"
    Step.FINISH -> "Finished"
    Step.UNDO -> "Undone"
    Step.PROBE_OK -> "Probe checked"
  }

/** The temperature curve with its target, steps and gaps. Drag across it to read a value. */
@Composable
fun CookChart(setup: CookSetup, session: Session, timeline: Timeline, modifier: Modifier = Modifier) {
  val start = session.startedAt ?: return
  val samples = timeline.samples.filter { it.at >= start || it === timeline.samples.lastOrNull { s -> s.at < start } }
    .map { it.copy(at = max(it.at, start)) }
  val end = max(timeline.now, start + 10 * 60_000)
  val colors = MaterialTheme.colorScheme
  val small = MaterialTheme.typography.labelMedium.copy(color = colors.onSurfaceVariant)
  val measurer = rememberTextMeasurer()
  var touched by remember { mutableStateOf<Float?>(null) }
  // The safe line only means something for meat that must be cooked through.
  val lines = buildList {
    add(setup.targetC.toDouble() to "Target ${setup.targetC} °C")
    val safe = SafetyRules.fsa.first { it.celsius == 70 }
    if (setup.mustCookThrough && setup.targetC > safe.celsius + 5) add(safe.celsius.toDouble() to "UK safe: 70 °C for 2 min")
  }
  val top = ceil((max(lines.maxOf { it.first }, samples.maxOfOrNull { it.celsius } ?: 0.0) + 12) / 20) * 20

  val at = touched
  val readout = at?.let { f ->
    val t = start + ((end - start) * f).toLong()
    val s = samples.lastOrNull { it.at <= t }
    val gone = timeline.gaps.any { t in it }
    "${Wording.duration(((t - start) / 60_000).toInt())}: ${if (gone || s == null) "no reading" else Wording.degrees(s.celsius)}"
  }
  Column(modifier) {
    Text(readout ?: "Temperature in the middle", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
    Canvas(
      Modifier.fillMaxWidth().height(240.dp)
        .semantics {
          contentDescription = "Temperature curve over ${Wording.duration(((end - start) / 60_000).toInt())}, " +
            "from ${Wording.degrees(samples.firstOrNull()?.celsius)} to ${Wording.degrees(samples.lastOrNull()?.celsius)}. Target ${setup.targetC} °C."
        }
        .pointerInput(Unit) {
          val left = 36.dp.toPx()
          fun set(x: Float) { touched = ((x - left) / (size.width - left - 8.dp.toPx())).coerceIn(0f, 1f) }
          awaitEachGesture {
            val down = awaitFirstDown()
            set(down.position.x)
            // Only sideways drags belong to the chart, so the page still scrolls.
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume() }
            if (drag != null) horizontalDrag(drag.id) { set(it.position.x); it.consume() }
            touched = null
          }
        },
    ) {
      val left = 36.dp.toPx()
      val right = size.width - 8.dp.toPx()
      val bottom = size.height - 22.dp.toPx()
      val ceiling = 18.dp.toPx()
      fun x(t: Long) = left + (right - left) * ((t - start).toFloat() / (end - start))
      fun y(c: Double) = (bottom - (bottom - ceiling) * (c / top)).toFloat()

      for (c in 0..top.toInt() step 20) {
        drawLine(colors.outlineVariant, Offset(left, y(c.toDouble())), Offset(right, y(c.toDouble())), 1.dp.toPx())
        val t = measurer.measure("$c", small)
        drawText(t, topLeft = Offset(left - t.size.width - 6.dp.toPx(), y(c.toDouble()) - t.size.height / 2))
      }
      val minutes = (end - start) / 60_000
      val every = listOf(2, 5, 10, 15, 30, 60, 120, 240, 480).first { minutes / it <= 5 || it == 480 }
      for (m in 0..minutes step every.toLong()) {
        val t = measurer.measure(if (every >= 60) "${m / 60} h" else "$m min", small)
        val px = x(start + m * 60_000)
        if (px + t.size.width / 2 <= size.width) drawText(t, topLeft = Offset((px - t.size.width / 2).coerceAtLeast(0f), bottom + 4.dp.toPx()))
      }

      for ((c, name) in lines) {
        drawLine(
          colors.onSurfaceVariant, Offset(left, y(c)), Offset(right, y(c)), 1.5.dp.toPx(),
          pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
        )
        val t = measurer.measure(name, small)
        val at0 = Offset(left + 4.dp.toPx(), y(c) - t.size.height - 1.dp.toPx())
        // Keeps the gridline from running through the words.
        drawRect(colors.surfaceContainer, at0, androidx.compose.ui.geometry.Size(t.size.width.toFloat(), t.size.height.toFloat()))
        drawText(t, topLeft = at0)
      }

      var labelEnd = -1f
      for (s in session.active) if (s.step != Step.START) {
        val px = x(s.wall)
        drawLine(colors.outline, Offset(px, ceiling), Offset(px, bottom), 1.dp.toPx())
        val t = measurer.measure(s.step.label, small)
        val from = (px - t.size.width / 2).coerceIn(left, right - t.size.width)
        if (from > labelEnd) { drawText(t, topLeft = Offset(from, 0f)); labelEnd = from + t.size.width + 4.dp.toPx() }
      }

      // Gaps are left open rather than drawn through.
      val path = Path()
      var open = false
      for ((i, s) in samples.withIndex()) {
        val gap = i > 0 && timeline.gaps.any { it.first >= samples[i - 1].at && it.first < s.at }
        if (!open || gap) path.moveTo(x(s.at), y(s.celsius)) else path.lineTo(x(s.at), y(s.celsius))
        open = true
      }
      val last = samples.lastOrNull()
      val live = timeline.lostSince == null
      if (last != null && live) path.lineTo(x(timeline.now), y(last.celsius))
      drawPath(path, colors.primary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
      if (last != null) {
        val dot = Offset(x(if (live) timeline.now else last.at), y(last.celsius))
        drawCircle(colors.surfaceContainer, 6.dp.toPx(), dot)
        drawCircle(colors.primary, 4.dp.toPx(), dot)
      }

      if (at != null) {
        val px = left + (right - left) * at
        drawLine(colors.onSurface, Offset(px, ceiling), Offset(px, bottom), 1.dp.toPx())
        val t = start + ((end - start) * at).toLong()
        samples.lastOrNull { it.at <= t }?.takeIf { timeline.gaps.none { g -> t in g } }?.let {
          drawCircle(colors.surfaceContainer, 6.dp.toPx(), Offset(px, y(it.celsius)))
          drawCircle(colors.primary, 4.dp.toPx(), Offset(px, y(it.celsius)))
        }
      }
    }
  }
}
