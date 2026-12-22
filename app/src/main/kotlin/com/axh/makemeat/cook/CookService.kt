package com.axh.makemeat.cook

import android.annotation.SuppressLint
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
import android.os.PowerManager
import android.util.Log
import com.axh.makemeat.app
import com.axh.makemeat.core.AlertKind
import com.axh.makemeat.core.Step
import com.axh.makemeat.core.StepSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Keeps the app running for a whole cook and shows its progress. The cook itself is in [CookManager]. */
class CookService : Service() {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var wakeLock: PowerManager.WakeLock? = null
  private var running = false

  override fun onBind(intent: Intent?) = null

  @SuppressLint("WakelockTimeout") // Released when the cook ends, which CookManager guarantees.
  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    val notifications = app.notifications
    try {
      val now = app.cooks.active.value?.let { notifications.progress(it.id, notifications.describe(it)) } ?: notifications.starting()
      startForeground(Notifications.PROGRESS_ID, now, FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
    } catch (e: RuntimeException) {
      // Android can refuse when the app was restarted in the background or permission was taken away.
      Log.w("MAKEmeat", "Not allowed to run in the foreground", e)
      notifications.resumeNeeded()
      stopSelf()
      return START_NOT_STICKY
    }
    notifications.cancelResume()
    if (running) return START_STICKY
    running = true
    // Without this the phone sleeps between readings, and a lost probe would go unnoticed.
    wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MAKEMeat:cook").apply { acquire() }
    scope.launch {
      app.cooks.awaitRestored()
      app.cooks.active.map { cook -> cook?.let { it.id to notifications.describe(it) } }.distinctUntilChanged().collect {
        if (it == null) {
          stopForeground(STOP_FOREGROUND_REMOVE)
          stopSelf()
        } else {
          notifications.post(Notifications.PROGRESS_ID, notifications.progress(it.first, it.second))
        }
      }
    }
    return START_STICKY
  }

  override fun onDestroy() {
    scope.cancel()
    wakeLock?.release()
    super.onDestroy()
  }

  companion object {
    fun start(context: Context) {
      try {
        context.startForegroundService(Intent(context, CookService::class.java))
      } catch (e: IllegalStateException) {
        Log.w("MAKEmeat", "Not allowed to start in the background", e)
        context.app.notifications.resumeNeeded()
      }
    }
  }
}

/** Buttons on notifications, on the phone or the watch. */
class ActionReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val cooks = context.app.cooks
    val id = intent.getLongExtra(Notifications.COOK, 0)
    val kind = intent.getStringExtra(Notifications.KIND)?.let(AlertKind::valueOf)
    val step = intent.getStringExtra(Notifications.STEP)?.let(Step::valueOf)
    kind?.let { cooks.answer(it, id) }
    step?.let { cooks.step(it, StepSource.NOTIFICATION, id) }
  }
}

class RestartReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {}
}
