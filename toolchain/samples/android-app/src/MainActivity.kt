package dev.marzahn.conventions.samples.android

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import dev.marzahn.conventions.samples.kmp.greeting

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { text = greeting() })
    }
}
