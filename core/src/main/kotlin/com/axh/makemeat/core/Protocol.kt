package com.axh.makemeat.core

/** The probe's messages, as described in PROTOCOL.md. Decoding only: nothing here can build a command. */
sealed interface Frame {
  data class BoxBattery(val percent: Int) : Frame
  data class Temperature(val probeId: String, val celsius: Double) : Frame
  data class ProbeBattery(val probeId: String, val percent: Int) : Frame
  data class Connection(val probeId: String, val index: Int?, val connected: Boolean) : Frame
  data class Group(val probeId: String, val index: Int, val percent: Int, val celsius: Double, val ambient: Double) : Frame
  data class TargetSet(val probeId: String, val target: Int, val celsius: Boolean) : Frame
  data class DisplayUnit(val celsius: Boolean) : Frame
}

object Protocol {
  const val DEVICE_NAME = "AIBBQLife"
  const val SERVICE = "43f4b114-ca67-48e8-a46f-9a8ffeb7146a"
  const val NOTIFY = "bf83f3f2-399a-414d-9035-ce64ceb3ff67"

  fun decode(data: ByteArray): Frame? {
    if (data.size < 10 || data[0] != 0xFF.toByte() || data.last() != 0xFD.toByte()) return null
    fun u(i: Int) = data[i].toInt() and 0xFF
    val id = (2..7).joinToString(":") { "%02X".format(u(it)) }
    val body = data.size - 9
    return when (u(1)) {
      0x01 -> Frame.BoxBattery(u(8))
      0x02 -> Frame.Connection(id, null, u(8) == 1)
      0x10 -> Frame.Temperature(id, u(8).toDouble())
      0x11 -> Frame.ProbeBattery(id, u(8))
      0x20 -> if (body >= 2) Frame.Connection(id, u(8), u(9) == 1) else null
      0x21 -> when {
        body >= 2 && u(8) == 0 -> Frame.BoxBattery(u(9))
        body >= 6 -> Frame.Group(id, u(8), u(9), (u(10) * 256 + u(11)) / 100.0, (u(12) * 256 + u(13)).toDouble())
        else -> null
      }
      0xD2 -> if (body >= 2) Frame.TargetSet(id, u(8), u(9) == 1 || u(9) == 3) else null
      0xD4 -> Frame.DisplayUnit(u(8) == 1)
      else -> null
    }
  }

  fun decode(hex: String): Frame? = runCatching { decode(hex.hexToByteArray()) }.getOrNull()
}
