package com.axh.makemeat

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.mutableIntStateOf
import com.axh.makemeat.ui.MakeMeat

class MainActivity : ComponentActivity() {
  /** Goes up each time a notification is tapped. */
  private val openCook = mutableIntStateOf(0)

  override fun onCreate(savedInstanceState: Bundle?) {
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)
    if (savedInstanceState == null) handle(intent)
    setContent {
      MaterialTheme(if (isSystemInDarkTheme()) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)) {
        MakeMeat(openCook.intValue, Variant.menu(this))
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    handle(intent)
  }

  private fun handle(intent: Intent) {
    Variant.handle(this, intent)
    if (intent.getBooleanExtra(OPEN_COOK, false)) openCook.intValue++
  }

  companion object { const val OPEN_COOK = "openCook" }
}
