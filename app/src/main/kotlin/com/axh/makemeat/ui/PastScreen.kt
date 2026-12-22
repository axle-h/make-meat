package com.axh.makemeat.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.axh.makemeat.MakeMeatApp
import com.axh.makemeat.R
import com.axh.makemeat.app
import com.axh.makemeat.core.CookRecord
import com.axh.makemeat.core.Doneness
import com.axh.makemeat.core.Estimator
import com.axh.makemeat.core.Export
import com.axh.makemeat.core.Feedback
import com.axh.makemeat.core.Session
import com.axh.makemeat.core.Step
import com.axh.makemeat.core.Timeline
import com.axh.makemeat.core.Wording
import com.axh.makemeat.data.record
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PastScreen(app: MakeMeatApp, id: Long, onBack: () -> Unit, onReopened: () -> Unit) {
  var record by remember { mutableStateOf<CookRecord?>(null) }
  var deleting by remember { mutableStateOf(false) }
  var table by remember { mutableStateOf(false) }
  val active by app.cooks.active.collectAsStateWithLifecycle()
  val scope = rememberCoroutineScope()
  val context = LocalContext.current
  LaunchedEffect(id) { record = app.dao.cook(id)?.let { app.dao.record(it) }; if (record == null) onBack() }
  val r = record ?: return
  val session = remember(r.steps) { Session(r.steps) }
  val start = session.startedAt ?: 0
  val end = session.stageSince ?: start
  val timeline = remember(r.readings) { Timeline(r, end) }

  fun save(f: Feedback) { record = r.copy(feedback = f); app.cooks.saveFeedback(id, f) }

  if (deleting) AlertDialog(
    { deleting = false },
    confirmButton = { TextButton({ app.cooks.delete(id); onBack() }) { Text("Delete") } },
    dismissButton = { TextButton({ deleting = false }) { Text("Keep") } },
    title = { Text("Delete this cook?") },
    text = { Text("Its readings are removed for good, and estimates no longer learn from it.") },
  )

  Page(
    r.setup.cut.label, onBack,
    actions = { IconButton({ scope.launch { shareCooks(context, id) } }) { Icon(painterResource(R.drawable.ic_share), "Share") } },
  ) {
    item {
      Panel(dateTime(start)) {
        Labelled("Target", "${r.setup.doneness?.let { "${it.label}, " } ?: ""}${r.setup.targetC} °C")
        Labelled("Highest", Wording.degrees(timeline.samples.filter { it.at >= start && it.trusted }.maxOfOrNull { it.celsius }))
        Labelled("Total time", Wording.duration(((end - start) / 60_000).toInt()))
        Labelled("Weight", weight(r.setup.weightGrams))
        Labelled("Oven", "${r.setup.oven.label}, ${r.setup.ovenC} °C")
        if (r.setup.mustCookThrough) Labelled("UK safe time", if (timeline.safeHoldMeasured) "Measured" else "Not measured")
        if (r.setup.notes.isNotEmpty()) Text(r.setup.notes)
      }
    }
    item {
      Panel {
        CookChart(r.setup, session, timeline)
        TextButton({ table = !table }) { Text(if (table) "Hide readings" else "Show readings") }
        if (table) {
          val every = maxOf(1, (end - start) / 60_000 / 24)
          for (m in 0..(end - start) / 60_000 step every) {
            val t = start + m * 60_000
            val gone = timeline.gaps.any { t in it }
            Labelled(Wording.duration(m.toInt()), if (gone) "no reading" else Wording.degrees(timeline.samples.lastOrNull { it.at <= t }?.celsius))
          }
        }
      }
    }
    item {
      Panel("How it turned out") {
        if (r.setup.doneness != null) {
          Text("You asked for ${r.setup.doneness!!.label.lowercase()}. What did you get?")
          Chips(Doneness.entries, r.feedback?.achieved, { it.label }) { save((r.feedback ?: Feedback()).copy(achieved = it)) }
        }
        Text("How good was it?")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
          for (n in 1..5) IconButton({ save((r.feedback ?: Feedback()).copy(quality = n)) }) {
            Icon(painterResource(if (n <= (r.feedback?.quality ?: 0)) R.drawable.ic_star else R.drawable.ic_star_empty), "$n of 5", tint = MaterialTheme.colorScheme.primary)
          }
        }
        OutlinedTextField(r.feedback?.text ?: "", { save((r.feedback ?: Feedback()).copy(text = it)) }, Modifier.fillMaxWidth(), label = { Text("Notes for next time") })
      }
    }
    item { Accuracy(r, session, start) }
    item {
      Panel("Steps") {
        for (s in session.active) Labelled(s.step.label, clockTime(s.wall))
      }
    }
    item {
      Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        // Finishing can be undone for a while, but not once something else is cooking.
        if (active == null && app.clock.wall() - end < 2 * 3_600_000L) {
          OutlinedButton({ scope.launch { if (app.cooks.reopen(id).await()) onReopened() } }) { Text("Undo finish") }
        }
        OutlinedButton({ deleting = true }) { Text("Delete") }
      }
    }
  }
}

@Composable
private fun Accuracy(r: CookRecord, session: Session, start: Long) {
  val out = session.active.firstOrNull { it.step == Step.OUT } ?: return
  Panel("Predicted and actual") {
    Labelled("Taken out after", Wording.duration(((out.wall - start) / 60_000).toInt()))
    var any = false
    for (percent in listOf(50, 75)) {
      val at = start + (out.wall - start) * percent / 100
      val p = r.predictions.lastOrNull { it.wall <= at && it.takeOut != null } ?: continue
      any = true
      val miss = ((p.takeOut!! - out.wall) / 60_000.0).roundToInt()
      Labelled("Predicted at $percent%", "${Wording.duration(((p.takeOut!! - start) / 60_000).toInt())} (${if (miss == 0) "exact" else "${Wording.duration(abs(miss))} ${if (miss > 0) "late" else "early"}"})")
    }
    if (!any) Text("There was no prediction for this cook.")
    r.predictions.lastOrNull { it.wall <= out.wall && it.peakC != null }?.let { Labelled("Predicted peak", Wording.degrees(it.peakC)) }
    Estimator.carryOver(r)?.let { Labelled("Rose while resting", Wording.degrees(it)) }
  }
}

/** Shares one cook, or all of them as a backup. Bluetooth ids are replaced on the way out. */
suspend fun shareCooks(context: Context, id: Long?) {
  val dao = context.app.dao
  val file = withContext(Dispatchers.IO) {
    val day = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneId.systemDefault())
    val rows = if (id == null) dao.all().filter { it.finishedAt != null } else listOfNotNull(dao.cook(id))
    val cooks = rows.map { (if (id == null) "${day.format(Instant.ofEpochMilli(it.startedAt))}-${it.id}" else "") to dao.record(it) }
    val name = if (id == null) "make-meat-all" else "make-meat-${cooks.single().second.setup.cutId}-${day.format(Instant.ofEpochMilli(rows.single().startedAt))}"
    val folder = File(context.cacheDir, "exports").apply { deleteRecursively(); mkdirs() }
    File(folder, "$name.zip").also { f -> f.outputStream().use { Export.write(cooks, it) } }
  }
  val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
  val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
  send.clipData = android.content.ClipData.newRawUri(null, uri)
  context.startActivity(Intent.createChooser(send, null))
}
