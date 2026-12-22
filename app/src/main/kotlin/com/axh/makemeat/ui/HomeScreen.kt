package com.axh.makemeat.ui

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.Manifest.permission.POST_NOTIFICATIONS
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.axh.makemeat.MakeMeatApp
import com.axh.makemeat.R
import com.axh.makemeat.cook.Live
import com.axh.makemeat.core.Wording
import com.axh.makemeat.data.cookSetup
import com.axh.makemeat.probe.Link
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
  app: MakeMeatApp,
  debugMenu: List<Pair<String, () -> Unit>>,
  onNew: () -> Unit,
  onCook: () -> Unit,
  onSafe: () -> Unit,
  onPast: (Long) -> Unit,
) {
  val live by app.cooks.live.collectAsStateWithLifecycle()
  val active by app.cooks.active.collectAsStateWithLifecycle()
  val rows by remember { app.dao.watchAll() }.collectAsStateWithLifecycle(emptyList())
  val past = rows.filter { it.finishedAt != null }
  var menu by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  val context = LocalContext.current

  Page(
    appName,
    actions = {
      IconButton({ menu = true }) { Icon(painterResource(R.drawable.ic_more), "More") }
      DropdownMenu(menu, { menu = false }) {
        DropdownMenuItem({ Text("Share all cooks") }, { menu = false; scope.launch { shareCooks(context, null) } }, enabled = past.isNotEmpty())
        for ((name, run) in debugMenu) DropdownMenuItem({ Text(name) }, { menu = false; run() })
      }
    },
  ) {
    item { LiveTemperature(live) }
    item { PermissionCard(app, live.link) }
    if (live.lowBattery) item { Attention("The probe or box battery is low. Charge it before a long cook.") }
    item {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (active != null) BigButton("Back to your ${active!!.record.setup.cut.meat.lowercase()}", onClick = onCook)
        else BigButton("Start cooking", enabled = live.link != Link.NO_PERMISSION, onClick = onNew)
        OutlinedButton(onSafe, Modifier.fillMaxWidth()) { Text("Safe temperatures") }
      }
    }
    item { Text("Past cooks", style = MaterialTheme.typography.titleMedium) }
    if (past.isEmpty()) item { Text("Finished cooks appear here. Each one makes the next estimate better.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    items(past.size, { past[it].id }) { i ->
      val row = past[i]
      val setup = row.cookSetup
      ListItem(
        headlineContent = { Text(setup.cut.label) },
        supportingContent = { Text("${dateTime(row.startedAt)} · ${weight(setup.weightGrams)} · ${setup.doneness?.label ?: "${setup.targetC} °C"}") },
        modifier = Modifier.clickable { onPast(row.id) },
      )
    }
  }
}

@Composable
fun LiveTemperature(live: Live) {
  Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(
      live.celsius?.let { "${it.roundToInt()}°" } ?: "–",
      Modifier.semantics { contentDescription = live.celsius?.let { Wording.degrees(it) } ?: "No temperature" },
      fontSize = 128.sp, lineHeight = 136.sp, fontWeight = FontWeight.Medium,
    )
    val state = if (live.link == Link.CONNECTED && live.celsius == null) "Connected. Take the probe out of its box." else live.link.label
    Text(state, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    val battery = listOfNotNull(live.probeBattery?.let { "Probe $it%" }, live.boxBattery?.let { "Box $it%" }).joinToString(" · ")
    if (battery.isNotEmpty()) Text(battery, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

@Composable
private fun PermissionCard(app: MakeMeatApp, link: Link) {
  val activity = LocalActivity.current
  val context = LocalContext.current
  fun missing() = listOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT, POST_NOTIFICATIONS).filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
  var needed by remember(link) { mutableStateOf(missing()) }
  var refused by remember { mutableStateOf(false) }
  val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
    needed = missing()
    // Android stops asking after two refusals, and then only the settings page helps.
    refused = needed.any { p -> activity?.shouldShowRequestPermissionRationale(p) == false }
    app.cooks.retryProbe()
  }
  val turnOn = rememberLauncherForActivityResult(StartActivityForResult()) { }
  when {
    needed.isNotEmpty() -> Attention(
      if (POST_NOTIFICATIONS in needed && needed.size == 1) "Allow notifications, so you hear when to take the meat out."
      else "MAKE Meat needs to find nearby devices to read your probe, and notifications to tell you when it is done.",
      if (refused) "Open settings" else "Allow",
      onClick = {
        if (refused) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        else ask.launch(needed.toTypedArray())
      },
    )
    link == Link.BLUETOOTH_OFF -> Attention("Bluetooth is off.", "Turn on", { turnOn.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) })
  }
}
