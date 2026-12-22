package com.axh.makemeat.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionTest {
  private fun session(vararg s: Step) = Session(s.mapIndexed { i, step -> StepRecord(i * 1000L, i * 1000L, step) })

  @Test fun `follows every stage`() {
    val steps = listOf(Step.START to Stage.HEATING, Step.OUT to Stage.RESTING, Step.BACK_IN to Stage.HEATING, Step.OUT to Stage.RESTING, Step.READY to Stage.READY, Step.FINISH to Stage.FINISHED)
    for (n in 1..steps.size) assertEquals(steps[n - 1].second, session(*steps.take(n).map { it.first }.toTypedArray()).stage)
  }

  @Test fun `every step can be undone`() {
    assertEquals(Stage.HEATING, session(Step.START, Step.OUT, Step.UNDO).stage)
    assertEquals(Stage.RESTING, session(Step.START, Step.OUT, Step.BACK_IN, Step.UNDO).stage)
    assertEquals(Stage.HEATING, session(Step.START, Step.FINISH, Step.UNDO).stage)
    assertEquals(Stage.HEATING, session(Step.START, Step.UNDO, Step.UNDO).stage)
    val ready = session(Step.START, Step.OUT, Step.READY, Step.UNDO)
    assertEquals(Stage.RESTING, ready.stage)
    assertTrue(ready.readyDeclined)
  }

  @Test fun `ignores steps that make no sense`() {
    assertEquals(1, session(Step.START, Step.BACK_IN, Step.READY).active.size)
  }

  @Test fun `spans join up`() {
    val s = session(Step.START, Step.OUT, Step.BACK_IN, Step.FINISH).spans
    assertEquals(listOf(true, false, true), s.map { it.inOven })
    assertEquals(listOf<Long?>(1000, 2000, 3000), s.map { it.until })
  }
}

class AlertTest {
  private fun fullCook(): CookRunner {
    val c = CookRunner(CookSetup("chicken-breast", 180, 74, null, 200), follow = false)
    c.runUntil { c.record.alerts.any { it.kind == AlertKind.TAKE_OUT } }
    return c
  }

  @Test fun `take out repeats until it is answered`() {
    val c = fullCook()
    val first = c.now
    c.runUntil { c.now - first >= 6.5 * 60_000 }
    assertEquals(3, c.record.alerts.count { it.kind == AlertKind.TAKE_OUT })
    c.record = c.record.copy(alerts = c.record.alerts.map { it.copy(answeredAt = c.now) })
    val answered = c.now
    c.runUntil { c.now - answered >= 9 * 60_000 }
    assertEquals(3, c.record.alerts.count { it.kind == AlertKind.TAKE_OUT })
    c.step(Step.OUT)
    c.runUntil { c.last.stage == Stage.READY }
    c.tick()
    assertEquals(1, c.record.alerts.count { it.kind == AlertKind.READY })
  }

  @Test fun `a lost probe is reported after two minutes`() {
    val c = CookRunner(CookSetup("beef-joint", 1500, 57, Doneness.MEDIUM_RARE, 180))
    c.tick()
    val now = c.now
    val lost = c.record.copy(connections = c.record.connections + ConnectionRecord(now, now - c.start, false))
    fun due(seconds: Int) = AlertPolicy.due(lost, Advisor.assess(lost, null, now + seconds * 1000L), false).map { it.kind }
    assertFalse(AlertKind.PROBE_LOST in due(115))
    assertTrue(AlertKind.PROBE_LOST in due(125))
  }

  @Test fun `time when the app was off is not blamed on the probe`() {
    val c = CookRunner(CookSetup("beef-joint", 1500, 57, Doneness.MEDIUM_RARE, 180))
    c.tick()
    fun link(minutes: Int, on: Boolean) = ConnectionRecord(c.now + minutes * 60_000L, c.now - c.start + minutes * 60_000L, on)
    val back = c.record.copy(connections = c.record.connections + link(20, false) + link(21, true))
    fun kinds(minutes: Int) = (c.now + minutes * 60_000L).let { AlertPolicy.due(back, Advisor.assess(back, null, it), false) }.map { it.kind }
    assertFalse(AlertKind.PROBE_QUIET in kinds(22))
    assertTrue(AlertKind.PROBE_QUIET in kinds(37))
  }

  @Test fun `suggests taking out only after a real fall`() {
    val c = CookRunner(CookSetup("beef-joint", 1500, 57, Doneness.MEDIUM_RARE, 180), follow = false)
    c.runUntil { c.now > c.start && c.last.current == 50.0 }
    assertEquals(null, c.last.suggestion)
    c.reading(SimulatedCook.temperatureFrame(48))
    assertEquals(Step.OUT, Advisor.assess(c.record, null, c.now).suggestion)
  }
}

class ExportTest {
  @Test fun `an export rebuilds the same cook`() {
    val c = CookRunner(CookSetup("beef-steak", 250, 57, Doneness.MEDIUM_RARE, 200, notes = "Café, \"quoted\"\nsecond line"))
    c.runUntil { c.now > c.start && c.last.stage == Stage.READY }
    c.step(Step.FINISH)
    val record = c.record.copy(feedback = Feedback(Doneness.MEDIUM, 4, "Good"))
    val bytes = ByteArrayOutputStream().also { Export.write(record, it) }.toByteArray()
    val back = Export.read(ByteArrayInputStream(bytes)).getValue("")
    assertEquals(record, back)
    assertEquals(Estimator().lesson(record), Estimator().lesson(back))
    assertEquals(Timeline(record, c.now).hold, Timeline(back, c.now).hold, 0.0)
  }

  @Test fun `real ids are replaced in every message`() {
    val box = "a1b2c3d4e5f6"
    val probe = "112233445566"
    fun r(hex: String) = RawReading(1, 1, Protocol.NOTIFY, hex)
    val record = CookRecord(CookSetup("beef-steak", 250, 57, null, 200), readings = listOf(r("ff10${probe}11fd"), r("ff01${box.uppercase()}50fd"), r("ff20${box}0101fd")))
    val out = ByteArrayOutputStream().also { Export.write(listOf("a" to record, "b" to record), it) }.toByteArray()
    val back = Export.read(ByteArrayInputStream(out))
    assertEquals(setOf("a", "b"), back.keys)
    assertEquals(listOf("ff1002000000000211fd", "ff0102000000000150fd", "ff200200000000010101fd"), back.getValue("a").readings.map { it.hex })
  }

  @Test fun `reads real captures and writes them back the same`() {
    val water = capture("aibbqlife-hot-water")
    val record = CookRecord(CookSetup("beef-steak", 250, 57, null, 200), readings = water)
    assertEquals(water, Export.hideAddresses(record).readings)
  }
}
