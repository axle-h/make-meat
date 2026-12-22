package com.axh.makemeat

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.axh.makemeat.cook.CookManager
import com.axh.makemeat.cook.CookService
import com.axh.makemeat.cook.Notice
import com.axh.makemeat.cook.Notifications
import com.axh.makemeat.data.CookDao
import com.axh.makemeat.data.MeatDatabase
import com.axh.makemeat.probe.AppClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MakeMeatApp : Application() {
  lateinit var clock: AppClock private set
  lateinit var dao: CookDao private set
  lateinit var cooks: CookManager private set
  lateinit var notifications: Notifications private set
  val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  override fun onCreate() {
    super.onCreate()
    clock = Variant.clock(this)
    dao = MeatDatabase.open(this).cooks()
    notifications = Notifications(this)
    cooks = CookManager(dao, Variant.probe(this), clock)
    scope.launch {
      cooks.notices.collect {
        when (it) {
          is Notice.Send -> notifications.alert(it.cookId, it.alert)
          is Notice.Settled -> notifications.cancel(it.kind)
        }
      }
    }
    scope.launch { cooks.active.map { it?.id }.distinctUntilChanged().collect { if (it != null) CookService.start(this@MakeMeatApp) } }
    ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
      override fun onStart(owner: LifecycleOwner) {
        cooks.setScreenVisible(true)
        // Picks up a cook whose service Android refused to start in the background.
        if (cooks.active.value != null) CookService.start(this@MakeMeatApp)
      }

      override fun onStop(owner: LifecycleOwner) { cooks.setScreenVisible(false) }
    })
  }
}

val Context.app get() = applicationContext as MakeMeatApp
