package com.axh.makemeat

import android.app.Activity
import android.content.Intent
import com.axh.makemeat.probe.BleProbe
import com.axh.makemeat.probe.DeviceClock

/** The real app only ever listens to the real probe. */
object Variant {
  fun clock(app: MakeMeatApp) = DeviceClock
  fun probe(app: MakeMeatApp) = BleProbe(app)
  fun handle(activity: Activity, intent: Intent) {}
  fun menu(activity: Activity): List<Pair<String, () -> Unit>> = emptyList()
}
