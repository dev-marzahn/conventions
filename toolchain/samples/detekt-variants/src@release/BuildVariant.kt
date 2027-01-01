package dev.marzahn.conventions.samples.detekt.variants

import android.content.Context
import android.os.Build

internal object BuildVariant {
    const val label: String = "for everyone"

    fun titleInStore(context: Context): String = Store.titleFor(context)

    fun attribution(context: Context): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.attributionTag else null
}
