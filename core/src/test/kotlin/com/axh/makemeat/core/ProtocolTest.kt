package com.axh.makemeat.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

fun capture(name: String) = Export.parseLines(File(System.getProperty("captures"), "$name.jsonl").readText())

class ProtocolTest {
  private val id = "a1b2c3d4e5f6"
  private val mac = "A1:B2:C3:D4:E5:F6"
  private fun frame(kind: String, body: String) = Protocol.decode("ff$kind$id${body}fd")

  @Test fun `decodes frames built from the vendor app`() {
    assertEquals(Frame.Temperature(mac, 70.0), frame("10", "46"))
    assertEquals(Frame.ProbeBattery(mac, 90), frame("11", "5a"))
    assertEquals(Frame.Group(mac, 1, 90, 70.2, 180.0), frame("21", "015a1b6c00b4"))
    assertEquals(Frame.BoxBattery(90), frame("21", "005a00000000"))
    assertEquals(Frame.Connection(mac, 2, true), frame("20", "0201"))
    assertEquals(Frame.DisplayUnit(false), frame("d4", "02"))
    assertEquals(Frame.TargetSet(mac, 70, true), frame("d2", "4601"))
  }

  @Test fun `rejects bad frames`() {
    val good = "ff10${id}46fd"
    for (bad in listOf("", "ff", good.dropLast(2), "00" + good.drop(2), "ff99${id}46fd", "ff21${id}015afd", "zz")) {
      assertNull(bad, Protocol.decode(bad))
    }
  }

  @Test fun `replays real captures`() {
    val undocked = capture("aibbqlife-undocked").map { Protocol.decode(it.hex) }
    assertEquals(13, undocked.size)
    assertEquals(listOf(17.0, 17.0, 18.0, 19.0), undocked.filterIsInstance<Frame.Temperature>().map { it.celsius })
    assertEquals(listOf(100, 100, 90), undocked.filterIsInstance<Frame.ProbeBattery>().map { it.percent })
    assertEquals(2, capture("aibbqlife-docked").count { Protocol.decode(it.hex) == Frame.BoxBattery(80) })
    val water = capture("aibbqlife-hot-water").map { Protocol.decode(it.hex) }
    assertEquals(96, water.size)
    assertFalse(null in water)
    val temps = water.filterIsInstance<Frame.Temperature>().map { it.celsius }
    assertEquals(listOf(17.0, 79.0, 22.0), listOf(temps.first(), temps.max(), temps.last()))
  }

  @Test fun `battery is smoothed`() {
    val b = BatterySmoother()
    capture("aibbqlife-hot-water").forEach { r ->
      (Protocol.decode(r.hex) as? Frame.ProbeBattery)?.let { b.add(r.wall, it.percent) }
    }
    assertEquals(70, b.percent)
  }

  /** The most important rule of the project: nothing may write a value to the probe. */
  @Test fun `no source file can write to the probe`() {
    val root = File(System.getProperty("sources"))
    val sources = listOf("app/src", "core/src/main").flatMap { File(root, it).walk().filter { f -> f.extension == "kt" } }
    assertFalse(sources.isEmpty())
    for (f in sources) assertFalse(f.path, f.readText().contains("writeCharacteristic"))
  }
}
