package dev.marzahn.conventions.samples.detekt.variants;

import android.content.Context;

final class Store {
    private Store() {
    }

    static String titleFor(Context context) {
        return TitleKt.title() + " from " + context.getPackageName();
    }
}
