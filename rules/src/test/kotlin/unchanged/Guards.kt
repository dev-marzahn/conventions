package unchanged

import android.os.Build.VERSION.SDK_INT

const val TIRAMISU = 33
val modern get() = SDK_INT >= 33
val old get() = SDK_INT < 33
var mutable = SDK_INT >= 33
fun supported() = SDK_INT >= 33

class Guards(val level: Int) {
    companion object {
        val nested = SDK_INT >= 33
    }
}
