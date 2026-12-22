package com.axh.makemeat.core

import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/** Writes a cook as session.json, readings.jsonl (like tools/captures) and readings.csv. */
object Export {
  const val FORMAT = 1
  private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

  @Serializable
  private data class SessionFile(val format: Int, val app: String = "MAKE Meat", val cook: CookRecord)

  fun write(record: CookRecord, out: OutputStream) = write(listOf("" to record), out)

  /** Each cook goes in its own folder. An empty folder name puts the files at the top. */
  fun write(cooks: List<Pair<String, CookRecord>>, out: OutputStream) {
    ZipOutputStream(out).use { zip ->
      for ((folder, cook) in cooks) {
        val safe = hideAddresses(cook)
        val prefix = if (folder.isEmpty()) "" else "$folder/"
        fun file(name: String, text: String) {
          zip.putNextEntry(ZipEntry(prefix + name))
          zip.write(text.toByteArray())
          zip.closeEntry()
        }
        file("session.json", json.encodeToString(SessionFile(FORMAT, cook = safe.copy(readings = emptyList()))))
        file("readings.jsonl", safe.readings.joinToString("") { line(it) + "\n" })
        file("readings.csv", csv(safe))
      }
    }
  }

  fun read(input: InputStream): Map<String, CookRecord> {
    val files = HashMap<String, String>()
    ZipInputStream(input).use { zip ->
      while (true) { val e = zip.nextEntry ?: break; files[e.name] = zip.readBytes().decodeToString() }
    }
    return files.keys.filter { it.endsWith("session.json") }.associate { name ->
      val folder = name.removeSuffix("session.json")
      val session = json.decodeFromString<SessionFile>(files.getValue(name))
      require(session.format <= FORMAT) { "Made by a newer version of MAKE Meat" }
      folder.trimEnd('/') to session.cook.copy(readings = parseLines(files["${folder}readings.jsonl"].orEmpty()))
    }
  }

  private fun line(r: RawReading): String = buildJsonObject {
    // Whole milliseconds as seconds, so that nothing is lost when it is read back.
    put("t", JsonPrimitive(java.math.BigDecimal.valueOf(r.wall, 3)))
    put("mono", r.mono)
    put("src", "notify")
    put("uuid", r.uuid)
    put("hex", r.hex)
    if (r.held) put("held", true)
  }.toString()

  /** Also reads the captures made by the Python tools. Values that were read, not notified, are skipped. */
  fun parseLines(text: String): List<RawReading> = text.lineSequence().filter { it.isNotBlank() }.mapNotNull { row ->
    val o = Json.parseToJsonElement(row) as JsonObject
    if ((o["src"]?.jsonPrimitive?.content ?: "notify") != "notify") return@mapNotNull null
    val wall = o.getValue("t").jsonPrimitive.content.toBigDecimal().movePointRight(3).toLong()
    RawReading(
      wall, o["mono"]?.jsonPrimitive?.long ?: wall,
      o.getValue("uuid").jsonPrimitive.content, o.getValue("hex").jsonPrimitive.content,
      o["held"]?.jsonPrimitive?.boolean ?: false,
    )
  }.toList()

  private fun csv(record: CookRecord): String = buildString {
    val start = record.steps.firstOrNull()?.wall ?: record.readings.firstOrNull()?.wall ?: 0
    append("time,minutes,temperature_c,probe_battery,box_battery\n")
    for (r in record.readings) {
      val values = when (val f = Protocol.decode(r.hex)) {
        is Frame.Temperature -> "${f.celsius.toInt()},,"
        is Frame.Group -> "${f.celsius},${f.percent},"
        is Frame.ProbeBattery -> ",${f.percent},"
        is Frame.BoxBattery -> ",,${f.percent}"
        else -> continue
      }
      append("${java.time.Instant.ofEpochMilli(r.wall)},${"%.2f".format(java.util.Locale.ROOT, (r.wall - start) / 60_000.0)},$values\n")
    }
  }

  /** Replaces the Bluetooth ids inside every message, as PROTOCOL.md describes: box 01, probe 02. */
  fun hideAddresses(record: CookRecord): CookRecord {
    val names = HashMap<String, String>()
    var next = 2
    // The box is named first so that it is recognised in other frames too.
    record.readings.firstOrNull { it.hex.startsWith("ff01", true) && it.hex.length >= 16 }
      ?.let { names[it.hex.substring(4, 16).lowercase()] = "020000000001" }
    return record.copy(readings = record.readings.map { r ->
      if (!r.hex.startsWith("ff", true) || r.hex.length < 16) return@map r.copy(hex = "")
      val id = r.hex.substring(4, 16).lowercase()
      val name = names.getOrPut(id) { "02%010x".format(next++) }
      r.copy(hex = r.hex.substring(0, 4) + name + r.hex.substring(16))
    })
  }
}
