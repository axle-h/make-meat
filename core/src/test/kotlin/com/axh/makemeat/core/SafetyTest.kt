package com.axh.makemeat.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyTest {
  @Test fun `every row of the UK table`() {
    val rows = mapOf(60 to 45 * 60, 65 to 10 * 60, 70 to 2 * 60, 75 to 30, 80 to 6)
    assertEquals(rows, SafetyRules.fsa.associate { it.celsius to it.seconds })
    for ((celsius, seconds) in rows) {
      // One degree is taken off, so a reading of exactly 70 does not count as 70.
      assertEquals(seconds, SafetyRules.requiredSeconds(celsius + 1.0))
      assertFalse(seconds == SafetyRules.requiredSeconds(celsius.toDouble()))
      assertFalse(HoldTime().apply { add(celsius + 1.0, seconds - 1.0) }.complete)
      assertTrue(HoldTime().apply { add(celsius + 1.0, seconds.toDouble()) }.complete)
    }
    assertNull(SafetyRules.requiredSeconds(60.0))
    assertFalse(HoldTime().apply { add(60.0, 1e6) }.complete)
  }

  @Test fun `every row of the US chart`() {
    assertEquals(listOf(63, 71, 74, 71, 63, 74), UsMinimums.all.map { it.celsius })
  }

  @Test fun `time at different temperatures adds up`() {
    val h = HoldTime()
    h.add(61.0, 1350.0)
    h.add(71.0, 60.0)
    assertTrue(h.complete)
  }

  @Test fun `only whole beef and lamb may be pink`() {
    assertEquals(setOf("Beef", "Lamb"), Cuts.all.filter { it.mayBePink }.map { it.meat }.toSet())
    for (cut in Cuts.all.filter { "rolled" in it.name.lowercase() || it.us == UsMinimums.minced }) assertFalse(cut.id, cut.mayBePink)
  }

  @Test fun `no setup can go below its floor`() {
    for (cut in Cuts.all) for (rolled in listOf(false, true)) {
      val setup = CookSetup(cut.id, 1000, 0, null, 180, rolledOrStuffed = rolled)
      if (!cut.mayBePink || rolled) {
        assertTrue(setup.mustCookThrough)
        assertEquals(71, SafetyRules.allowedTarget(setup, 40))
      }
    }
  }

  @Test fun `feedback never moves a floor`() {
    val tooDone = List(10) { Lesson("lamb-leg", emptyList(), emptyList(), asked = Doneness.RARE, achieved = Doneness.WELL_DONE) }
    assertEquals(-4, TasteAdjustment.degrees(Doneness.RARE, tooDone))
    val stuffed = CookSetup("lamb-leg", 2000, 71, null, 180, rolledOrStuffed = true)
    for (d in Doneness.entries) assertTrue(TasteAdjustment.target(stuffed, d, tooDone) >= 71)
  }

  @Test fun `every food is found and has a rule`() {
    assertEquals(SafeFoods.all, SafeFoods.search(""))
    assertEquals(listOf("Turkey"), SafeFoods.search("christmas").map { it.name })
    assertTrue(SafeFoods.search("burger").single().through)
    assertEquals(UsMinimums.all.toSet(), SafeFoods.all.mapNotNull { it.us }.toSet())
  }
}

class TimelineTest {
  private val setup = CookSetup("chicken-whole", 1600, 74, null, 180)
  private fun at(minutes: Double) = (minutes * 60_000).toLong()
  private fun temp(minutes: Double, c: Int) = RawReading(at(minutes), at(minutes), Protocol.NOTIFY, SimulatedCook.temperatureFrame(c))
  private fun alive(minutes: Double) = RawReading(at(minutes), at(minutes), Protocol.NOTIFY, SimulatedCook.probeBatteryFrame(70))
  private fun record(vararg r: RawReading, links: List<ConnectionRecord> = emptyList(), steps: List<StepRecord> = emptyList()) =
    CookRecord(setup, readings = r.toList(), connections = links, steps = listOf(StepRecord(at(-5.0), at(-5.0), Step.START)) + steps)

  @Test fun `silence counts only for three minutes`() {
    // 66 needs 10 minutes. One message, then nothing, is worth 3 of them.
    assertEquals(0.3, Timeline(record(temp(0.0, 66)), at(60.0)).hold, 1e-6)
    val heard = (1..5).map { alive(it * 2.0) }.toTypedArray()
    assertTrue(Timeline(record(temp(0.0, 66), *heard), at(10.0)).safeHoldMeasured)
  }

  @Test fun `time without a connection does not count`() {
    val lost = listOf(ConnectionRecord(at(0.5), at(0.5), false), ConnectionRecord(at(5.0), at(5.0), true))
    val t = Timeline(record(temp(0.0, 71), links = lost), at(6.0))
    assertEquals(0.25, t.hold, 1e-6)
    assertEquals(listOf(at(0.5)..at(5.0)), t.gaps)
    assertEquals(at(0.5), Timeline(record(temp(0.0, 71), links = lost), at(2.0)).lostSince)
  }

  @Test fun `a changed phone clock does not add hold time`() {
    val jumped = RawReading(at(2.9), at(0.1), Protocol.NOTIFY, SimulatedCook.probeBatteryFrame(70))
    assertEquals(0.05, Timeline(record(temp(0.0, 71), jumped), at(2.9)).hold, 1e-6)
  }

  @Test fun `heat before the cook does not count`() {
    val r = CookRecord(setup, readings = listOf(temp(-2.5, 71).copy(held = true)), steps = listOf(StepRecord(0, 0, Step.START)))
    assertEquals(0.0, Timeline(r, 0).hold, 1e-6)
  }

  @Test fun `a probe that starts hot from washing is not safe meat`() {
    val start = listOf(StepRecord(0, 0, Step.START))
    val washed = CookRecord(setup, readings = listOf(temp(-0.1, 85).copy(held = true), temp(1.0, 85), temp(2.0, 60), temp(3.0, 8)), steps = start)
    for (m in 0..30) assertEquals(0.0, Timeline(washed, at(m / 10.0)).hold, 0.0)
    // Even if it stayed hot for longer, going cold in the oven shows it was not in the meat.
    val late = washed.copy(readings = listOf(temp(0.0, 85), temp(7.0, 85), temp(8.0, 8)))
    assertEquals(0.0, Timeline(late, at(9.0)).hold, 0.0)
  }

  @Test fun `a probe in hot water is never called safe`() {
    val water = capture("aibbqlife-hot-water")
    val start = StepRecord(water.first().wall, water.first().mono, Step.START)
    val r = CookRecord(setup, readings = water, steps = listOf(start))
    val hot = Timeline(r, start.wall + 150_000)
    assertNotNull(hot.slippedAt)
    assertEquals(0.0, hot.hold, 0.0)
    // Unless the cook says the probe is fine. Then time counts from there.
    val ok = StepRecord(start.wall + 80_000, start.mono + 80_000, Step.PROBE_OK)
    assertTrue(Timeline(r.copy(steps = listOf(start, ok)), start.wall + 150_000).hold > 1)
  }
}
