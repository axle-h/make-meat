package com.axh.makemeat.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.axh.makemeat.app

@Composable
fun MakeMeat(openCook: Int, debugMenu: List<Pair<String, () -> Unit>>) {
  val app = LocalContext.current.app
  val nav = rememberNavController()
  fun home() = nav.popBackStack("home", inclusive = false)
  fun cooking() = nav.navigate("cook") { popUpTo("home"); launchSingleTop = true }

  LaunchedEffect(openCook) {
    if (openCook > 0) { app.cooks.awaitRestored(); if (app.cooks.active.value != null) cooking() }
  }
  NavHost(nav, "home") {
    composable("home") {
      HomeScreen(app, debugMenu, onNew = { nav.navigate("new") }, onCook = ::cooking, onSafe = { nav.navigate("safe") }, onPast = { nav.navigate("past/$it") })
    }
    composable("new") { NewCookScreen(app, onBack = ::home, onStarted = ::cooking) }
    composable("cook") {
      CookingScreen(app, onBack = ::home, onFinished = { nav.navigate("past/$it") { popUpTo("home") } })
    }
    composable("safe") { SafeScreen(onBack = ::home) }
    composable("past/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
      PastScreen(app, it.arguments!!.getLong("id"), onBack = ::home, onReopened = ::cooking)
    }
  }
}
