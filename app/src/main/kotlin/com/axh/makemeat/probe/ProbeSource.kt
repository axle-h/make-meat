package com.axh.makemeat.probe

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

enum class Link(val label: String) {
  STOPPED("Not connected"),
  NO_PERMISSION("Needs permission to find the probe"),
  BLUETOOTH_OFF("Bluetooth is off"),
  SEARCHING("Looking for the probe"),
  CONNECTING("Connecting"),
  CONNECTED("Connected"),
}

class Notification(val uuid: String, val hex: String)

/** Where readings come from: the real probe, or a replay in the debug build. It can only be listened to. */
interface ProbeSource {
  val link: StateFlow<Link>
  val notifications: SharedFlow<Notification>
  val rssi: StateFlow<Int?>
  fun start()
  fun stop()
}

/** The time everything is recorded with. A replay can run it faster. */
interface AppClock {
  fun wall(): Long
  fun mono(): Long
  val speed: Int
}

object DeviceClock : AppClock {
  override fun wall() = System.currentTimeMillis()
  override fun mono() = android.os.SystemClock.elapsedRealtime()
  override val speed = 1
}
