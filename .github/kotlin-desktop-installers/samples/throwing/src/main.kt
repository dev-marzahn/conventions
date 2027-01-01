import androidx.compose.ui.window.singleWindowApplication

fun main() = singleWindowApplication(title = "Throwing App") {
    throw VerifyError("planted on the first frame")
}
