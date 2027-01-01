package dev.marzahn.conventions.desktop

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing

class DesktopOnly {
    val dispatcher: CoroutineDispatcher = Dispatchers.Swing
}
