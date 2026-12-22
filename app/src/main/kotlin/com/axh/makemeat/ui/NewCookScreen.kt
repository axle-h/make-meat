package com.axh.makemeat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.axh.makemeat.MakeMeatApp
import com.axh.makemeat.R
import com.axh.makemeat.core.CookSetup
import com.axh.makemeat.core.Cuts
import com.axh.makemeat.core.Doneness
import com.axh.makemeat.core.Lesson
import com.axh.makemeat.core.OvenType
import com.axh.makemeat.core.SafetyRules
import com.axh.makemeat.core.TasteAdjustment
import kotlinx.coroutines.launch

@Composable
fun NewCookScreen(app: MakeMeatApp, onBack: () -> Unit, onStarted: () -> Unit) {
  var cutId by rememberSaveable { mutableStateOf(Cuts.all.first().id) }
  var grams by rememberSaveable { mutableStateOf(Cuts.all.first().defaultGrams.toString()) }
  var doneness by rememberSaveable { mutableStateOf(Doneness.MEDIUM_RARE) }
  /** Degrees above or below the usual target for this cut. */
  var change by rememberSaveable { mutableIntStateOf(0) }
  var ovenC by rememberSaveable { mutableIntStateOf(Cuts.all.first().defaultOvenC) }
  var oven by rememberSaveable { mutableStateOf(OvenType.FAN) }
  var rolled by rememberSaveable { mutableStateOf(false) }
  var boneIn by rememberSaveable { mutableStateOf(false) }
  var fridge by rememberSaveable { mutableStateOf(false) }
  var notes by rememberSaveable { mutableStateOf("") }
  var starting by remember { mutableStateOf(false) }
  var lessons by remember { mutableStateOf(emptyList<Lesson>()) }
  LaunchedEffect(Unit) { lessons = app.cooks.lessons() }
  val scope = rememberCoroutineScope()

  val cut = Cuts.byId(cutId)
  val weight = grams.toIntOrNull()?.takeIf { it in 30..20_000 }
  val draft = CookSetup(cutId, weight ?: cut.defaultGrams, 0, null, ovenC, oven, rolled, boneIn, fridge, notes.trim())
  val pink = !draft.mustCookThrough
  val usual = if (pink) TasteAdjustment.target(draft, doneness, lessons) else maxOf(SafetyRules.THROUGH_FLOOR_C, cut.us.celsius)
  val target = SafetyRules.allowedTarget(draft, usual + change)
  val setup = draft.copy(targetC = target, doneness = doneness.takeIf { pink })

  fun choose(id: String) {
    val c = Cuts.byId(id)
    cutId = id
    grams = c.defaultGrams.toString()
    ovenC = c.defaultOvenC
    change = 0
    rolled = false
  }

  Page(
    "New cook", onBack,
    bottom = {
      Surface(tonalElevation = 3.dp) {
        Column(Modifier.navigationBarsPadding().imePadding().padding(16.dp)) {
          BigButton("It's in the oven", enabled = weight != null && !starting) {
            starting = true
            scope.launch { app.cooks.start(setup).await(); onStarted() }
          }
        }
      }
    },
  ) {
    item {
      Panel("Meat") {
        Chips(Cuts.meats, cut.meat, { it }) { if (it != cut.meat) choose(Cuts.of(it).first().id) }
        Chips(Cuts.of(cut.meat), cut, { it.name }) { choose(it.id) }
        OutlinedTextField(
          grams, { grams = it.filter(Char::isDigit).take(5) }, Modifier.fillMaxWidth(),
          label = { Text("Weight") }, suffix = { Text("g") }, singleLine = true, isError = weight == null,
          supportingText = if (weight == null) ({ Text("Enter 30 to 20000 g") }) else null,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        Toggle("Rolled or stuffed", rolled) { rolled = it; change = 0 }
        Toggle("Bone in", boneIn) { boneIn = it }
        Toggle("Straight from the fridge", fridge) { fridge = it }
      }
    }
    item {
      Panel(if (pink) "How you like it" else "Target") {
        if (pink) Chips(Doneness.entries, doneness, { it.label }) { doneness = it; change = 0 }
        Stepper("$target °C", "cooler", "hotter", { change = target - 1 - usual }, { change = target + 1 - usual }, target > SafetyRules.minimumTarget(draft), target < SafetyRules.HIGHEST_C)
        val taste = if (pink) TasteAdjustment.degrees(doneness, lessons) else 0
        if (taste != 0) Text("Moved ${if (taste > 0) "up" else "down"} ${kotlin.math.abs(taste)} °C because of your feedback.")
        Text(
          when {
            !pink -> "This has to be cooked all the way through, so the target cannot go below ${SafetyRules.THROUGH_FLOOR_C} °C. The US minimum is ${cut.us.celsius} °C."
            target < cut.us.celsius -> "Below the US minimum of ${cut.us.celsius} °C. The UK allows pink whole cuts if all of the outside is seared."
            else -> "Sear all of the outside."
          },
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("This is the temperature it should reach after resting.", color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
    item {
      Panel("Oven") {
        Chips(OvenType.entries, oven, { it.label }) { oven = it }
        Stepper("$ovenC °C", "cooler", "hotter", { ovenC -= 5 }, { ovenC += 5 }, ovenC > 60, ovenC < 300)
      }
    }
    item { OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Notes (optional)") }) }
    item { Text("Push the tip of the probe into the middle of the thickest part, away from any bone.", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
  }
}

@Composable
fun <T> Chips(all: List<T>, selected: T?, label: (T) -> String, onClick: (T) -> Unit) {
  FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    for (x in all) FilterChip(x == selected, { onClick(x) }, { Text(label(x)) })
  }
}

@Composable
private fun Stepper(value: String, less: String, more: String, onLess: () -> Unit, onMore: () -> Unit, canLess: Boolean, canMore: Boolean) {
  Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    FilledTonalIconButton(onLess, enabled = canLess) { Icon(painterResource(R.drawable.ic_minus), less) }
    Text(value, style = MaterialTheme.typography.headlineMedium)
    FilledTonalIconButton(onMore, enabled = canMore) { Icon(painterResource(R.drawable.ic_plus), more) }
  }
}

@Composable
private fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
  Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f))
    Switch(on, null, Modifier.padding(vertical = 8.dp))
  }
}
