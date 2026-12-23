package dev.marzahn.conventions.releasebuild

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing

class Sample {
    val desktopOnlyDispatcher: CoroutineDispatcher = Dispatchers.Swing
}
