package com.axh.makemeat.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.axh.makemeat.core.AlertKind
import com.axh.makemeat.core.AlertRecord
import com.axh.makemeat.core.ConnectionRecord
import com.axh.makemeat.core.CookRecord
import com.axh.makemeat.core.CookSetup
import com.axh.makemeat.core.Feedback
import com.axh.makemeat.core.Lesson
import com.axh.makemeat.core.PredictionRecord
import com.axh.makemeat.core.RawReading
import com.axh.makemeat.core.Step
import com.axh.makemeat.core.StepRecord
import com.axh.makemeat.core.StepSource
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

@Entity(tableName = "cook")
data class CookRow(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val setup: String,
  val startedAt: Long,
  val finishedAt: Long? = null,
  val appVersion: String,
  val rulesVersion: Int,
  val feedback: String? = null,
  /** Can be worked out again from the rest, so it is only a cache. */
  val lesson: String? = null,
)

private const val PARENT = "cookId"

@Entity(tableName = "reading", indices = [Index(PARENT)], foreignKeys = [ForeignKey(CookRow::class, ["id"], [PARENT], ForeignKey.CASCADE)])
data class ReadingRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val cookId: Long, val wall: Long, val mono: Long, val uuid: String, val hex: String, val held: Boolean)

@Entity(tableName = "connection", indices = [Index(PARENT)], foreignKeys = [ForeignKey(CookRow::class, ["id"], [PARENT], ForeignKey.CASCADE)])
data class ConnectionRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val cookId: Long, val wall: Long, val mono: Long, val connected: Boolean, val rssi: Int?)

@Entity(tableName = "step", indices = [Index(PARENT)], foreignKeys = [ForeignKey(CookRow::class, ["id"], [PARENT], ForeignKey.CASCADE)])
data class StepRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val cookId: Long, val wall: Long, val mono: Long, val step: Step, val source: StepSource)

@Entity(tableName = "prediction", indices = [Index(PARENT)], foreignKeys = [ForeignKey(CookRow::class, ["id"], [PARENT], ForeignKey.CASCADE)])
data class PredictionRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val cookId: Long, val json: String)

@Entity(tableName = "alert", indices = [Index(PARENT)], foreignKeys = [ForeignKey(CookRow::class, ["id"], [PARENT], ForeignKey.CASCADE)])
data class AlertRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val cookId: Long, val wall: Long, val kind: AlertKind, val text: String, val answeredAt: Long?)

@Dao
interface CookDao {
  @Insert suspend fun add(row: CookRow): Long
  @Insert suspend fun add(row: ReadingRow)
  @Insert suspend fun add(row: ConnectionRow)
  @Insert suspend fun add(row: StepRow)
  @Insert suspend fun add(row: PredictionRow)
  @Insert suspend fun add(row: AlertRow)

  @Query("SELECT * FROM cook ORDER BY startedAt DESC") fun watchAll(): Flow<List<CookRow>>
  @Query("SELECT * FROM cook ORDER BY startedAt") suspend fun all(): List<CookRow>
  @Query("SELECT * FROM cook WHERE id = :id") suspend fun cook(id: Long): CookRow?
  @Query("SELECT * FROM cook WHERE finishedAt IS NULL ORDER BY id DESC LIMIT 1") suspend fun unfinished(): CookRow?
  @Query("SELECT * FROM reading WHERE cookId = :id ORDER BY id") suspend fun readings(id: Long): List<ReadingRow>
  @Query("SELECT * FROM connection WHERE cookId = :id ORDER BY id") suspend fun connections(id: Long): List<ConnectionRow>
  @Query("SELECT * FROM step WHERE cookId = :id ORDER BY id") suspend fun steps(id: Long): List<StepRow>
  @Query("SELECT * FROM prediction WHERE cookId = :id ORDER BY id") suspend fun predictions(id: Long): List<PredictionRow>
  @Query("SELECT * FROM alert WHERE cookId = :id ORDER BY id") suspend fun alerts(id: Long): List<AlertRow>

  @Query("UPDATE cook SET finishedAt = :at WHERE id = :id") suspend fun setFinished(id: Long, at: Long?)
  @Query("UPDATE cook SET feedback = :json WHERE id = :id") suspend fun setFeedback(id: Long, json: String)
  @Query("UPDATE cook SET lesson = :json WHERE id = :id") suspend fun setLesson(id: Long, json: String?)
  @Query("UPDATE alert SET answeredAt = :at WHERE cookId = :id AND kind = :kind AND answeredAt IS NULL") suspend fun answer(id: Long, kind: AlertKind, at: Long)
  @Query("DELETE FROM cook WHERE id = :id") suspend fun delete(id: Long)
}

@Database(entities = [CookRow::class, ReadingRow::class, ConnectionRow::class, StepRow::class, PredictionRow::class, AlertRow::class], version = 1)
abstract class MeatDatabase : RoomDatabase() {
  abstract fun cooks(): CookDao

  companion object {
    fun open(context: Context) = Room.databaseBuilder(context, MeatDatabase::class.java, "cooks.db").build()
  }
}

val storedJson = Json { ignoreUnknownKeys = true }

val CookRow.cookSetup: CookSetup get() = storedJson.decodeFromString(setup)
val CookRow.cookLesson: Lesson? get() = lesson?.let { storedJson.decodeFromString<Lesson>(it) }

suspend fun CookDao.record(row: CookRow) = CookRecord(
  setup = row.cookSetup,
  appVersion = row.appVersion,
  rulesVersion = row.rulesVersion,
  readings = readings(row.id).map { RawReading(it.wall, it.mono, it.uuid, it.hex, it.held) },
  connections = connections(row.id).map { ConnectionRecord(it.wall, it.mono, it.connected, it.rssi) },
  steps = steps(row.id).map { StepRecord(it.wall, it.mono, it.step, it.source) },
  predictions = predictions(row.id).map { storedJson.decodeFromString<PredictionRecord>(it.json) },
  alerts = alerts(row.id).map { AlertRecord(it.wall, it.kind, it.text, it.answeredAt) },
  feedback = row.feedback?.let { storedJson.decodeFromString<Feedback>(it) },
)
