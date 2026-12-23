package dev.marzahn.conventions.desktopinstallers

import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.window.singleWindowApplication

fun main() = singleWindowApplication(title = "Sample") {
    BasicText(System.getProperty("sample.version"))
}
