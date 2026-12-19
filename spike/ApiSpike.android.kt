package dev.marzahn.gloriana.ui

import android.app.Activity
import android.os.Build
import android.os.Process
import android.widget.TextView

internal fun spikePlain(): String = Process.myProcessName()

internal fun spikeInferred(activity: Activity): Any {
  val windowManager = activity.windowManager
  return windowManager.currentWindowMetrics
}

internal fun spikeInherited(label: TextView) {
  label.setForceDarkAllowed(false)
}

internal fun spikeGuarded(): String? =
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Process.myProcessName() else null
