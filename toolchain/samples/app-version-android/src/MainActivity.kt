package dev.marzahn.conventions.samples.version.android

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import dev.marzahn.conventions.samples.version.aboutThisPlatform

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { text = aboutThisPlatform })
    }
}
