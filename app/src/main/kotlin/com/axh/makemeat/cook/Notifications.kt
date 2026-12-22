package com.axh.makemeat.cook

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import com.axh.makemeat.MainActivity
import com.axh.makemeat.R
import com.axh.makemeat.core.AlertKind
import com.axh.makemeat.core.AlertRecord
import com.axh.makemeat.core.Stage
import com.axh.makemeat.core.Step
import com.axh.makemeat.core.Wording
import kotlin.math.roundToInt

/**
 * Two kinds, as PLAN.md explains: one ongoing Live Update for progress, and ordinary alerts, which
 * Android copies to the watch together with their buttons.
 */
class Notifications(private val context: Context) {
  private val manager = context.getSystemService(NotificationManager::class.java)

  init {
    // Quiet, but not low importance: the watch skips those. Android keeps the importance a channel was
    // first given, so this replaces the first version's low one.
    manager.deleteNotificationChannel("progress")
    manager.createNotificationChannel(
      NotificationChannel(PROGRESS, "Cooking progress", NotificationManager.IMPORTANCE_DEFAULT).apply {
        setSound(null, null)
        enableVibration(false)
      },
    )
    manager.createNotificationChannel(
      NotificationChannel(ALERTS, "Cooking alerts", NotificationManager.IMPORTANCE_HIGH).apply {
        description = "When to take the meat out, put it back or eat it"
        enableVibration(true)
        vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 400)
      },
    )
  }

  /** The words shown by [progress]. It is only posted again when they change. */
  data class Progress(val title: String, val text: String, val short: String, val percent: Int, val stage: Stage)

  fun describe(cook: ActiveCook): Progress {
    val a = cook.assessment
    val setup = cook.record.setup
    val start = a.timeline.samples.firstOrNull { it.at >= (a.session.startedAt ?: 0) }?.celsius ?: 0.0
    val now = a.current
    val percent = if (now == null) 0 else ((now - start) / (setup.targetC - start).coerceAtLeast(1.0) * 100).roundToInt().coerceIn(0, 100)
    return Progress(
      title = Wording.title(setup, a),
      text = "${setup.cut.label} · ${a.stage.label} · target ${setup.targetC} °C",
      short = Wording.chip(a),
      percent = percent,
      stage = a.stage,
    )
  }

  fun progress(id: Long, p: Progress): Notification {
    val b = NotificationCompat.Builder(context, PROGRESS)
      .setSmallIcon(R.drawable.ic_notification)
      .setContentTitle(p.title)
      .setContentText(p.text)
      .setShortCriticalText(p.short)
      .setStyle(NotificationCompat.ProgressStyle().setProgressSegments(listOf(NotificationCompat.ProgressStyle.Segment(100))).setProgress(p.percent))
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setRequestPromotedOngoing(true)
      .setCategory(NotificationCompat.CATEGORY_PROGRESS)
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
      .setContentIntent(open())
    when (p.stage) {
      Stage.HEATING -> b.addAction(0, "It's out", action(id, null, Step.OUT))
      Stage.RESTING -> b.addAction(0, "It's back in", action(id, null, Step.BACK_IN))
      else -> b.addAction(0, "Finish", action(id, null, Step.FINISH))
    }
    return b.build()
  }

  fun starting(): Notification = NotificationCompat.Builder(context, PROGRESS)
    .setSmallIcon(R.drawable.ic_notification).setContentTitle("Cooking").setOngoing(true).setContentIntent(open()).build()

  fun alert(cookId: Long, a: AlertRecord) {
    val b = NotificationCompat.Builder(context, ALERTS)
      .setSmallIcon(R.drawable.ic_notification)
      .setContentTitle(a.text.substringBefore(". ").removeSuffix("."))
      .setCategory(NotificationCompat.CATEGORY_ALARM)
      .setPriority(NotificationCompat.PRIORITY_MAX)
      .setAutoCancel(true)
      .setContentIntent(open())
    a.text.substringAfter(". ", "").takeIf { it.isNotEmpty() }?.let { b.setContentText(it) }
    when (a.kind) {
      AlertKind.TAKE_OUT -> b.addAction(0, "It's out", action(cookId, a.kind, Step.OUT)).addAction(0, "Not yet", action(cookId, a.kind, null))
      AlertKind.PUT_BACK -> b.addAction(0, "It's back in", action(cookId, a.kind, Step.BACK_IN)).addAction(0, "Leave it", action(cookId, a.kind, null))
      AlertKind.READY -> b.addAction(0, "Finish", action(cookId, a.kind, Step.FINISH))
      AlertKind.PROBE_SLIPPED -> b.addAction(0, "Probe is fine", action(cookId, a.kind, Step.PROBE_OK))
      else -> {}
    }
    post(ALERT_ID + a.kind.ordinal, b.build())
  }

  fun resumeNeeded() = post(
    RESUME_ID,
    NotificationCompat.Builder(context, ALERTS).setSmallIcon(R.drawable.ic_notification)
      .setContentTitle("Open MAKE Meat to carry on").setContentText("Android stopped recording your cook")
      .setAutoCancel(true).setContentIntent(open()).build(),
  )

  fun post(id: Int, n: Notification) {
    if (context.checkSelfPermission(POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) manager.notify(id, n)
  }

  fun cancel(kind: AlertKind) = manager.cancel(ALERT_ID + kind.ordinal)
  fun cancelResume() = manager.cancel(RESUME_ID)

  private fun open() = PendingIntent.getActivity(
    context, 0, Intent(context, MainActivity::class.java).putExtra(MainActivity.OPEN_COOK, true),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
  )

  private fun action(cookId: Long, kind: AlertKind?, step: Step?): PendingIntent {
    val intent = Intent(context, ActionReceiver::class.java)
      .setAction("$cookId/${kind?.name}/${step?.name}")
      .putExtra(COOK, cookId).putExtra(KIND, kind?.name).putExtra(STEP, step?.name)
    return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  }

  companion object {
    private const val PROGRESS = "live"
    private const val ALERTS = "alerts"
    const val PROGRESS_ID = 1
    private const val RESUME_ID = 2
    private const val ALERT_ID = 10
    const val COOK = "cook"
    const val KIND = "kind"
    const val STEP = "step"
  }
}
