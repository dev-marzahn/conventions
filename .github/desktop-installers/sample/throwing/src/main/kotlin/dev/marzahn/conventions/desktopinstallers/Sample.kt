package dev.marzahn.conventions.desktopinstallers

import androidx.compose.ui.window.singleWindowApplication

fun main() = singleWindowApplication(title = "Sample") {
    throw VerifyError("planted on the first frame")
}
