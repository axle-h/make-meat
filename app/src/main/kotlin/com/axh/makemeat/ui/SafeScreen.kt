package com.axh.makemeat.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.material3.TextButton
import com.axh.makemeat.core.Doneness
import com.axh.makemeat.core.SafeFoods
import com.axh.makemeat.core.SafetyRules

@Composable
fun SafeScreen(onBack: () -> Unit) {
  var query by rememberSaveable { mutableStateOf("") }
  val found = SafeFoods.search(query)
  val links = LocalUriHandler.current
  Page("Safe temperatures", onBack) {
    item { OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search for a meat") }, singleLine = true) }
    if (query.isBlank()) item {
      Panel("Cooked all the way through") {
        Text("The middle has to stay at one of these for the whole time.")
        for (p in SafetyRules.fsa) Labelled("${p.celsius} °C", if (p.seconds >= 60) "${p.seconds / 60} min" else "${p.seconds} seconds")
        Text(
          "The app takes 1 °C off every reading first, because the probe only sends whole degrees. Time at different temperatures is added up.",
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    items(found.size, { found[it].name }) { i ->
      val f = found[i]
      Panel(f.name) {
        Text(f.advice)
        Labelled("UK", if (f.through) "70 °C for 2 min, or the same" else "Sear the outside")
        f.us?.let { Labelled("US minimum", "${it.celsius} °C${if (it.note.startsWith("then")) ", ${it.note}" else ""}") }
        f.us?.note?.takeIf { it.isNotEmpty() && !it.startsWith("then") }?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
      }
    }
    if (found.isEmpty()) item { Text("Nothing found. If you are not sure, cook it all the way through: 70 °C for 2 minutes.") }
    if (query.isBlank()) {
      item {
        Panel("How pink is it?") {
          for (d in Doneness.entries) Labelled(d.label, d.range)
          Text("For whole cuts of beef and lamb, after resting. This is about taste, not safety. From Aliza Green, Field Guide to Meat (2005).", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      item {
        Panel("Where these come from") {
          TextButton({ links.openUri("https://www.gov.uk/government/publications/cooking-your-food/cooking-your-food") }) { Text("UK Food Standards Agency") }
          TextButton({ links.openUri("https://www.foodsafety.gov/food-safety-charts/safe-minimum-internal-temperatures") }) { Text("US FoodSafety.gov (reviewed November 2024)") }
        }
      }
    }
  }
}
