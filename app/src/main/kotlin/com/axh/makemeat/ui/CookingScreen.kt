package com.axh.makemeat.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.view.WindowManager
import com.axh.makemeat.MakeMeatApp
import com.axh.makemeat.core.Stage
import com.axh.makemeat.core.Step
import com.axh.makemeat.core.StepSource
import com.axh.makemeat.core.Wording
import kotlin.math.roundToInt

@Composable
fun CookingScreen(app: MakeMeatApp, onBack: () -> Unit, onFinished: (Long) -> Unit) {
  val cook by app.cooks.active.collectAsStateWithLifecycle()
  val live by app.cooks.live.collectAsStateWithLifecycle()
  var shown by rememberSaveable { mutableLongStateOf(0) }
  var confirm by remember { mutableStateOf(false) }
  val activity = LocalActivity.current
  DisposableEffect(Unit) {
    // Propped up in the kitchen, the number should stay visible.
    activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
  }
  LaunchedEffect(cook?.id) {
    val id = cook?.id
    if (id != null) shown = id
    else { app.cooks.awaitRestored(); if (app.cooks.active.value == null) { if (shown != 0L) onFinished(shown) else onBack() } }
  }
  val c = cook ?: return
  val a = c.assessment
  val setup = c.record.setup
  fun step(s: Step, source: StepSource = StepSource.TAPPED) { app.cooks.step(s, source) }
  fun finish() { if (setup.mustCookThrough && !a.measuredSafe) confirm = true else step(Step.FINISH) }

  if (confirm) AlertDialog(
    { confirm = false },
    confirmButton = { TextButton({ confirm = false; step(Step.FINISH) }) { Text("Finish anyway") } },
    dismissButton = { TextButton({ confirm = false }) { Text("Keep going") } },
    title = { Text("Not measured as safe") },
    text = { Text("The middle has not been measured for the full UK safe time (70 °C for 2 minutes, or the same at another temperature).") },
  )

  Page(
    setup.cut.label, onBack,
    actions = { if (a.session.canUndo) TextButton({ step(Step.UNDO) }) { Text("Undo") } },
    bottom = {
      Surface(tonalElevation = 3.dp) {
        Column(Modifier.navigationBarsPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
          when (a.stage) {
            Stage.HEATING -> { BigButton("It's out") { step(Step.OUT) }; TextButton(::finish) { Text("Finish without resting") } }
            // The next step is whichever the meat needs.
            Stage.RESTING -> if (a.putBackMinutes != null) {
              BigButton("It's back in") { step(Step.BACK_IN) }; TextButton(::finish) { Text("Finish") }
            } else {
              BigButton("Finish", onClick = ::finish); TextButton({ step(Step.BACK_IN) }) { Text("It's back in the oven") }
            }
            else -> { BigButton("Finish", onClick = ::finish); TextButton({ step(Step.BACK_IN) }) { Text("It's back in the oven") } }
          }
        }
      }
    },
  ) {
    item {
      Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val now = a.current?.takeIf { a.timeline.lostSince == null }
        Text(
          now?.let { "${it.roundToInt()}°" } ?: "–",
          Modifier.semantics { contentDescription = now?.let { Wording.degrees(it) } ?: "No temperature" },
          fontSize = 128.sp, lineHeight = 136.sp, fontWeight = FontWeight.Medium,
        )
        Text(a.stage.label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
          Wording.headline(setup, a), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
          style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center,
        )
        Text(Wording.detail(setup, a), textAlign = TextAlign.Center)
      }
    }
    if (a.timeline.lostSince != null) item { Attention("${live.link.label}. Move the phone closer to the box. Time without readings does not count as safe.") }
    if (a.timeline.slippedAt != null) item {
      Attention(
        "The probe heated up faster than meat can. Check that its tip is still in the middle. Until you do, nothing counts as safe.",
        "Probe is fine", { step(Step.PROBE_OK) },
      )
    }
    a.suggestion?.takeIf { a.timeline.slippedAt == null }?.let { s ->
      item {
        if (s == Step.OUT) Attention("The temperature is falling. Did you take it out?", "Yes, it's out", { step(Step.OUT, StepSource.SUGGESTED) })
        else Attention("It is heating up again. Is it back in the oven?", "Yes, it's back in", { step(Step.BACK_IN, StepSource.SUGGESTED) })
      }
    }
    item {
      Panel(if (setup.mustCookThrough) "Food safety" else "Pink in the middle") {
        if (setup.mustCookThrough) {
          val f = a.timeline.hold.coerceIn(0.0, 1.0)
          LinearProgressIndicator({ f.toFloat() }, Modifier.fillMaxWidth().semantics { contentDescription = "UK safe time" })
          Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text("UK safe time"); Text("${(f * 100).toInt()}%")
          }
        }
        Text(Wording.holdNote(setup, a), color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
    item { Panel { CookChart(setup, a.session, a.timeline) } }
    item {
      Panel {
        Labelled("Time so far", Wording.duration(((a.now - (a.session.startedAt ?: a.now)) / 60_000).toInt()))
        Labelled("Target", "${setup.doneness?.let { "${it.label}, " } ?: ""}${setup.targetC} °C")
        Labelled("Oven", "${setup.ovenC} °C")
        Labelled("Weight", weight(setup.weightGrams))
        live.probeBattery?.let { Labelled("Probe battery", "$it%") }
        live.boxBattery?.let { Labelled("Box battery", "$it%") }
        if (setup.notes.isNotEmpty()) Text(setup.notes)
      }
    }
  }
}
